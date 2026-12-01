# AI Service Test Suite

Tests validate the current implementation contracts. Run commands from `ai-service/`.

## Test layout

- `unit/agent/`: agent execution and failure mapping
- `unit/auth/`: JWT, authentication dependency and context schemas
- `unit/conversations/`: history access, authorization and idempotency
- `unit/documents/`: document lifecycle and permission behavior using fakes/mocks
- `unit/rag/`: PDF parsing, chunking, embeddings, retrieval and RAG behavior
- `integration/api/`: FastAPI endpoint/ASGI integration, without a real DB by default
- `integration/conversations/`: database-backed conversation history access checks
- `integration/documents/`: database-backed document access and lifecycle checks
- `integration/rag/`: PostgreSQL/pgvector-backed ingestion, search and migrations
- `external/`: opt-in real embedding API checks (and test DB where applicable)
- `helpers/mock_embedding.py`: deterministic test embedding model, imported as
  `from tests.helpers.mock_embedding import MockEmbedding`
- `conftest.py`: directory-based `db` and `external` pytest markers

## Commands

Fast tests without a database or external requests:

```powershell
uv run pytest -m "not db and not external" -v
```

Database tests require a disposable PostgreSQL database with migrations applied:

```powershell
$env:RAG_TEST_DATABASE_URL="postgresql://<test-user>:<password>@localhost:5432/<test-db>"
uv run pytest -m db -v
```

Complete collection (external provider tests remain opt-in):

```powershell
uv run pytest -v
```

Run only specific test groups:

```powershell
uv run pytest tests/unit -v
uv run pytest tests/integration/api -v
```

## Safety and interpretation

- Run DB integration tests only against an **isolated, migrated test database**.
  Tests can change data, create temporary tables and roll back transactions.
- A missing `RAG_TEST_DATABASE_URL` is a setup failure when DB tests are selected,
  not evidence that database behavior passes.
- Real OpenAI embedding calls require `RUN_REAL_EMBEDDING_TESTS=1` and API credentials.
  They may incur API costs.
- Directory-based marks distinguish test execution dependencies; they do not prove
  every test in a directory uses exactly the same resources.
- Passing unit tests does not establish that real PostgreSQL or external integrations
  work. Confirm DB/external behavior separately.
