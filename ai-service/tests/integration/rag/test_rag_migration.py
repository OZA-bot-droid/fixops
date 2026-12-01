import os

import psycopg
import pytest
from dotenv import load_dotenv

load_dotenv()

def test_rag_table_exists():
    database_url = os.getenv("RAG_TEST_DATABASE_URL")

    if not database_url:
        pytest.fail("RAG_TEST_DATABASE_URL must be configured for DB tests")

    with psycopg.connect(database_url) as connection:
        result = connection.execute(
            """
            SELECT
                column_name,
                udt_name
            FROM information_schema.columns
            WHERE table_schema = 'public'
              AND table_name = 'rag_chunks'
            """
        ).fetchall()

    columns = dict(result)

    assert columns["id"] == "int8"
    assert columns["document_id"] == "int8"
    assert columns["organization_id"] == "int8"
    assert columns["complex_id"] == "int8"
    assert columns["embedding"] == "vector"


def test_rag_unique_constraint_exists():
    database_url = os.getenv("RAG_TEST_DATABASE_URL")

    if not database_url:
        pytest.fail("RAG_TEST_DATABASE_URL must be configured for DB tests")

    with psycopg.connect(database_url) as connection:
        result = connection.execute(
            """
            SELECT COUNT(*)
            FROM pg_constraint
            WHERE conname = 'uq_rag_document_page_chunk'
              AND conrelid = 'public.rag_chunks'::regclass
            """
        ).fetchone()

    assert result is not None
    assert result[0] == 1
