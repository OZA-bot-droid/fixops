# Inventory MCP Tool 계약 (초안)

기준: `docs/05`(AI·MCP 계약) 2장, `contracts/openapi/inventory.yaml`

## 1. 공통 규칙

- **조회 전용.** AI는 재고를 차감하거나 입고하지 않는다. 쓰기 도구는 만들지 않는다(`docs/05` 1장).
- **권한을 인자로 받지 않는다.** `orgId`, `role`, `memberId`는 Tool 입력에 두지 않는다. 호출자의 위임 컨텍스트에서 Inventory가 다시 확인한다(`docs/05` 2장).
- **결과에 메타데이터를 붙인다.** `sourceService`, `resourceId`, `checkedAt`, `visibility`.
- **출력 한도.** 목록은 최대 50건, 문자열 필드는 200자까지. 초과 시 잘라내고 `truncated: true`를 붙인다.
- 원본은 모두 Inventory REST API. MCP Server는 그 응답을 도구 형식으로 옮기기만 한다.

### 공통 응답 봉투

```json
{
  "ok": true,
  "data": { },
  "meta": {
    "sourceService": "inventory",
    "resourceId": "part:92",
    "checkedAt": "2026-11-23T05:40:00Z",
    "visibility": "ORG"
  }
}
```

| 필드 | 뜻 |
|---|---|
| `sourceService` | 항상 `inventory` |
| `resourceId` | `part:{partId}` 형식. 목록이면 `part:list` |
| `checkedAt` | Inventory가 응답을 만든 시각 (ISO8601 UTC Z) |
| `visibility` | `ORG` 고정. 호출자 조직 안에서만 보이는 자료라는 뜻 |

## 2. get_part_stock

부품 하나의 현재 재고를 조회한다.

**입력**
```json
{
  "type": "object",
  "properties": { "partId": { "type": "integer", "minimum": 1 } },
  "required": ["partId"],
  "additionalProperties": false
}
```

**출력 예시**
```json
{
  "ok": true,
  "data": {
    "partId": 92,
    "sku": "BOLT-M8",
    "name": "볼트 M8",
    "quantity": 98,
    "unit": "EA",
    "safetyStock": 10,
    "belowSafetyStock": false,
    "status": "ACTIVE"
  },
  "meta": { "sourceService": "inventory", "resourceId": "part:92",
            "checkedAt": "2026-11-23T05:40:00Z", "visibility": "ORG" }
}
```

**원본:** `GET /api/inventory/parts/{partId}` — D12 팀장 승인 완료 (`docs/04` 필수 목록에는 아직 없음)

## 3. get_low_stock_parts

안전재고보다 적게 남은 부품을 조회한다.

**입력**
```json
{
  "type": "object",
  "properties": { "limit": { "type": "integer", "minimum": 1, "maximum": 50, "default": 10 } },
  "additionalProperties": false
}
```

**출력 예시**
```json
{
  "ok": true,
  "data": {
    "items": [
      { "partId": 7, "sku": "NUT-M8", "name": "너트 M8", "quantity": 2, "safetyStock": 20, "unit": "EA" }
    ],
    "count": 1,
    "truncated": false
  },
  "meta": { "sourceService": "inventory", "resourceId": "part:list",
            "checkedAt": "2026-11-23T05:40:00Z", "visibility": "ORG" }
}
```

**원본:** `GET /api/inventory/parts?lowStockOnly=true&size={limit}&sort=quantity,asc`

## 4. search_parts

SKU 또는 이름으로 부품을 찾는다.

**입력**
```json
{
  "type": "object",
  "properties": {
    "query": { "type": "string", "minLength": 1, "maxLength": 100 },
    "limit": { "type": "integer", "minimum": 1, "maximum": 50, "default": 10 }
  },
  "required": ["query"],
  "additionalProperties": false
}
```

**출력 예시**
```json
{
  "ok": true,
  "data": {
    "items": [
      { "partId": 92, "sku": "BOLT-M8", "name": "볼트 M8", "quantity": 98, "unit": "EA", "status": "ACTIVE" }
    ],
    "count": 1,
    "truncated": false
  },
  "meta": { "sourceService": "inventory", "resourceId": "part:list",
            "checkedAt": "2026-11-23T05:40:00Z", "visibility": "ORG" }
}
```

**원본:** `GET /api/inventory/parts?q={query}&size={limit}`

검색 대상은 ACTIVE 부품만. 비활성 부품은 AI 응답에 나오지 않는다.

## 5. 오류 응답

형식은 `docs/05` 7장을 따른다.

```json
{ "ok": false, "error": { "code": "RESOURCE_NOT_FOUND", "retryable": false },
  "toolName": "get_part_stock", "traceId": "example" }
```

| Inventory REST | Tool 오류 코드 | retryable |
|---|---|---|
| 400 `INVALID_INPUT` | `INVALID_INPUT` | false |
| 401 `UNAUTHENTICATED` (위임 정보 없음 포함) | `UNAUTHENTICATED` | false |
| 403 `ORG_ACCESS_DENIED` | `ORG_ACCESS_DENIED` | false |
| 404 `RESOURCE_NOT_FOUND` | `RESOURCE_NOT_FOUND` | false |
| 503 `DEPENDENCY_UNAVAILABLE` | `DEPENDENCY_UNAVAILABLE` | true |
| 시간 초과 | `DEPENDENCY_UNAVAILABLE` | true |

내부 예외 메시지와 스택 추적은 도구 응답에 넣지 않는다.

## 6. 미결 항목

1. ~~`GET /api/inventory/parts/{partId}` 신규 추가~~ (D12 팀장 승인 완료) — `get_part_stock`의 원본. `docs/04` 필수 API 목록 반영은 팀장님께 요청해 둔 상태.
2. **MCP Server와 Inventory 사이의 인증 방식** — 서비스 신원 + 사용자 위임 컨텍스트를 어떤 형식으로 전달할지 (팀장·하진철 협의). 코드에서는 `_delegated_headers()` 한 곳이 빈 자리로 남아 있고, 정해지기 전까지 모든 도구가 `UNAUTHENTICATED`로 거부한다.
   - **2026-11-27 Inventory 인증 변경 (Asset 방식)**: Inventory는 이제 `Authorization: Bearer <JWT>` 헤더와 `?organizationId=`(BUILDING이면 `&complexId=`) 쿼리를 **둘 다** 받아 Member `/internal/authorization/check`로 확인한다. 예전 `X-Member-Id`·`X-User-Role`·`X-Org-Id` 헤더는 읽지 않는다.
   - 따라서 빈 자리를 채울 때는 헤더뿐 아니라 **조직·단지 번호도 위임 컨텍스트에서 꺼내 쿼리에 붙여야** 한다. 이 값들은 여전히 Tool 입력에 두지 않는다(1장 원칙).
3. ~~MCP SDK 미확정~~ (D9 확정) — `mcp` 2.x(`mcp-server/pyproject.toml`). 구현은 `mcp-server/app/tools/inventory.py`, 등록은 `register(mcp)`. `server.py` 연결은 하진철님과 맞춘 뒤에 한다.
4. **`visibility` 값 집합** — 현재 `ORG` 하나만 쓴다. 병합된 Asset 도구(`mcp-server/app/tools/asset.py`)는 `organization` / `complex`를 쓴다. 등록 전에 하진철님과 한 가지로 맞춘다 (Inventory 는 조직 단위라 `organization` 이 자연스러움).

### 등록 전에 하진철님 공용 코드와 맞출 것 (2026-12-03 확인)

`mcp-server`에 공용 실행 코드가 병합되었다. `inventory.py`는 그보다 먼저 만들어서 아래가 다르다. 위임 방식(2번)을 정해 `server.py`에 등록할 때 함께 맞춘다.

5. **성공 응답 모양** — 공용 `ToolSuccess`(`app/schemas/tool_result.py`)는 `{ok, data, toolName, traceId}`이고 다른 칸을 허용하지 않는다(`extra="forbid"`). 이 문서와 `inventory.py`는 `{ok, data, meta}`다. Asset 도구처럼 메타(`sourceService`, `resourceId`, `checkedAt`, `visibility`)를 `data` 안으로 옮기고 `toolName`, `traceId`를 붙인다. 실패 응답은 이미 같은 모양(`docs/05` 7장).
6. **HTTP 호출 방식** — `inventory.py`는 `httpx.get`(동기)이다. 공용 클라이언트(`app/clients/http_client.py`)와 Asset 도구는 `async`다. 동기 호출은 서버가 그동안 다른 요청을 처리하지 못하게 할 수 있으므로 `async def` + `httpx.AsyncClient`(또는 공용 클라이언트)로 바꾼다.
7. **위임 정보 형식** — Asset 도구는 `DelegatedAssetContext(access_token, organization_id, complex_id)`를 받는다. `_delegated_headers()`도 같은 모양의 값을 받아 `Authorization` 헤더와 `organizationId`·`complexId` 쿼리를 만들도록 맞춘다.
8. **오류 변환** — 공용 `map_http_error`는 400·401·403·404·429·5xx만 다루고 그 밖의 코드는 예외를 낸다. Inventory 조회 API는 409를 내지 않으므로 공용 함수를 그대로 써도 된다.
