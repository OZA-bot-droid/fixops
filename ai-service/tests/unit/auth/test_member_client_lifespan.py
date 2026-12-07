from types import SimpleNamespace

import httpx
import pytest

from app.api.dependencies import authorization as auth


@pytest.mark.asyncio
async def test_shared_client_isolates_request_credentials(monkeypatch):
    requests = []

    def handler(request):
        requests.append(request)
        return httpx.Response(200, headers={"Set-Cookie": "session=private"})

    client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    monkeypatch.setattr(auth.httpx, "AsyncClient", lambda **kwargs: client)
    monkeypatch.setattr(auth, "get_settings", lambda: SimpleNamespace(
        member_service_url="http://member", member_auth_max_retries=0,
        member_auth_timeout_seconds=5, ai_authz_key="key",
    ))
    async with auth.member_authorization_lifespan():
        for token in ("first", "second"):
            response = await auth._request_member_authorization(
                access_token=token, organization_id=1, complex_id=None,
            )
            assert response.status_code == 200
            assert not client.is_closed
    assert client.is_closed
    assert auth._member_client is None
    assert [r.headers["Authorization"] for r in requests] == ["Bearer first", "Bearer second"]
    assert all("Cookie" not in r.headers for r in requests)
    assert all(r.extensions["timeout"]["read"] == 5 for r in requests)
