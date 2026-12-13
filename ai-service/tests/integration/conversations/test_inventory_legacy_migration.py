"""Execute the actual revision SQL against PostgreSQL JSON and JSONB columns."""
import importlib.util
import os
from pathlib import Path
from types import SimpleNamespace

import psycopg


def test_legacy_dependency_migration_preserves_data(monkeypatch):
    path=Path("alembic/versions/20261209_001_inventory_history_dependencies.py")
    spec=importlib.util.spec_from_file_location("legacy_revision",path)
    revision=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(revision)
    with psycopg.connect(os.environ["RAG_TEST_DATABASE_URL"]) as conn:
        conn.execute("CREATE TEMP TABLE ai_conversations(id int, occupancy_version bigint)")
        conn.execute("CREATE TEMP TABLE ai_messages(conversation_id int, role text, content text, sources json)")
        conn.execute("CREATE TEMP TABLE ai_message_requests(occupancy_version bigint,status text,response_body jsonb)")
        conn.execute("CREATE TEMP TABLE ai_conversation_summaries(conversation_id int,summary text,sources jsonb)")
        conn.execute("INSERT INTO ai_conversations VALUES (1,0),(2,1)")
        conn.execute("""INSERT INTO ai_messages VALUES
            (1,'assistant','original','[]'),(1,'assistant','tagged','[{"kind":"inventory_read"}]'),
            (2,'assistant','household','[]'),(1,'user','question','[]')""")
        conn.execute("""INSERT INTO ai_message_requests VALUES
            (0,'COMPLETED','{"assistant_message":{"content":"cached","sources":[]}}'),
            (1,'COMPLETED','{"assistant_message":{"content":"household","sources":[]}}')""")
        conn.execute("INSERT INTO ai_conversation_summaries VALUES (1,'summary','[]'),(2,'household','[]')")
        monkeypatch.setattr(revision,"op",SimpleNamespace(execute=conn.execute))
        revision.upgrade()
        revision.upgrade()
        marker=[{"kind":"inventory_read"}]
        assert dict(conn.execute("SELECT content,sources FROM ai_messages").fetchall())=={
            "original":marker,"tagged":marker,"household":[],"question":[]}
        assert dict(conn.execute("SELECT occupancy_version,response_body->'assistant_message' FROM ai_message_requests").fetchall())=={
            0:{"content":"cached","sources":marker},1:{"content":"household","sources":[]}}
        assert dict(conn.execute("SELECT summary,sources FROM ai_conversation_summaries").fetchall())=={"summary":marker,"household":[]}
        conn.rollback()
