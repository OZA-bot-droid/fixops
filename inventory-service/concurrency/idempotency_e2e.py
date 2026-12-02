"""D13 재고 멱등 E2E 확인 (테스트 코드가 아니라, 실행 중인 서버에 실제 요청을 보내 보는 확인 도구).

무엇을 확인하나
  화면과 똑같은 길(Gateway → Inventory → Member 권한 확인)로 보냈을 때
  "같은 요청을 다시 보내도 재고가 한 번만 바뀌는지", "규칙에 어긋난 재시도는 막히는지".
  docs/07  T12 재고 부족/동시 차감: 음수 불가, 원장 1회
           D14 보상 원장: 반납·조정도 같은 멱등 규칙 (E8~E11)
           T13 WorkOrder 응답 장애 시 Inventory: 쓰기 자동 성공 금지   (--workorder-down 일 때)

concurrency_check.py(D10) 와 다른 점
  D10 은 "같은 순간에 몰아서" 보내는 동시성 확인 (기본 8084 직접).
  이 스크립트는 "재시도 규칙"을 하나씩 확인하고, 기본으로 Gateway(8080) 를 거친다 (E2E).

준비
  1) postgres·redis 는 Docker, member·gateway·workorder·inventory 는 로컬(dev.py) 로 실행
     화면에서 작업지시를 만들고 기술자 배정 → 진행 중(IN_PROGRESS) 으로 바꾼 뒤 그 번호를 기억해 둔다
  2) 브라우저에서 ADMIN 으로 로그인 → F12 → Network → 아무 /api 요청 → Authorization 의 Bearer 뒤 값 복사 (15분 만료)
  3) 실행
       python inventory-service/concurrency/idempotency_e2e.py --token eyJ... --org-id 1 --complex-id 3 --work-order-id 15
  4) 끝나면 ledger_check.sql 로 DB 확인 (마지막에 명령을 알려 줌)

T13 (WorkOrder 장애) 확인
  WorkOrder(8083) 를 끈 상태에서  --workorder-down  을 붙여 실행한다 (--work-order-id 는 아무 번호나 됨).
  → 부품 사용이 503 이고 재고가 그대로인지 본다 (확인 못 했으면 차감하지 않는다).

Python 기본 라이브러리만 쓴다. 매번 새 부품을 만들어 쓰므로 여러 번 돌려도 된다.
"""

from __future__ import annotations

import argparse
import sys
import time
import urllib.error
from collections import Counter
from pathlib import Path

sys.dont_write_bytecode = True   # 같은 폴더에 __pycache__ 를 만들지 않는다
sys.path.insert(0, str(Path(__file__).resolve().parent))
from concurrency_check import Api, Report, codes, explain_usage_failure, fire_together   # noqa: E402  같은 폴더의 도우미를 다시 쓴다

RUN = str(int(time.time() * 1000))


def err(body) -> str | None:
    return (body.get("error") or {}).get("code") if isinstance(body, dict) else None


def new_part(api: Api, name: str) -> int:
    status, body = api.call("POST", "/inventory/parts",
                            {"sku": f"E2E-{RUN}-{name}", "name": f"멱등 E2E {name}", "safetyStock": 0},
                            key=f"e2e-part-{RUN}-{name}")
    if status != 201:
        raise SystemExit(f"부품 등록 실패 ({status}): {body}")
    return body["data"]["id"]


# ======================================================================
# 시나리오 (하나씩 차례로. 재시도는 "응답을 못 받아서 다시 보낸" 상황을 흉내 낸다)
# ======================================================================

def e1_receipt_retry(api: Api, rep: Report):
    """입고 재시도: 같은 키로 두 번 → 201 다음 200, 같은 movementId, 재고 +5 한 번만."""
    part = new_part(api, "e1")
    key = f"e2e-{RUN}-e1"
    s1, b1 = api.receive(part, 5, key)
    s2, b2 = api.receive(part, 5, key)
    q = api.quantity(part)
    same = s1 == 201 and s2 == 200 and b1["data"]["movementId"] == b2["data"]["movementId"]
    rep.check("E1 입고 재시도 (처음 결과를 그대로)", same and q == 5,
              "201 → 200, movementId 같음, 재고 5", f"{s1} → {s2}, 재고 {q}")
    return part


def e2_receipt_key_reuse(api: Api, rep: Report):
    """같은 키, 다른 내용: 5개로 입고한 키로 7개를 보내면 409 IDEMPOTENCY_KEY_REUSE, 재고 그대로."""
    part = new_part(api, "e2")
    key = f"e2e-{RUN}-e2"
    api.receive(part, 5, key)
    status, body = api.receive(part, 7, key)
    q = api.quantity(part)
    rep.check("E2 같은 키를 다른 수량으로 (거부)", status == 409 and err(body) == "IDEMPOTENCY_KEY_REUSE" and q == 5,
              "409 IDEMPOTENCY_KEY_REUSE, 재고 5", f"{status} {err(body)}, 재고 {q}")


def e3_header_body_mismatch(api: Api, rep: Report):
    """헤더 키 ≠ 본문 키: 어느 쪽이 진짜인지 알 수 없으므로 400, 재고 그대로 (D7 결정)."""
    part = new_part(api, "e3")
    status, body = api.call("POST", "/inventory/receipts",
                            {"partId": part, "quantity": 3, "operationKey": f"e2e-{RUN}-e3-body"},
                            key=f"e2e-{RUN}-e3-header")
    q = api.quantity(part)
    rep.check("E3 헤더 키 ≠ 본문 키 (거부)", status == 400 and err(body) == "INVALID_INPUT" and q == 0,
              "400 INVALID_INPUT, 재고 0", f"{status} {err(body)}, 재고 {q}")


def e4_usage_retry(api: Api, rep: Report):
    """사용 재시도: 같은 키로 두 번 → 201 다음 200, 같은 usageId, 재고 -2 한 번만."""
    part = new_part(api, "e4")
    api.receive(part, 10, f"e2e-{RUN}-e4-in")
    key = f"e2e-{RUN}-e4"
    s1, b1 = api.use(part, 2, key)
    s2, b2 = api.use(part, 2, key)
    q = api.quantity(part)
    same = s1 == 201 and s2 == 200 and b1["data"]["usageId"] == b2["data"]["usageId"]
    rep.check("E4 부품 사용 재시도 (차감 한 번)", same and q == 8,
              "201 → 200, usageId 같음, 재고 8", f"{s1} → {s2}, 재고 {q}")


def e5_key_across_types(api: Api, rep: Report):
    """입고에 쓴 키를 사용에 다시: 키는 조직 안에서 한 작업에만 쓸 수 있다 → 409, 재고 그대로."""
    part = new_part(api, "e5")
    key = f"e2e-{RUN}-e5"
    api.receive(part, 10, key)
    status, body = api.use(part, 1, key)
    q = api.quantity(part)
    rep.check("E5 입고 키를 사용에 재사용 (거부)", status == 409 and err(body) == "IDEMPOTENCY_KEY_REUSE" and q == 10,
              "409 IDEMPOTENCY_KEY_REUSE, 재고 10", f"{status} {err(body)}, 재고 {q}")


def e6_insufficient_then_retry(api: Api, rep: Report):
    """재고 부족으로 거절된 키는 저장되지 않는다: 입고 후 같은 키로 다시 보내면 정상 처리 (201).
    거절을 '처음 결과'로 기억하면, 재고가 들어온 뒤에도 영원히 실패하게 된다."""
    part = new_part(api, "e6")
    key = f"e2e-{RUN}-e6"
    s1, b1 = api.use(part, 3, key)                 # 재고 0 → 409
    api.receive(part, 5, f"e2e-{RUN}-e6-in")
    s2, _ = api.use(part, 3, key)                  # 같은 키로 다시 → 201
    q = api.quantity(part)
    ok = s1 == 409 and err(b1) == "INSUFFICIENT_STOCK" and s2 == 201 and q == 2
    rep.check("E6 재고 부족 후 같은 키로 재시도", ok,
              "409 INSUFFICIENT_STOCK → (입고) → 201, 재고 2", f"{s1} {err(b1)} → {s2}, 재고 {q}")


def e7_concurrent_approve(api: Api, rep: Report):
    """부품 요청을 두 관리자가 동시에 승인: 한 명만 200, 다른 쪽 409 INVALID_STATE_TRANSITION. 재고는 그대로 (승인 = 기록만)."""
    part = new_part(api, "e7")
    status, body = api.call("POST", "/inventory/part-requests", {"partId": part, "quantity": 4})
    if status != 201:
        rep.check("E7 부품 요청 동시 승인", False, "요청 등록 201", f"{status} {err(body)}")
        return
    rid = body["data"]["requestId"]
    res = fire_together([lambda: api.call("POST", f"/inventory/part-requests/{rid}/approve") for _ in range(2)])
    q = api.quantity(part)
    rep.check("E7 부품 요청 동시 승인 (한 번만)", codes(res) == Counter({200: 1, "409 INVALID_STATE_TRANSITION": 1}) and q == 0,
              "200 x 1, 409 INVALID_STATE_TRANSITION x 1, 재고 0", f"{dict(codes(res))}, 재고 {q}")


# ---------------- D14 보상 원장 (반납·조정) ----------------

def ret(api: Api, usage_id: int, qty: int, key: str):
    return api.call("POST", "/inventory/returns", {"usageId": usage_id, "quantity": qty, "operationKey": key}, key=key)


def adj(api: Api, part_id: int, delta: int, key: str, reason: str | None = "E2E 실사 차이"):
    body = {"partId": part_id, "quantityDelta": delta, "operationKey": key}
    if reason is not None:
        body["reason"] = reason
    return api.call("POST", "/inventory/adjustments", body, key=key)


def e8_return_retry(api: Api, rep: Report):
    """반납 재시도: 4개 사용 → 2개 반납을 같은 키로 두 번 → 201 → 200, 재고 +2 한 번만 (10-4+2=8)."""
    part = new_part(api, "e8")
    api.receive(part, 10, f"e2e-{RUN}-e8-in")
    _, used = api.use(part, 4, f"e2e-{RUN}-e8-use")
    usage_id = used["data"]["usageId"]
    key = f"e2e-{RUN}-e8-ret"
    s1, b1 = ret(api, usage_id, 2, key)
    s2, b2 = ret(api, usage_id, 2, key)
    q = api.quantity(part)
    same = s1 == 201 and s2 == 200 and b1["data"]["movementId"] == b2["data"]["movementId"]
    rep.check("E8 반납 재시도 (한 번만 증가)", same and q == 8,
              "201 → 200, movementId 같음, 재고 8", f"{s1} → {s2}, 재고 {q}")
    return part, usage_id


def e9_return_exceeds(api: Api, rep: Report, part: int, usage_id: int):
    """반납 초과: 4개 사용 중 2개 반납한 뒤 3개 더 → 409 RETURN_QUANTITY_EXCEEDED, 재고 그대로. 남은 2개는 정상 반납."""
    s1, b1 = ret(api, usage_id, 3, f"e2e-{RUN}-e9-over")
    s2, _ = ret(api, usage_id, 2, f"e2e-{RUN}-e9-rest")
    q = api.quantity(part)
    ok = s1 == 409 and err(b1) == "RETURN_QUANTITY_EXCEEDED" and s2 == 201 and q == 10
    rep.check("E9 사용량보다 많이 반납 (거부)", ok,
              "409 RETURN_QUANTITY_EXCEEDED → 남은 2개 201, 재고 10", f"{s1} {err(b1)} → {s2}, 재고 {q}")


def e10_adjust(api: Api, rep: Report):
    """조정: 재고 5 에서 -6 은 409 INSUFFICIENT_STOCK, -2 는 201 → 같은 키 재시도 200, 재고 3."""
    part = new_part(api, "e10")
    api.receive(part, 5, f"e2e-{RUN}-e10-in")
    s0, b0 = adj(api, part, -6, f"e2e-{RUN}-e10-neg")
    key = f"e2e-{RUN}-e10"
    s1, _ = adj(api, part, -2, key)
    s2, _ = adj(api, part, -2, key)
    q = api.quantity(part)
    ok = s0 == 409 and err(b0) == "INSUFFICIENT_STOCK" and s1 == 201 and s2 == 200 and q == 3
    rep.check("E10 재고 조정 (음수 거부, 재시도 한 번)", ok,
              "409 INSUFFICIENT_STOCK, 201 → 200, 재고 3", f"{s0} {err(b0)}, {s1} → {s2}, 재고 {q}")


def e11_adjust_needs_reason(api: Api, rep: Report):
    """조정 사유가 없으면 400, 재고 그대로."""
    part = new_part(api, "e11")
    api.receive(part, 5, f"e2e-{RUN}-e11-in")
    status, body = adj(api, part, 1, f"e2e-{RUN}-e11", reason=None)
    q = api.quantity(part)
    rep.check("E11 조정 사유 필수", status == 400 and err(body) == "INVALID_INPUT" and q == 5,
              "400 INVALID_INPUT, 재고 5", f"{status} {err(body)}, 재고 {q}")


def e12_inactive_part(api: Api, rep: Report):
    """사용 중지(2026-12-01): 중지하면 입고·사용·요청은 409 PART_INACTIVE, 반납·조정은 됨. 다시 사용하면 사용 가능.
    재고 10 → 사용 3 (7) → 중지 → 입고·사용·요청 거부 → 반납 1 (8) → 조정 -1 (7) → 다시 사용 → 사용 2 (5)."""
    part = new_part(api, "e12")
    api.receive(part, 10, f"e2e-{RUN}-e12-in")
    _, used = api.use(part, 3, f"e2e-{RUN}-e12-use")
    usage_id = used["data"]["usageId"]
    sd, bd = api.call("POST", f"/inventory/parts/{part}/deactivate")
    sr, br = api.receive(part, 1, f"e2e-{RUN}-e12-in2")
    su, bu = api.use(part, 1, f"e2e-{RUN}-e12-use2")
    sq, bq = api.call("POST", "/inventory/part-requests", {"partId": part, "quantity": 1})
    sret, _ = ret(api, usage_id, 1, f"e2e-{RUN}-e12-ret")
    sadj, _ = adj(api, part, -1, f"e2e-{RUN}-e12-adj")
    sa, ba = api.call("POST", f"/inventory/parts/{part}/activate")
    su2, _ = api.use(part, 2, f"e2e-{RUN}-e12-use3")
    q = api.quantity(part)
    blocked = [(sr, err(br)), (su, err(bu)), (sq, err(bq))]
    ok = (sd == 200 and bd["data"]["status"] == "INACTIVE"
          and all(x == (409, "PART_INACTIVE") for x in blocked)
          and sret == 201 and sadj == 201
          and sa == 200 and ba["data"]["status"] == "ACTIVE" and su2 == 201 and q == 5)
    rep.check("E12 사용 중지 (입고·사용·요청 막힘, 반납·조정 됨, 다시 사용)", ok,
              "중지 200, 입고·사용·요청 409 PART_INACTIVE, 반납·조정 201, 다시 사용 200 → 사용 201, 재고 5",
              f"중지 {sd}, 입고·사용·요청 {blocked}, 반납 {sret}, 조정 {sadj}, 다시 사용 {sa} → 사용 {su2}, 재고 {q}")


def t13_workorder_down(api: Api, rep: Report):
    """T13: WorkOrder 가 응답하지 않으면 503, 차감하지 않음. 같은 키로 다시 보내도 503 (키가 저장되지 않음)."""
    part = new_part(api, "t13")
    api.receive(part, 10, f"e2e-{RUN}-t13-in")
    key = f"e2e-{RUN}-t13"
    s1, b1 = api.use(part, 2, key)
    s2, b2 = api.use(part, 2, key)
    q = api.quantity(part)
    ok = s1 == 503 and s2 == 503 and err(b1) == "DEPENDENCY_UNAVAILABLE" and q == 10
    rep.check("T13 WorkOrder 장애 시 차감 금지", ok,
              "503 DEPENDENCY_UNAVAILABLE → 503, 재고 10", f"{s1} {err(b1)} → {s2} {err(b2)}, 재고 {q}")


# ======================================================================
# 실행
# ======================================================================

def preflight(api: Api):
    try:
        status, body = api.call("GET", "/inventory/parts?size=1")
    except urllib.error.URLError as e:
        raise SystemExit(f"연결할 수 없습니다: {api.base} ({e.reason}). Gateway(8080)·inventory 가 떠 있는지 확인하세요.")
    hints = {
        401: "401: 토큰이 없거나 만료됐습니다. 브라우저에서 다시 복사하세요 (15분 만료).",
        403: "403: 이 계정이 이 조직(단지)의 ADMIN 이 아닙니다. --org-id / --complex-id 를 확인하세요.",
        404: "404: 주소가 틀렸습니다. Gateway 로 보낼 때는 --base-url http://localhost:8080/api (끝에 /api).",
        503: "503: inventory 가 Member 권한 확인에 실패했습니다. member 실행 여부와 INVENTORY_AUTHZ_KEY 를 확인하세요.",
    }
    if status != 200:
        raise SystemExit(hints.get(status, f"부품 목록 조회가 {status} 입니다: {body}"))


def preflight_usage(api: Api):
    """부품 사용이 되는지 먼저 확인한다 (작업지시 번호가 맞는지, WorkOrder 에 연결되는지)."""
    part = new_part(api, "pre")
    api.receive(part, 1, f"e2e-{RUN}-pre-in")
    status, body = api.use(part, 1, f"e2e-{RUN}-pre-use")
    explain_usage_failure(api, status, body)
    if status != 201:
        raise SystemExit(f"부품 사용 사전 확인 실패 ({status}): {body}")


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")

    ap = argparse.ArgumentParser(description="D13 재고 멱등 E2E 확인")
    ap.add_argument("--base-url", default="http://localhost:8080/api", help="기본은 Gateway. 직접 보내려면 http://localhost:8084")
    ap.add_argument("--token", required=True, help="ADMIN 계정의 로그인 JWT")
    ap.add_argument("--org-id", type=int, required=True)
    ap.add_argument("--complex-id", type=int, default=None, help="BUILDING 조직이면 단지 번호")
    ap.add_argument("--work-order-id", type=int, default=None,
                    help="부품 사용에 쓸 작업지시 번호 (내 조직의 진행 중 IN_PROGRESS 작업지시). --workorder-down 이면 생략 가능")
    ap.add_argument("--workorder-down", action="store_true",
                    help="T13 만 확인 (WorkOrder 를 끈 상태)")
    args = ap.parse_args()
    if args.work_order_id is None:
        if not args.workorder_down:
            ap.error("--work-order-id 가 필요합니다 (진행 중인 작업지시 번호)")
        args.work_order_id = 1   # WorkOrder 가 꺼져 있어 번호는 확인되지 않는다

    api = Api(args.base_url, args.token, args.org_id, args.complex_id, args.work_order_id)
    print(f"대상: {api.base}  /  작업지시: {api.work_order_id}  /  실행 번호: {RUN}")
    preflight(api)
    if not args.workorder_down:
        preflight_usage(api)

    rep = Report()
    if args.workorder_down:
        t13_workorder_down(api, rep)
    else:
        e1_receipt_retry(api, rep)
        e2_receipt_key_reuse(api, rep)
        e3_header_body_mismatch(api, rep)
        e4_usage_retry(api, rep)
        e5_key_across_types(api, rep)
        e6_insufficient_then_retry(api, rep)
        e7_concurrent_approve(api, rep)
        part, usage_id = e8_return_retry(api, rep)      # D14 보상 원장
        e9_return_exceeds(api, rep, part, usage_id)
        e10_adjust(api, rep)
        e11_adjust_needs_reason(api, rep)
        e12_inactive_part(api, rep)                     # 사용 중지 (2026-12-01)

    print("\n" + "=" * 60)
    print(f"결과: {len(rep.rows) - rep.failed} / {len(rep.rows)} 통과")
    print("=" * 60)
    print("\n다음: DB 를 직접 확인하세요 (모두 0 rows 면 정상)")
    print("  $OutputEncoding = [System.Text.Encoding]::UTF8")
    print("  Get-Content -Encoding UTF8 inventory-service\\concurrency\\ledger_check.sql | "
          "docker compose exec -T postgres psql -U postgres -d inventory_db")
    sys.exit(1 if rep.failed else 0)


if __name__ == "__main__":
    main()
