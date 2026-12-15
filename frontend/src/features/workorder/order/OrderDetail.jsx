import { useToast } from "../../../components/ui/ToastProvider";
import { staffOperation } from "../../member/businessPermissionPolicy.mjs";
import { useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { orders } from "../api/workOrderApi";
import { labels } from "../utils/constants";
import { sameId, inScope, positive } from "../utils/ids";
import { formatDate } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { State } from "../components/State";
import { Tabs } from "../components/Tabs";
import { Info } from "../components/Info";
import { ActionModal } from "../components/ActionModal";
import { TechnicianField } from "../components/TechnicianField";
import { OrderHistory } from "./OrderHistory";
import {
  locationName,
  memberName,
  bookingOwnerName,
} from "../utils/displayNames";
import { RecordForm } from "../components/RecordForm";
import { WorkOrderTitle } from "../components/WorkOrderTitle";
import { assetName } from "../utils/assets";
import { canBookOrder } from "../utils/bookingPermissions";
import { OrderBookingState } from "../components/OrderBookingState";
import { OrderPartUsageModal } from "../components/OrderPartUsageModal";
import { useOrganization } from "../../member/OrganizationProvider";
import { usageCapabilities } from "../../inventory/inventoryPermissionPolicy.mjs";
import { OrderCompleteModal } from "../components/OrderCompleteModal";
import { WorkCompletionReport } from "../components/WorkCompletionReport";

// 작업지시 첨부 사진 조회
import RecordPhotos from "../components/RecordPhotos";

export function OrderDetail({ id, ctx, onBack, onOrder, goBooking }) {
  const q = useQuery(id, (s) => orders.detail(id, s));
  const [tab, setTab] = useState("basic"),
    [action, setAction] = useState(null),
    [tech, setTech] = useState("");
  const { notify } = useToast();
  function done() {
    setAction(null);
    notify("작업지시를 갱신했습니다.", { tone: "success" });
    q.reload();
  }
  const isAdmin = ctx.role === "ADMIN";

  const inventoryScope = useOrganization();

  const inventoryCaps = usageCapabilities(inventoryScope);

  const canUseParts = (w) =>
    ctx.role === "TECHNICIAN" &&
    inventoryScope.activeRole === "TECHNICIAN" &&
    inventoryCaps.write === true &&
    sameId(w.assignedTo, ctx.actor) &&
    inScope(w, ctx.scope) &&
    sameId(w.organizationId, inventoryScope.activeOrganizationId) &&
    (inventoryScope.activeOrganizationKind !== "BUILDING" ||
      (inventoryScope.activeComplexId != null &&
        sameId(w.complexId, inventoryScope.activeComplexId))) &&
    ["ASSIGNED", "IN_PROGRESS"].includes(w.status);

  const can = (code) => staffOperation(ctx, code);
  const actionAllowed = (a) =>
    a === "assign"
      ? can("WORKORDER_ASSIGN")
      : a === "REJECTED"
        ? can("WORKORDER_APPROVE")
        : a === "followUp"
          ? can("WORKORDER_WRITE")
          : can("WORKORDER_WRITE");
  return (
    <div className="grid min-w-0 grid-cols-1 gap-4">
      <div>
        <Button variant="secondary" onClick={onBack}>
          ← 목록으로
        </Button>
      </div>
      <QueryState query={q}>
        {(w) =>
          !inScope(w, ctx.scope) ||
          (!isAdmin && !sameId(w.assignedTo, ctx.actor)) ? (
            <Alert tone="error">
              현재 업무 범위에 속하지 않는 작업지시입니다.
            </Alert>
          ) : (
            <Card className="grid min-w-0 grid-cols-1 gap-5 p-4 sm:p-6">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="min-w-0">
                  <p className="text-xs text-fixops-muted">WO-{w.id}</p>
                  <h2 className="text-xl font-bold [overflow-wrap:anywhere]">
                    {w.title}
                  </h2>
                </div>
                <State value={w.status} />
              </div>
              <Tabs
                items={[
                  ["basic", "기본 정보"],
                  ["completionReport", "작업 보고서"],
                  ["history", "상태 이력"],

                  // 관리자에게만 배정 이력 표시
                  ...(isAdmin ? [["assignments", "배정 이력"]] : []),

                  ["schedules", "예약 이력"],
                ]}
                value={tab}
                onChange={setTab}
              />
              {tab === "basic" ? (
                <>
                  <Info
                    items={[
                      [
                        "작업 위치",
                        w.locationName || locationName(ctx, w.locationId),
                      ],

                      [
                        "담당 기술자",
                        w.assignedTo != null
                          ? memberName(ctx, w.assignedTo, w.assignedToName)
                          : "미배정",
                      ],

                      ["우선순위", <State value={w.priority} />],

                      // 예상 소요시간
                      [
                        "예상 소요시간",
                        w.estimatedDurationMinutes != null
                          ? `${w.estimatedDurationMinutes}분`
                          : "미설정",
                      ],

                      [
                        "방문 예약 상태",

                        w.status === "IN_PROGRESS" &&
                        w.bookingSummary?.state === "CONFIRMED" ? (
                          <span className="font-medium text-emerald-600">
                            작업 진행 중
                          </span>
                        ) : (
                          <OrderBookingState summary={w.bookingSummary} />
                        ),
                      ],

                      [
                        [
                          "CANCELLED",
                          "REJECTED",
                          "EXPIRED",
                          "COMPLETED",
                        ].includes(w.bookingSummary?.state)
                          ? "최근 방문 일정"
                          : "방문 일정",

                        w.bookingSummary?.startAt && w.bookingSummary?.endAt
                          ? `${formatDate(w.bookingSummary.startAt)} ~ ${formatDate(
                              w.bookingSummary.endAt,
                            )}`
                          : "미등록",
                      ],

                      ["설비 이름", assetName(ctx, w.assetId)],

                      [
                        "연관 작업지시",

                        w.relatedWorkOrderId
                          ? w.relatedWorkOrderTitle ||
                            `#${w.relatedWorkOrderId}`
                          : "미지정",
                      ],

                      [
                        "등록자",
                        memberName(ctx, w.reportedBy, w.reportedByName),
                      ],

                      ["등록일", formatDate(w.createdAt)],

                      ["수정일", formatDate(w.updatedAt)],
                    ]}
                  />

                  {/* 신규 예약 종료 안내 */}
                  {isAdmin &&
                    w.status === "ASSIGNED" &&
                    w.bookingSummary?.required === true &&
                    ["CANCELLED", "REJECTED", "EXPIRED"].includes(
                      w.bookingSummary?.state,
                    ) && (
                      <Alert>
                        기존 방문 예약이 종료되었습니다. 새 방문 예약을 확정해야
                        작업을 시작할 수 있습니다.
                      </Alert>
                    )}

                  <p className="whitespace-pre-wrap break-words text-sm">
                    {w.description || "내용 없음"}
                  </p>

                  {/* 작업지시 첨부 사진 및 원본 신고 사진 */}
                  <RecordPhotos
                    key={`${w.id}:${w.updatedAt}`}
                    kind="workorder"
                    id={w.id}
                    title="첨부 사진"
                  />
                </>
              ) : tab === "completionReport" ? (
                <WorkCompletionReport
                  report={w.completionReport}
                  status={w.status}
                  workOrderId={w.id}
                  scope={{
                    organizationId: w.organizationId,
                    complexId: w.complexId ?? null,
                  }}
                  actor={ctx.actor}
                  revision={w.updatedAt}
                  canReadParts={
                    inventoryCaps.read === true &&
                    ["ADMIN", "TECHNICIAN"].includes(ctx.role) &&
                    inventoryScope.activeRole === ctx.role &&
                    sameId(w.organizationId, inventoryScope.activeOrganizationId) &&
                    (inventoryScope.activeOrganizationKind === "FACTORY"
                      ? w.complexId == null
                      : inventoryScope.activeComplexId != null &&
                        sameId(w.complexId, inventoryScope.activeComplexId))
                  }
                />
              ) : (
                <OrderHistory
                  key={`${id}:${tab}`}
                  id={id}
                  tab={tab}
                  ctx={ctx}
                  goBooking={goBooking}
                />
              )}

              {/* 작업 시작 불가 사유 안내 */}
              {ctx.role === "TECHNICIAN" &&
                w.status === "ASSIGNED" &&
                w.canStartWork !== true && (
                  <Alert>
                    {w.workStartUnavailableReason ||
                      "현재 작업을 시작할 수 없습니다. 최신 정보를 확인해 주세요."}
                  </Alert>
                )}

              {/* 작업 완료 시 방문 예약 자동 완료 안내 */}
              {ctx.role === "TECHNICIAN" &&
                sameId(w.assignedTo, ctx.actor) &&
                w.status === "IN_PROGRESS" &&
                w.bookingSummary?.state === "CONFIRMED" && (
                  <Alert>
                    작업 완료 시 현재 방문 예약도 자동으로 완료 처리됩니다. 예약
                    목록에서 별도로 방문 완료를 처리할 필요가 없습니다.
                  </Alert>
                )}

              <div className="flex flex-wrap justify-end gap-2">
                {isAdmin &&
                  can("WORKORDER_ASSIGN") &&
                  ["REPORTED", "ASSIGNED"].includes(w.status) && (
                    <Button
                      onClick={() => {
                        setTech("");
                        setAction("assign");
                      }}
                    >
                      {w.assignedTo ? "기술자 재배정" : "기술자 배정"}
                    </Button>
                  )}
                {can("BOOKING_WRITE") && canBookOrder(ctx, w) && (
                  <Button
                    variant="secondary"
                    onClick={() => goBooking({ workOrderId: w.id })}
                  >
                    방문 예약
                  </Button>
                )}
                {isAdmin &&
                  can("WORKORDER_WRITE") &&
                  ["REPORTED", "ASSIGNED", "IN_PROGRESS"].includes(
                    w.status,
                  ) && (
                    <Button
                      variant="danger"
                      onClick={() => setAction("CANCELLED")}
                    >
                      작업 취소
                    </Button>
                  )}
                {isAdmin &&
                  can("WORKORDER_APPROVE") &&
                  w.status === "REPORTED" && (
                    <Button
                      variant="secondary"
                      onClick={() => setAction("REJECTED")}
                    >
                      작업 반려
                    </Button>
                  )}
                {!isAdmin && w.status === "ASSIGNED" && (
                  <Button
                    disabled={w.canStartWork !== true}
                    onClick={() => setAction("IN_PROGRESS")}
                  >
                    작업 시작
                  </Button>
                )}

                {/* 기술자 부품 사용 등록 */}
                {canUseParts(w) && (
                  <Button
                    type="button"
                    variant="secondary"
                    disabled={q.loading || action != null}
                    onClick={() => {
                      setAction("partUsage");
                    }}
                  >
                    + 부품 사용 등록
                  </Button>
                )}

                {ctx.role === "TECHNICIAN" &&
                  sameId(w.assignedTo, ctx.actor) &&
                  inScope(w, ctx.scope) &&
                  w.status === "IN_PROGRESS" && (
                    <Button
                      type="button"
                      disabled={q.loading || action != null}
                      onClick={() => setAction("COMPLETED")}
                    >
                      작업 완료
                    </Button>
                  )}

                {/* 완료 또는 취소된 작업지시에서 후속 작업 등록 */}
                {isAdmin &&
                  can("WORKORDER_WRITE") &&
                  ["COMPLETED", "CANCELLED"].includes(w.status) && (
                    <Button onClick={() => setAction("followUp")}>
                      + 후속 작업지시 등록
                    </Button>
                  )}

                <Button
                  variant="secondary"
                  onClick={() => {
                    q.reload();
                    ctx.reloadAssets?.();
                  }}
                >
                  최신 정보 조회
                </Button>
              </div>
              {action &&
                action !== "followUp" &&
                action !== "partUsage" &&
                action !== "COMPLETED" &&
                actionAllowed(action) && (
                  <ActionModal
                    key={action}
                    title={
                      action === "assign"
                        ? "기술자 배정 / 재배정"
                        : `작업 상태 변경 · ${labels[action]}`
                    }
                    description={
                      action === "assign"
                        ? w.assignedTo
                          ? "담당 기술자를 변경합니다. 기존 활성 예약이 취소될 수 있습니다."
                          : "작업을 수행할 담당 기술자를 지정합니다."
                        : action === "IN_PROGRESS"
                          ? "작업 시작 조건을 확인한 후 진행 중 상태로 변경합니다."
                          : action === "COMPLETED"
                            ? "작업을 완료 처리합니다. 활성 방문 예약이 없어야 합니다."
                            : action === "CANCELLED"
                              ? "작업지시를 취소합니다. 기존 활성 예약도 취소됩니다."
                              : "작업지시 상태를 변경합니다."
                    }
                    onClose={({ refresh = false } = {}) => {
                      setAction(null);

                      if (refresh) {
                        q.reload();
                      }
                    }}
                    onSuccess={done}
                    build={() =>
                      action === "assign"
                        ? {
                            technicianId: positive(tech),
                            expectedVersion: w.version,
                          }
                        : { status: action, expectedVersion: w.version }
                    }
                    execute={(body) =>
                      action === "assign"
                        ? orders.assign(id, body)
                        : orders.status(id, body)
                    }
                  >
                    {action === "assign" ? (
                      <TechnicianField
                        scope={ctx.scope}
                        value={tech}
                        onChange={setTech}
                      />
                    ) : (
                      <p className="text-sm">
                        {w.title}의 상태를 {labels[action]}(으)로
                        변경하시겠습니까?
                      </p>
                    )}
                  </ActionModal>
                )}

              {/* 후속 작업지시 등록 */}
              {action === "followUp" && actionAllowed(action) && (
                <RecordForm
                  key={`followUp:${w.id}`}
                  mode="followUp"
                  ctx={ctx}
                  item={w}
                  onClose={() => setAction(null)}
                  onSuccess={(result) => {
                    setAction(null);

                    notify("후속 작업지시를 등록했습니다.", {
                      tone: "success",
                    });

                    onOrder(result.id);
                  }}
                />
              )}

              {/* 기술자 부품 사용 등록 모달 */}
              {action === "partUsage" && canUseParts(w) && (
                <OrderPartUsageModal
                  key={
                    `${w.organizationId}:` +
                    `${w.complexId}:` +
                    `${ctx.actor}:` +
                    `${w.id}`
                  }
                  workOrder={w}
                  actor={ctx.actor}
                  inventoryCaps={inventoryCaps}
                  scope={{
                    organizationId: inventoryScope.activeOrganizationId,

                    complexId:
                      inventoryScope.activeOrganizationKind === "BUILDING"
                        ? inventoryScope.activeComplexId
                        : null,
                  }}
                  onClose={() => {
                    setAction(null);
                    q.reload();
                  }}
                  onSuccess={(result) => {
                    setAction(null);

                    const count = result?.usages?.length ?? 0;

                    notify(
                      count > 0
                        ? `부품 ${count}종의 사용 등록이 완료되었습니다.`
                        : "부품 사용 등록이 완료되었습니다.",
                      {
                        tone: "success",
                      },
                    );

                    q.reload();
                  }}
                />
              )}

              {/* 기술자 작업 완료 및 부품 반환 */}
              {action === "COMPLETED" &&
                actionAllowed(action) &&
                ctx.role === "TECHNICIAN" &&
                sameId(w.assignedTo, ctx.actor) &&
                inScope(w, ctx.scope) &&
                w.status === "IN_PROGRESS" && (
                  <OrderCompleteModal
                    key={
                      `${w.organizationId}:` +
                      `${w.complexId}:` +
                      `${ctx.actor}:` +
                      `${w.id}:complete`
                    }
                    workOrder={w}
                    actor={ctx.actor}
                    inventoryCaps={inventoryCaps}
                    scope={{
                      organizationId: inventoryScope.activeOrganizationId,

                      complexId:
                        inventoryScope.activeOrganizationKind === "BUILDING"
                          ? inventoryScope.activeComplexId
                          : null,
                    }}
                    onClose={() => {
                      setAction(null);
                      q.reload();
                    }}
                    onSuccess={done}
                  />
                )}
            </Card>
          )
        }
      </QueryState>
    </div>
  );
}
