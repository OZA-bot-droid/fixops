import { useState } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import { PageHeader } from "../../components/layout/AppLayout";
import { useScope } from "./hooks/useScope";
import { Tabs } from "./components/Tabs";
import { RecordList } from "./components/RecordList";
import { RecordForm } from "./components/RecordForm";
import { ReportDetail } from "./report/ReportDetail";
import { OrderDetail } from "./order/OrderDetail";
import { ResidentScopeField } from "./components/ResidentScopeField";
import { useResidentScope } from "./hooks/useResidentScope";
import { useAssetNames } from "./hooks/useAssetNames";

export default function WorkOrderPage() {
  const base = useScope();

  return (
    <WorkOrderContent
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

function WorkOrderContent({ base }) {
  const navigate = useNavigate();

  const resident = useResidentScope(base);
  const assetData = useAssetNames(
    base.scope,
    base.role,
    base.actor,
    base.building,
  );

  const residentLocationId = resident.residentLocationId;

  const ctx = {
    ...base,
    ...assetData,
    residentLocationId,
    residentUnit: resident.residentUnit,
    residentUnits: resident.residentUnits,
  };

  const needsResidentScope = resident.required;
  const [params, setParams] = useSearchParams();
  const [create, setCreate] = useState(null),
    [revision, setRevision] = useState(0);
  const kind =
    ctx.role === "USER"
      ? "report"
      : ctx.role === "TECHNICIAN"
        ? params.get("tab") === "report"
          ? "report"
          : "order"
        : params.get("tab") === "order"
          ? "order"
          : "report";
  const id = params.get("id");
  const open = (k, id) => setParams({ tab: k, id: String(id) });
  const back = () => setParams({ tab: kind });
  const goBooking = (p) => navigate(`/booking?${new URLSearchParams(p)}`);
  return (
    <>
      <PageHeader
        title={
          ctx.role === "USER"
            ? "내 신고"
            : ctx.role === "TECHNICIAN"
              ? "작업 관리"
              : "작업 관리"
        }
        description={
          ctx.role === "USER"
            ? "시설 고장 및 불편 사항을 신고하고 처리 현황을 확인합니다."
            : ctx.role === "TECHNICIAN"
              ? "접수 가능한 신고를 확인하고 담당 작업을 관리합니다."
              : "시설 신고, 작업지시 및 진행 상태를 관리합니다."
        }
      />

      {["ADMIN", "TECHNICIAN"].includes(ctx.role) && (
        <Tabs
          items={
            ctx.role === "TECHNICIAN"
              ? [
                  ["report", "신고 접수"],
                  ["order", "내 배정 작업"],
                ]
              : [
                  ["report", "신고 관리"],
                  ["order", "작업지시 관리"],
                ]
          }
          value={kind}
          onChange={(k) => setParams({ tab: k })}
        />
      )}

      {!id && needsResidentScope && (
        <ResidentScopeField
          residentUnits={resident.residentUnits}
          value={residentLocationId}
          onChange={resident.selectResidentLocation}
          loading={resident.loading}
          error={resident.error}
          onReload={resident.reload}
        />
      )}
      {id ? (
        kind === "report" ? (
          <ReportDetail
            key={id}
            id={id}
            ctx={ctx}
            onBack={back}
            onOrder={(i) => open("order", i)}
            goBooking={goBooking}
          />
        ) : (
          <OrderDetail
            key={id}
            id={id}
            ctx={ctx}
            onBack={back}
            onOrder={(i) => open("order", i)}
            goBooking={goBooking}
          />
        )
      ) : (
        (!needsResidentScope || residentLocationId != null) && (
          <RecordList
            key={`${kind}:${revision}:${residentLocationId ?? ""}`}
            kind={kind}
            ctx={ctx}
            onOpen={(i) => open(kind, i)}
            onCreate={
              ctx.role === "USER"
                ? () => setCreate("newReport")
                : ctx.role === "ADMIN" && kind === "order"
                  ? () => setCreate("newWork")
                  : undefined
            }
          />
        )
      )}
      {create && (!needsResidentScope || residentLocationId != null) && (
        <RecordForm
          mode={create}
          ctx={ctx}
          onClose={() => {
            setCreate(null);
            setRevision((r) => r + 1);
          }}
          onSuccess={(result) => {
            setCreate(null);
            setRevision((r) => r + 1);
            open(create === "newReport" ? "report" : "order", result.id);
          }}
        />
      )}
    </>
  );
}
