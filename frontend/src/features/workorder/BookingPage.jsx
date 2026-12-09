import { staffOperation } from "../member/businessPermissionPolicy.mjs";
import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { Alert, Button } from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";
import { useScope } from "./hooks/useScope";
import { BookingList } from "./booking/BookingList";
import { BookingDetail } from "./booking/BookingDetail";
import { ChooseOrder } from "./booking/ChooseOrder";
import { ReportTarget } from "./booking/ReportTarget";
import { OrderTarget } from "./booking/OrderTarget";
import { RequestForm } from "./booking/RequestForm";
import { ResidentScopeField } from "./components/ResidentScopeField";
import { useResidentScope } from "./hooks/useResidentScope";

export default function BookingPage() {
  const base = useScope();

  return (
    <BookingContent
      key={JSON.stringify([
        base.actor,
        base.scope.organizationId,
        base.scope.complexId,
        base.role,
      ])}
      base={base}
    />
  );
}

function BookingContent({ base }) {
  const resident = useResidentScope(base);

  const residentLocationId = resident.residentLocationId;

  const ctx = {
    ...base,
    residentLocationId,
    residentUnit: resident.residentUnit,
    residentUnits: resident.residentUnits,
  };

  const needsResidentScope = resident.required;
  const [params, setParams] = useSearchParams();
  const id = params.get("scheduleId"),
    wid = params.get("workOrderId"),
    rid = params.get("reportId"),
    choosing = params.get("view") === "choose";
  const onOpen = (i) => setParams({ scheduleId: String(i) });
  const back = () => setParams({});
  const creating = !!(wid || rid);

  // 작업지시 기반 방문 예약 화면 접근 가능 역할
  const isStaff = ["ADMIN", "TECHNICIAN"].includes(ctx.role) && staffOperation(ctx,"BOOKING_WRITE");

  return (
    <>
      <PageHeader
        title={id ? "예약 상세" : creating ? "방문 예약" : "예약 일정"}
        description="방문 예약 및 확정된 일정을 관리합니다."
      />

      {!id && !creating && needsResidentScope && (
        <ResidentScopeField
          residentUnits={resident.residentUnits}
          value={residentLocationId}
          onChange={resident.selectResidentLocation}
          loading={resident.loading}
          error={resident.error}
          onReload={resident.reload}
        />
      )}
      {ctx.household && <Alert>세대 계정은 현재 예약 조회만 지원합니다. 신규 예약 및 일정 변경은 관리사무소에 문의해 주세요.</Alert>}
      {id ? (
        <BookingDetail key={id} id={id} ctx={ctx} onBack={back} />
      ) : creating ? (
        <div className="grid gap-4">
          <div>
            <Button variant="secondary" onClick={back}>
              ← 예약 목록
            </Button>
          </div>
          {ctx.role === "USER" && rid && !ctx.household ? (
            <ReportTarget ctx={ctx} reportId={rid}>
              {(target) => (
                <RequestForm
                  key={target.id}
                  ctx={ctx}
                  target={target}
                  onOpen={onOpen}
                />
              )}
            </ReportTarget>
          ) : isStaff && wid ? (
            <OrderTarget ctx={ctx} id={wid} onOpen={onOpen}>
              {(target) => (
                <RequestForm
                  key={target.id}
                  ctx={ctx}
                  target={target}
                  onOpen={onOpen}
                />
              )}
            </OrderTarget>
          ) : (
            <Alert tone="error">
              현재 역할에서는 해당 예약 요청 화면을 사용할 수 없습니다.
            </Alert>
          )}
        </div>
      ) : choosing && isStaff ? (
        <ChooseOrder
          ctx={ctx}
          onChoose={(i) =>
            setParams({
              workOrderId: String(i),
            })
          }
          onBack={back}
        />
      ) : (
        (!needsResidentScope || residentLocationId != null) && (
          <BookingList
            key={residentLocationId ?? "scope"}
            ctx={ctx}
            onOpen={onOpen}
            onCreate={isStaff?()=>setParams({ view: "choose" }):undefined}
          />
        )
      )}
    </>
  );
}
