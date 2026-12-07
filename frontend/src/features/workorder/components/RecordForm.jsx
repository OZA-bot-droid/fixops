import { useState } from "react";
import { Alert, Field } from "../../../components/ui";
import { reports } from "../api/reportApi";
import { orders } from "../api/workOrderApi";
import { PRIORITIES, labels } from "../utils/constants";
import { ActionModal } from "./ActionModal";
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

  // 기술자 여부
  const isTechnician = ctx.role === "TECHNICIAN";

  // 관리자 및 기술자 여부
  const isStaff = ["ADMIN", "TECHNICIAN"].includes(ctx.role);

  // 기술자 신고 직접 접수 여부
  const technicianAccept = conversion && isTechnician;

  // 기술자 직접 작업지시 등록 여부
  const technicianDirect = mode === "newWork" && isTechnician;

  // 본인 자동 배정 여부
  const selfAssign = technicianAccept || technicianDirect;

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
            ? technicianAccept
              ? "신고 접수 및 작업지시 생성"
              : "신고 기반 작업지시 생성"
            : followUp
              ? "후속 작업지시 등록"
              : isReport
                ? "신고 등록"
                : "작업지시 등록"
      }
      // 모달 기능 설명 추가
      description={
        editing
          ? "등록한 신고의 제목과 내용을 수정합니다."
          : conversion
            ? technicianAccept
              ? "신고 내용을 확인하여 작업지시를 생성합니다. 생성된 작업은 본인에게 자동 배정됩니다."
              : "접수된 신고를 기반으로 작업지시를 생성합니다."
            : followUp
              ? "완료 또는 취소된 작업과 연관된 후속 작업지시를 생성합니다."
              : isReport
                ? "시설 고장이나 불편 사항을 신고합니다."
                : technicianDirect
                  ? "직접 발견한 시설 고장에 대한 작업지시를 등록합니다. 생성된 작업은 본인에게 자동 배정됩니다."
                  : "시설 유지보수에 필요한 신규 작업지시를 등록합니다."
      }
      onClose={onClose}
      onSuccess={onSuccess}
      build={(f) => {
        // 기술자는 직접 등록 또는 신고 접수 가능
        if (isTechnician && !(technicianDirect || (conversion && item?.id))) {
          throw new Error(
            "기술자는 작업지시 직접 등록 또는 신고 접수를 통해서만 작업을 생성할 수 있습니다.",
          );
        }

        // 신고 접수 가능 상태 검증
        if (
          conversion &&
          (!item ||
            item.status !== "REPORTED" ||
            item.workOrderId != null ||
            !inScope(item, ctx.scope))
        ) {
          throw new Error(
            "접수 가능한 신고가 아닙니다. 최신 신고 정보를 확인해 주세요.",
          );
        }

        const title = String(f.get("title") ?? "").trim();

        if (!title || title.length > 200)
          throw new Error("제목을 1~200자로 입력해 주세요.");
        const locationId = positive(loc);

        // 관리자 및 기술자 직접 작업지시 등록 시 장소 검증
        if (isStaff && !isReport && !conversion) {
          const selectedLocation = (ctx.locations ?? []).find(
            (location) =>
              sameId(location.id, locationId) &&
              inScope(location, ctx.scope) &&
              location.status === "ACTIVE",
          );

          if (ctx.locationsLoading || ctx.locationsError || !selectedLocation) {
            throw new Error("등록된 활성 작업 위치를 선택해 주세요.");
          }

          // 기술자 직접 등록은 개인 세대 제외
          if (technicianDirect && selectedLocation.locationType === "UNIT") {
            throw new Error("개인 세대 작업은 신고 접수를 통해 등록해 주세요.");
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

        const selectedAssetId = isReport ? null : positive(assetId, true);

        if (
          isStaff &&
          selectedAssetId != null &&
          !selectableAssets(ctx, locationId).some((asset) =>
            sameId(asset.id, selectedAssetId),
          )
        ) {
          throw new Error(
            "선택한 작업 위치에 등록된 활성 설비를 선택해 주세요. 설비가 필요하지 않다면 선택 안 함으로 변경하세요.",
          );
        }

        const estimatedDurationMinutes = Number(
          f.get("estimatedDurationMinutes"),
        );

        if (
          !isReport &&
          (!Number.isInteger(estimatedDurationMinutes) ||
            estimatedDurationMinutes < 30 ||
            estimatedDurationMinutes > 480 ||
            estimatedDurationMinutes % 30 !== 0)
        ) {
          throw new Error(
            "예상 소요시간은 30분부터 8시간까지 30분 단위로 선택해 주세요.",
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

                // 예상 방문 소요시간 추가
                estimatedDurationMinutes,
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
          ctx={
            technicianDirect
              ? {
                  ...ctx,
                  locations: (ctx.locations ?? []).filter(
                    (location) => location.locationType !== "UNIT",
                  ),
                }
              : ctx
          }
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
          {/* 기술자 직접 접수 시 본인 자동 배정 */}
          {selfAssign && (
            <Field
              label="담당 기술자"
              value={
                ctx.actorName
                  ? `${ctx.actorName} (본인 자동 배정)`
                  : "본인 자동 배정"
              }
              disabled
              className="disabled:bg-fixops-background disabled:text-fixops-muted disabled:cursor-not-allowed disabled:opacity-100"
              hint="작업지시 생성과 동시에 본인에게 배정됩니다."
            />
          )}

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

          <Field
            label="예상 소요시간"
            name="estimatedDurationMinutes"
            as="select"
            defaultValue="60"
            required
          >
            {Array.from({ length: 16 }, (_, i) => {
              const minutes = (i + 1) * 30;

              const hours = Math.floor(minutes / 60);
              const remainder = minutes % 60;

              const label =
                hours === 0
                  ? `${remainder}분`
                  : remainder === 0
                    ? `${hours}시간`
                    : `${hours}시간 ${remainder}분`;

              return (
                <option key={minutes} value={minutes}>
                  {label}
                </option>
              );
            })}
          </Field>

          {isStaff && (
            <AssetField
              ctx={ctx}
              locationId={loc}
              value={assetId}
              onChange={setAssetId}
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
