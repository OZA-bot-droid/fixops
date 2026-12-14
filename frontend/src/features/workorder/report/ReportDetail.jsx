import { useToast } from "../../../components/ui/ToastProvider";
import { staffOperation } from "../../member/businessPermissionPolicy.mjs";
import { useState } from "react";
import { Alert, Button, Card, Field } from "../../../components/ui";
import { reports } from "../api/reportApi";
import { inScope } from "../utils/ids";
import { formatDate } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { State } from "../components/State";
import { Info } from "../components/Info";
import { RecordForm } from "../components/RecordForm";
import { ActionModal } from "../components/ActionModal";
import { ReportBooking } from "./ReportBooking";
import { locationName, memberName } from "../utils/displayNames";
import { WorkOrderTitle } from "../components/WorkOrderTitle";
import RecordPhotos from "../components/RecordPhotos";

export function ReportDetail({ id, ctx, onBack, onOrder, goBooking }) {
  const mine = ctx.role === "USER";
  const isAdmin = ctx.role === "ADMIN";
  const canManage = staffOperation(ctx, "REPORT_MANAGE"),
    canConvert = canManage && staffOperation(ctx, "WORKORDER_WRITE");
  const isTechnician = ctx.role === "TECHNICIAN";
  const q = useQuery(`${id}:${mine}`, (s) => reports.detail(mine, id, s));
  const [action, setAction] = useState(null);
  const { notify } = useToast();
  function done() {
    setAction(null);
    notify("신고 정보를 반영했습니다.", { tone: "success" });
    q.reload();
  }
  return (
    <div className="grid gap-4">
      <div>
        <Button variant="secondary" onClick={onBack}>
          ← 목록으로
        </Button>
      </div>
      <QueryState query={q}>
        {(r) =>
          !inScope(r, ctx.scope) ? (
            <Alert tone="error">
              현재 선택한 조직·단지에 속하지 않는 신고입니다.
            </Alert>
          ) : (
            <>
              <Card className="grid gap-5 p-6">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div>
                    <p className="text-xs text-fixops-muted">REPORT-{r.id}</p>
                    <h2 className="text-xl font-bold">{r.title}</h2>
                  </div>
                  <State value={r.status} />
                </div>
                <Info
                  items={[
                    ["신고자", memberName(ctx, r.reportedBy, r.reportedByName)],
                    [
                      "작업 위치",
                      r.locationName || locationName(ctx, r.locationId),
                    ],
                    ...(r.assetId != null
                      ? [["신고 설비", r.assetName || `#${r.assetId}`]]
                      : []),
                    ["등록일", formatDate(r.createdAt)],
                    ["수정일", formatDate(r.updatedAt)],
                    ["검토자", memberName(ctx, r.reviewedBy, r.reviewedByName)],
                    ["검토일", formatDate(r.reviewedAt)],
                    [
                      "연결 작업지시",

                      ctx.role === "ADMIN" ? (
                        <WorkOrderTitle
                          ctx={ctx}
                          workOrderId={r.workOrderId}
                          title={r.workOrderTitle}
                        />
                      ) : r.workOrderId ? (
                        r.workOrderTitle || `#${r.workOrderId}`
                      ) : (
                        "미생성"
                      ),
                    ],
                    ["반려 사유", r.rejectionReason],
                  ]}
                />
                <div>
                  <p className="mb-2 text-xs text-fixops-muted">신고 내용</p>
                  <p className="whitespace-pre-wrap break-words text-sm">
                    {r.description || "내용 없음"}
                  </p>
                </div>

                {/* 신고 첨부 사진 조회 */}
                <RecordPhotos
                  key={`${r.id}:${r.updatedAt}`}
                  kind="report"
                  id={r.id}
                  mine={mine}
                  title="첨부 사진"
                />

                <div className="flex flex-wrap justify-end gap-2">
                  {/* 아직 접수되지 않은 신고 */}
                  {r.status === "REPORTED" && !r.workOrderId && (
                    <>
                      {/* 일반 사용자 */}
                      {mine && (
                        <>
                          <Button
                            variant="secondary"
                            disabled={
                              ctx.household &&
                              ctx.building &&
                              ctx.residentLocationId == null
                            }
                            onClick={() => setAction("editReport")}
                          >
                            수정
                          </Button>

                          <Button
                            variant="danger"
                            onClick={() => setAction("cancel")}
                          >
                            신고 취소
                          </Button>
                        </>
                      )}

                      {/* 관리자 */}
                      {isAdmin && canManage && (
                        <>
                          <Button
                            variant="danger"
                            onClick={() => setAction("reject")}
                          >
                            반려
                          </Button>

                          <Button
                            disabled={!canConvert}
                            onClick={() => setAction("convert")}
                          >
                            작업지시 생성
                          </Button>
                        </>
                      )}

                      {/* 기술자 */}
                      {isTechnician && (
                        <Button onClick={() => setAction("convert")}>
                          신고 접수
                        </Button>
                      )}
                    </>
                  )}

                  {/* 연결된 작업지시 상세 */}
                  {isAdmin &&
                    staffOperation(ctx, "WORKORDER_READ") &&
                    r.workOrderId && (
                      <Button onClick={() => onOrder(r.workOrderId)}>
                        작업지시 상세
                      </Button>
                    )}
                </div>
              </Card>
              {mine && (
                <Card className="grid gap-3 p-6">
                  <ReportBooking key={r.id} item={r} goBooking={goBooking} />
                </Card>
              )}
              {["editReport", "convert"].includes(action) &&
                (action !== "convert" || canConvert) && (
                  <RecordForm
                    key={action}
                    mode={action}
                    ctx={ctx}
                    item={r}
                    onClose={({ refresh = false } = {}) => {
                      setAction(null);

                      if (refresh) {
                        q.reload();
                      }
                    }}
                    onSuccess={(result) => {
                      if (action === "convert") {
                        setAction(null);
                        if (!isTechnician)
                          notify("신고 기반 작업지시를 등록했습니다.", {
                            tone: "success",
                          });
                        onOrder(result.id);
                      } else done();
                    }}
                  />
                )}
              {((mine && action === "cancel") ||
                (isAdmin && canManage && action === "reject")) && (
                <ActionModal
                  title={action === "cancel" ? "신고 취소" : "신고 반려"}
                  description={
                    action === "cancel"
                      ? "등록한 신고를 취소합니다. 접수 상태에서만 가능합니다."
                      : "처리하기 어려운 신고를 반려합니다. 반려 사유를 입력해 주세요."
                  }
                  onClose={() => {
                    setAction(null);
                    q.reload();
                  }}
                  onSuccess={done}
                  build={(f) => ({
                    reason: String(f.get("reason") ?? "").trim(),
                  })}
                  execute={(b) =>
                    action === "cancel"
                      ? reports.cancel(r.id)
                      : reports.reject(r.id, b)
                  }
                >
                  {action === "reject" ? (
                    <Field
                      label="반려 사유"
                      as="textarea"
                      name="reason"
                      required
                      maxLength={1000}
                    />
                  ) : (
                    <p className="text-sm">신고를 취소하시겠습니까?</p>
                  )}
                </ActionModal>
              )}
            </>
          )
        }
      </QueryState>
    </div>
  );
}
