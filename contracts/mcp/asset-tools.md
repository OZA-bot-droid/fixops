# Asset MCP Tool 계약 (초안)

기준: `docs/05_FixOps_AI_MCP_gRPC_RAG_계약_v1.0.md` 2·3·7장, `contracts/openapi/asset.yaml`, 현재 `mcp-server/app/tools/asset.py` 및 `asset-service` Controller/DTO.

## 1. 공통 규칙

- 두 도구 모두 **조회 전용**이다. 설비 등록·수정·삭제 도구는 제공하지 않는다.
- `organizationId`, `memberId`, `role`, JWT는 Tool 인자로 받지 않는다. 공용 MCP 인증이 만든 위임 컨텍스트에서 사용자 JWT와 조직 범위를 가져온다.
- Asset REST는 전달받은 Bearer JWT와 `organizationId`·선택적 `complexId`로 Member 권한을 재확인한다. Tool에서 받은 `complexId`도 Asset REST 인가를 우회할 수 없다.
- 목록 결과는 최대 50건, `description`은 최대 200자다. 길이 초과 시 자른 뒤 `descriptionTruncated: true`를 표시한다.
- 조회 결과에 `sourceService`, `resourceId` 또는 `resourceIds`, `checkedAt`, `visibility` 메타데이터를 포함한다.
- MCP Server는 Asset 데이터베이스에 직접 접근하지 않고 Asset REST API를 호출한다.

## 2. `get_asset_info`

허용된 조직·현재 선택 단지 안에서 ID와 일치하는 설비 한 건을 찾아 반환한다.

### 입력

```json
{
  "type": "object",
  "properties": {
    "assetId": { "type": "integer", "minimum": 1 }
  },
  "required": ["assetId"],
  "additionalProperties": false
}
```

조직·단지·사용자는 인증된 위임 컨텍스트에서 제공한다. 현재 Asset REST에 단건 조회 경로가 없으므로 원본 목록 조회에서 ID를 찾는다.

### 성공 응답 계약

공용 MCP 응답 래퍼에 맞춰 메타데이터와 설비 결과를 `data`에 넣는다.

```json
{
  "ok": true,
  "data": {
    "sourceService": "asset",
    "resourceId": "17",
    "checkedAt": "2026-12-07T03:00:00Z",
    "visibility": "complex",
    "asset": {
      "id": 17,
      "organizationId": 1,
      "complexId": 1,
      "locationId": 23,
      "categoryId": 4,
      "categoryName": "승강기",
      "assetCode": "A46488301-EL-0001",
      "name": "101동 승강기",
      "description": "동쪽 승강기",
      "status": "ACTIVE",
      "createdAt": "2026-12-01T02:00:00Z",
      "updatedAt": "2026-12-02T02:00:00Z"
    }
  },
  "toolName": "get_asset_info",
  "traceId": "example"
}
```

`visibility`는 `complexId`가 있으면 `complex`, 없으면 `organization`이다. 설비 응답에는 `locationId`가 있지만 위치명/전체 경로는 현재 Asset REST 응답에 포함되지 않는다.

**원본 REST:** `GET /api/assets?organizationId={organizationId}[&complexId={complexId}]`. 조회 목록에서 `id == assetId`를 찾는다. ID가 없거나 조회 범위 밖이면 같은 not-found 오류로 처리해 타 조직 자원 존재 여부를 숨긴다.

## 3. `search_assets`

허용된 조직·단지 안의 설비 목록에서 설비명, 코드, 카테고리명, 설명을 대소문자 구분 없이 부분 검색한다.

### 입력

```json
{
  "type": "object",
  "properties": {
    "query": { "type": "string", "minLength": 1, "maxLength": 100 },
    "complexId": {
      "type": ["integer", "null"],
      "minimum": 1,
      "description": "생략하면 위임 컨텍스트의 현재 선택 단지를 사용"
    },
    "limit": { "type": "integer", "minimum": 1, "maximum": 50, "default": 10 }
  },
  "required": ["query"],
  "additionalProperties": false
}
```

검색어는 앞뒤 공백을 제거한다. 공백만 있는 검색어는 입력 오류다. `complexId`를 생략하면 위임 컨텍스트의 단지를 적용한다.

### 성공 응답 계약

```json
{
  "ok": true,
  "data": {
    "sourceService": "asset",
    "resourceIds": ["17"],
    "checkedAt": "2026-12-07T03:00:00Z",
    "visibility": "complex",
    "assets": [
      {
        "id": 17,
        "organizationId": 1,
        "complexId": 1,
        "locationId": 23,
        "categoryId": 4,
        "categoryName": "승강기",
        "assetCode": "A46488301-EL-0001",
        "name": "101동 승강기",
        "description": "동쪽 승강기",
        "status": "ACTIVE",
        "createdAt": "2026-12-01T02:00:00Z",
        "updatedAt": "2026-12-02T02:00:00Z"
      }
    ]
  },
  "toolName": "search_assets",
  "traceId": "example"
}
```

결과가 없으면 `assets`와 `resourceIds`는 빈 배열이다. 각 결과 설비의 허용 필드는 `get_asset_info`와 같다.

**원본 REST:** `GET /api/assets?organizationId={organizationId}[&complexId={complexId}]`. 현재는 REST가 반환한 목록에서 MCP Server가 검색어와 `limit`을 적용한다.

## 4. 권한 범위

- Asset 일반 조회 API는 `ADMIN`·`TECHNICIAN` 및 허용된 조직·단지 범위에서만 사용할 수 있다.
- 위임 JWT와 조직 ID는 공용 MCP 인증 컨텍스트에서만 읽는다. Tool 호출 인자로 받은 조직·회원·역할 값을 권한 근거로 사용하지 않는다.
- Asset REST가 Member 서비스에 권한을 재확인한다. 조직·단지 권한이 거부되면 MCP 결과에 설비 정보를 포함하지 않는다.
- 도구의 `complexId`는 조회 범위를 좁히는 값이며, 다른 단지 접근 권한을 부여하지 않는다.

## 5. 오류 응답

공용 MCP 형식은 `docs/05` 7장을 따른다. 오류 본문, JWT, 내부 주소, 스택 추적을 노출하지 않는다.

```json
{
  "ok": false,
  "error": { "code": "RESOURCE_NOT_FOUND", "retryable": false },
  "toolName": "get_asset_info",
  "traceId": "example"
}
```

| 상황 | MCP 오류 코드 | 재시도 |
|---|---|---:|
| 위임 컨텍스트 없음 또는 Asset 401 | `UNAUTHENTICATED` | 아니요 |
| 조직·단지·역할 권한 거부 (Asset 403) | `ORG_ACCESS_DENIED` | 아니요 |
| 설비 없음 또는 허용 범위 밖 설비 | `RESOURCE_NOT_FOUND` | 아니요 |
| 검색어 공백 또는 입력 검증 오류 | `INVALID_INPUT` | 아니요 |
| Member/Asset 연결 실패, Asset 5xx 또는 시간 초과 | `DEPENDENCY_UNAVAILABLE` | 예 |
| Asset 응답 형식이 계약과 다름 | `DEPENDENCY_UNAVAILABLE` | 예 |

## 6. 구현 정합성 메모

- 현재 `asset.py`는 성공 응답에 `ok`, `toolName`, `traceId`를 일관되게 넣지 않고, not-found와 입력 오류에 `ASSET_NOT_FOUND`, `INVALID_SEARCH_QUERY` 등의 도메인 코드를 반환한다. 공용 응답 처리를 맡은 MCP 담당자가 이 문서의 공통 봉투와 오류 매핑에 맞춘 뒤 Tool을 서버에 등록해야 한다.
- 현재 `mcp-server/app/server.py`는 Asset Tool을 등록하지 않는다. 이 문서는 계약이며, AI Service에 실제 공개·연결되었다는 뜻은 아니다.
- Asset REST는 현재 단건 조회 엔드포인트가 없어 두 도구 모두 목록 API를 읽는다. 설비 수가 커져 서버 측 검색/단건 API가 추가되면 원본 경로와 페이지 정책을 함께 갱신한다.
