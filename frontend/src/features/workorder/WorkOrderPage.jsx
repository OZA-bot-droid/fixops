import { useState } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import { PageHeader } from "../../components/layout/AppLayout";
import { useScope } from "./hooks/useScope";
import { ScopeText } from "./components/ScopeText";
import { Tabs } from "./components/Tabs";
import { RecordList } from "./components/RecordList";
import { RecordForm } from "./components/RecordForm";
import { ReportDetail } from "./report/ReportDetail";
import { OrderDetail } from "./order/OrderDetail";
import { ResidentScopeField } from "./components/ResidentScopeField";

export default function WorkOrderPage() {
  const base = useScope(),
    navigate = useNavigate();
  const [residentLocationId, setResidentLocationId] = useState(null);
  const ctx = { ...base, residentLocationId };
  const needsResidentScope = ctx.role === "USER" && ctx.building;
  const [params, setParams] = useSearchParams();
  const [create, setCreate] = useState(null),
    [revision, setRevision] = useState(0);
  const kind =
    ctx.role === "USER"
      ? "report"
      : ctx.role === "TECHNICIAN"
        ? "order"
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
              ? "내 배정 작업"
              : "작업 관리"
        }
        description="시설 신고, 작업지시 및 진행 상태를 관리합니다."
      />
      <div className="mb-5">
        <ScopeText {...ctx} />
      </div>
      {ctx.role === "ADMIN" && (
        <Tabs
          items={[
            ["report", "신고 관리"],
            ["order", "작업지시 관리"],
          ]}
          value={kind}
          onChange={(k) => setParams({ tab: k })}
        />
      )}
      {!id && needsResidentScope && (
        <ResidentScopeField
          value={residentLocationId}
          onChange={setResidentLocationId}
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
      {create && (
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
