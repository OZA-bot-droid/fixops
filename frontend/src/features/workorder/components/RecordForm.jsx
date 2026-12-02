import { useState } from "react";
import { Alert, Field } from "../../../components/ui";
import { reports } from "../api/reportApi";
import { orders } from "../api/workOrderApi";
import { PRIORITIES, labels } from "../utils/constants";
import { ActionModal } from "./ActionModal";
import { ScopeText } from "./ScopeText";
import { Info } from "./Info";
import { LocationField } from "./LocationField";
import { positive, inScope, sameId } from "../utils/ids";
import { locationName } from "../utils/displayNames";
import { AssetField } from "./AssetField";
import { selectableAssets } from "../utils/assets";

export function RecordForm({ mode, ctx, item, onClose, onSuccess }) {
  const editing = mode === "editReport",
    conversion = mode === "convert",
    followUp = mode === "followUp",
    isReport = mode === "newReport" || editing;

  // 세대 ID
  const [loc, setLoc] = useState(
    item?.locationId ?? ctx.residentLocationId ?? "",
  );

  const [assetId, setAssetId] = useState(
    followUp ? String(item?.assetId ?? "") : "",
  );

  function changeLocation(value) {
    if (!sameId(loc, value)) setAssetId("");
    setLoc(value);
  }

  // 입주민 여부 변수
  const residentReport = isReport && ctx.role === "USER" && ctx.building;

  return (
    <ActionModal
      title={
        editing
          ? "신고 수정"
          : conversion
            ? "신고 기반 작업지시 생성"
            : followUp
              ? "후속 작업지시 등록"
              : isReport
                ? "신고 등록"
                : "작업지시 등록"
      }
      onClose={onClose}
      onSuccess={onSuccess}
      build={(f) => {
        const title = String(f.get("title") ?? "").trim();
        if (!title || title.length > 200)
          throw new Error("제목을 1~200자로 입력해 주세요.");
        const locationId = positive(loc);

        // 관리자 작업지시 등록 시 장소 유효성 확인
        if (ctx.role === "ADMIN" && !isReport && !conversion) {
          if (
            ctx.locationsLoading ||
            ctx.locationsError ||
            !(ctx.locations ?? []).some(
              (item) => sameId(item.id, locationId) && item.status === "ACTIVE",
            )
          ) {
            throw new Error("등록된 활성 작업 위치를 선택해 주세요.");
          }
        }

        // 후속 작업지시 등록 검증
        if (followUp) {
          // 관리자 권한, 작업 상태 및 조직·단지 범위 검증
          if (
            ctx.role !== "ADMIN" ||
            !item ||
            !["COMPLETED", "CANCELLED"].includes(item.status) ||
            !inScope(item, ctx.scope)
          ) {
            throw new Error(
              "완료 또는 취소된 작업지시에서만 후속 작업을 생성할 수 있습니다.",
            );
          }

          // 기존 작업지시와 작업 위치 일치 여부 검증
          if (!sameId(item.locationId, locationId)) {
            throw new Error("기존 작업지시와 작업 위치가 일치하지 않습니다.");
          }
        }

        if (
          residentReport &&
          !ctx.residentUnits.some((unit) => unit.locationId === locationId)
        ) {
          throw new Error("접근 가능한 본인 세대를 선택해 주세요.");
        }

        if (
          residentReport &&
          !editing &&
          locationId !== ctx.residentLocationId
        ) {
          throw new Error(
            "선택된 세대 정보가 변경되었습니다. 다시 확인해 주세요.",
          );
        }

        const selectedAssetId = isReport
          ? null
          : positive(ctx.role === "ADMIN" ? assetId : f.get("assetId"), true);

        if (
          ctx.role === "ADMIN" &&
          selectedAssetId != null &&
          !selectableAssets(ctx, locationId).some((asset) =>
            sameId(asset.id, selectedAssetId),
          )
        ) {
          throw new Error(
            "선택한 작업 위치에 등록된 활성 설비를 선택해 주세요. 설비가 필요하지 않다면 선택 안 함으로 변경하세요.",
          );
        }

        const values = {
          locationId,
          title,
          description: String(f.get("description") ?? ""),
        };
        if (editing) return values;
        return {
          ...ctx.scope,
          ...values,

          ...(!isReport
            ? {
                reportId: conversion ? item.id : null,

                assetId: selectedAssetId,

                // 후속 작업일 경우에만 기존 작업 ID 연결
                relatedWorkOrderId: followUp ? positive(item.id) : null,

                priority: f.get("priority"),
              }
            : {}),
        };
      }}
      execute={(body) =>
        editing
          ? reports.update(item.id, body)
          : isReport
            ? reports.create(body)
            : orders.create(body)
      }
    >
      <ScopeText {...ctx} />
      {conversion ? (
        <Info
          items={[
            ["원본 신고", `#${item.id}`],
            ["신고 위치", locationName(ctx, item.locationId)],
          ]}
        />
      ) : residentReport ? (
        <>
          <Field
            label="신고 위치"
            as="select"
            required
            value={loc}
            disabled={!editing || ctx.residentUnits.length === 0}
            onChange={(e) => setLoc(e.target.value)}
            className="disabled:bg-fixops-background disabled:text-fixops-muted disabled:cursor-not-allowed disabled:opacity-100"
          >
            <option value="">세대를 선택하세요.</option>

            {ctx.residentUnits.map((unit) => (
              <option key={unit.locationId} value={unit.locationId}>
                {unit.buildingNo}동 {unit.unitNo}호
              </option>
            ))}
          </Field>

          {ctx.residentUnits.length === 0 && (
            <Alert>
              조회 가능한 본인 세대가 없습니다. 세대 등록 상태를 확인해 주세요.
            </Alert>
          )}
        </>
      ) : ctx.role === "USER" ? (
        <Field
          label="작업 장소 ID (임시 통합)"
          type="number"
          min="1"
          step="1"
          required
          value={loc}
          onChange={(e) => setLoc(e.target.value)}
          hint="실제 장소 ID를 입력하세요."
        />
      ) : (
        <LocationField
          ctx={ctx}
          value={loc}
          onChange={changeLocation}
          disabled={followUp}
        />
      )}
      <Field
        label="제목"
        name="title"
        required
        maxLength={200}
        defaultValue={followUp ? "" : (item?.title ?? "")}
      />

      <Field
        label="내용"
        name="description"
        as="textarea"
        defaultValue={followUp ? "" : (item?.description ?? "")}
      />
      {!isReport && (
        <>
          <Field
            label="우선순위"
            name="priority"
            as="select"
            defaultValue="MEDIUM"
          >
            {PRIORITIES.map((p) => (
              <option key={p} value={p}>
                {labels[p]}
              </option>
            ))}
          </Field>
          {ctx.role === "ADMIN" ? (
            <AssetField
              ctx={ctx}
              locationId={loc}
              value={assetId}
              onChange={setAssetId}
            />
          ) : (
            <Field
              label="설비 ID (선택)"
              name="assetId"
              type="number"
              min="1"
              defaultValue={followUp ? (item?.assetId ?? "") : ""}
            />
          )}
          <Field
            label="연관 작업지시"
            value={followUp ? item.title : ""}
            placeholder="미지정"
            disabled
            className="disabled:bg-fixops-background disabled:text-fixops-muted disabled:cursor-not-allowed disabled:opacity-100"
          />
        </>
      )}
    </ActionModal>
  );
}
