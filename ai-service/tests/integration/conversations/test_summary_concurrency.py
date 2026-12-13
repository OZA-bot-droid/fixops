"""Independent PostgreSQL transactions competing for summary state."""
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from threading import Barrier
from uuid import uuid4

import psycopg
import pytest
from psycopg import sql

from app.db.database_url import database_url
from app.db.repositories import summary_repository as repo


@pytest.fixture
def shared_database():
    url = database_url()
    schema = sql.Identifier("summary_test_" + uuid4().hex)
    scope = {"conversation_id": uuid4(), "member_id": 1, "organization_id": 2}

    @contextmanager
    def connect():
        with psycopg.connect(host=url.host, port=url.port, dbname=url.database,
                             user=url.username, password=url.password,
                             connect_timeout=5) as connection:
            connection.execute(sql.SQL("SET search_path TO {}, pg_catalog").format(schema))
            connection.execute("SET statement_timeout = '10s'")
            connection.execute("SET lock_timeout = '5s'")
            yield connection

    with connect() as connection:
        connection.execute(sql.SQL("CREATE SCHEMA {}").format(schema))
    try:
        with connect() as connection:
            connection.execute("""
            CREATE TABLE ai_conversations (
                id uuid PRIMARY KEY, member_id bigint NOT NULL,
                organization_id bigint NOT NULL, next_message_seq bigint NOT NULL,
                occupancy_version bigint NOT NULL DEFAULT 0 CHECK (occupancy_version >= 0)
            )
        """)
            connection.execute("""
            CREATE TABLE ai_conversation_summaries (
                conversation_id uuid PRIMARY KEY REFERENCES ai_conversations(id) ON DELETE CASCADE,
                summary text NOT NULL, summarized_until_seq bigint NOT NULL,
                sources jsonb NOT NULL, version bigint NOT NULL DEFAULT 1,
                generation uuid NOT NULL DEFAULT gen_random_uuid(),
                created_at timestamptz NOT NULL DEFAULT now(),
                updated_at timestamptz NOT NULL DEFAULT now(),
                CHECK (summarized_until_seq > 0 AND version > 0),
                CHECK (jsonb_typeof(sources) = 'array')
            )
        """)
            connection.execute(
                "INSERT INTO ai_conversations (id, member_id, organization_id, next_message_seq) VALUES (%s, %s, %s, 21)",
                (scope["conversation_id"], scope["member_id"], scope["organization_id"]),
            )
        yield connect, scope
    finally:
        with connect() as connection:
            connection.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(schema))


def save(connection, scope, sequence, state=None):
    return repo.save_summary(
        connection, **scope, summary=f"summary {sequence}", sources=[],
        summarized_until_seq=sequence,
        expected_version=state["version"] if state else 0,
        expected_generation=state["generation"] if state else None,
    )


@pytest.mark.parametrize("existing", [False, True])
def test_concurrent_writers_have_one_winner(shared_database, existing):
    connect, scope = shared_database
    if existing:
        with connect() as connection:
            assert save(connection, scope, 2)
    barrier = Barrier(2, timeout=10)

    def writer(sequence):
        with connect() as connection:
            observed = repo.get_summary(connection, **scope)
            barrier.wait()
            return sequence, save(connection, scope, sequence, observed)

    with ThreadPoolExecutor(max_workers=2) as executor:
        futures = [executor.submit(writer, sequence) for sequence in (4, 6)]
        results = [future.result(timeout=30) for future in futures]
    winners = [sequence for sequence, success in results if success]
    assert len(winners) == 1
    with connect() as connection:
        state = repo.get_summary(connection, **scope)
        assert state["version"] == (2 if existing else 1)
        assert state["summarized_until_seq"] == winners[0]
        assert state["summary"] == f"summary {winners[0]}"


def test_recreation_invalidates_other_connections_snapshot(shared_database):
    connect, scope = shared_database
    with connect() as connection:
        assert save(connection, scope, 2)
    with connect() as stale:
        observed = repo.get_summary(stale, **scope)
        with connect() as fresh:
            assert repo.delete_summary(fresh, **scope,
                                       expected_version=observed["version"],
                                       expected_generation=observed["generation"])
            assert save(fresh, scope, 2)
        assert not save(stale, scope, 4, observed)
        assert not repo.delete_summary(stale, **scope,
                                       expected_version=observed["version"],
                                       expected_generation=observed["generation"])
        current = repo.get_summary(stale, **scope)
        assert current["version"] == observed["version"]
        assert current["generation"] != observed["generation"]
        assert current["summarized_until_seq"] == 2
