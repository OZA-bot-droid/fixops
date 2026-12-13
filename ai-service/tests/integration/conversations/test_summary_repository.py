"""PostgreSQL integration tests for summary persistence."""
from uuid import uuid4

import psycopg
import pytest

from app.db.database_url import database_url
from app.db.repositories import summary_repository as repo


@pytest.fixture
def database():
    url = database_url()
    with psycopg.connect(host=url.host, port=url.port, dbname=url.database,
                         user=url.username, password=url.password,
                         connect_timeout=5) as connection:
        # Session-local tables shadow application tables; no persistent rows are changed.
        connection.execute("""
            CREATE TEMP TABLE ai_conversations (
                id uuid PRIMARY KEY, member_id bigint NOT NULL,
                organization_id bigint NOT NULL, next_message_seq bigint NOT NULL,
                occupancy_version bigint NOT NULL DEFAULT 0 CHECK (occupancy_version >= 0)
            )
        """)
        connection.execute("""
            CREATE TEMP TABLE ai_conversation_summaries (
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
        scope = {"conversation_id": uuid4(), "member_id": 1, "organization_id": 2}
        connection.execute(
            "INSERT INTO ai_conversations (id, member_id, organization_id, next_message_seq) VALUES (%s, %s, %s, 21)",
            (scope["conversation_id"], scope["member_id"], scope["organization_id"]),
        )
        yield connection, scope


def save(connection, scope, *, version=0, sequence=2, summary="inspection", generation=None):
    if version and generation is None:
        row = connection.execute("SELECT generation FROM ai_conversation_summaries WHERE conversation_id = %s", (scope["conversation_id"],)).fetchone()
        generation = row[0]
    return repo.save_summary(connection, **scope, summary=summary,
                             summarized_until_seq=sequence, sources=[],
                             expected_version=version, expected_generation=generation)


def test_insert_and_duplicate_insert(database):
    connection, scope = database
    assert save(connection, scope)
    assert not save(connection, scope, sequence=4)
    result = repo.get_summary(connection, **scope)
    assert result["version"] == 1
    assert result["summarized_until_seq"] == 2
    assert result["sources"] == []


def test_stale_version_and_nonadvancing_checkpoint_are_rejected(database):
    connection, scope = database
    assert save(connection, scope)
    observed = repo.get_summary(connection, **scope)["version"]
    assert save(connection, scope, version=observed, sequence=4, summary="winner")
    assert not save(connection, scope, version=observed, sequence=6, summary="stale")
    assert not save(connection, scope, version=2, sequence=4)
    assert not save(connection, scope, version=2, sequence=21)
    result = repo.get_summary(connection, **scope)
    assert (result["version"], result["summarized_until_seq"], result["summary"]) == (2, 4, "winner")


@pytest.mark.parametrize("field", ["member_id", "organization_id", "occupancy_version"])
def test_owner_scope_is_enforced(database, field):
    connection, scope = database
    wrong = {**scope, field: 999}
    assert not save(connection, wrong)
    assert save(connection, scope)
    assert repo.get_summary(connection, **wrong) is None
    assert not save(connection, wrong, version=1, sequence=4)
    assert not repo.delete_summary(connection, **wrong, expected_version=1, expected_generation=repo.get_summary(connection, **scope)['generation'])
    assert repo.get_summary(connection, **scope)["version"] == 1


def test_delete_requires_current_version(database):
    connection, scope = database
    assert save(connection, scope)
    assert save(connection, scope, version=1, sequence=4)
    assert not repo.delete_summary(connection, **scope, expected_version=1,
                                   expected_generation=repo.get_summary(connection, **scope)["generation"])
    assert repo.delete_summary(connection, **scope, expected_version=2, expected_generation=repo.get_summary(connection, **scope)['generation'])
    assert repo.get_summary(connection, **scope) is None


def test_recreated_summary_rejects_stale_generation(database):
    connection, scope = database
    assert save(connection, scope)
    old = repo.get_summary(connection, **scope)
    assert repo.delete_summary(connection, **scope, expected_version=1,
                               expected_generation=old["generation"])
    assert save(connection, scope)
    new = repo.get_summary(connection, **scope)
    assert new["version"] == old["version"] == 1
    assert new["generation"] != old["generation"]
    assert not save(connection, scope, version=1, sequence=4,
                    generation=old["generation"])
    assert not repo.delete_summary(connection, **scope, expected_version=1,
                                   expected_generation=old["generation"])
    assert save(connection, scope, version=1, sequence=4,
                generation=new["generation"])
