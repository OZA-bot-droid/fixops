from unittest.mock import MagicMock

from app.documents.service import list_documents


def test_list_documents_passes_scope_to_repository(
    monkeypatch,
):
    connection = MagicMock()

    expected = [
        {
            "document_id": 10,
            "filename": "pump_manual.pdf",
            "visibility": "RESTRICTED",
        }
    ]

    repository_mock = MagicMock(return_value=expected)

    monkeypatch.setattr(
        "app.documents.service."
        "repo.list_accessible_documents",
        repository_mock,
    )

    result = list_documents(
        connection,
        organization_id=1,
        complex_id=20,
        member_id=10,
    )

    assert result == expected

    repository_mock.assert_called_once_with(
        connection,
        organization_id=1,
        complex_id=20,
        member_id=10,
    )
