"""Removed reindex API must not remain exposed."""
from app.api.routes import documents
from app.documents import service
from app.db.repositories import document_repository


def test_reindex_is_not_exposed():
    """day20 removed online document reindex; stale routes must stay absent."""
    assert not hasattr(documents, "reindex_document")
    assert not hasattr(service, "reindex_pdf_document")
    assert not hasattr(document_repository, "list_reindexable_chunks")
    assert all("reindex" not in route.path for route in documents.router.routes)
