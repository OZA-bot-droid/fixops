import { useState } from "react";
import { assetsForCategory } from "../utils/publicReportOptions.mjs";
import { Alert, Button, Field } from "../../../components/ui";
import { reports } from "../api/reportApi";
import { orders } from "../api/workOrderApi";
import { PRIORITIES, labels } from "../utils/constants";
import { ActionModal } from "./ActionModal";
import { Info } from "./Info";
import { LocationField } from "./LocationField";
import { positive, inScope, sameId } from "../utils/ids";
import { locationName } from "../utils/displayNames";
import { AssetField } from "./AssetField";
import { assetName, selectableAssets } from "../utils/assets";
import { PhotoPicker } from "./PhotoPicker";
import { workOrderPhotos } from "../api/workOrderPhotoApi";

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

  // 설비 ID (신고 수정/접수 시 원본 신고의 설비를 초기값으로 사용)
  const [assetId, setAssetId] = useState(
    followUp || editing || conversion ? String(item?.assetId ?? "") : "",
  );
  const residentReport = isReport && ctx.role === "USER" && ctx.building;
  const publicReportEnabled = residentReport && ctx.household;
  const [reportTarget, setReportTarget] = useState(
    publicReportEnabled && editing &&
      (item?.assetId != null || !ctx.residentUnits.some((unit) => sameId(unit.locationId, item?.locationId)))
      ? "PUBLIC_FACILITY" : "UNIT",
  );
  const commonAsset = (ctx.reportAssets ?? []).find((asset) => sameId(asset.id, assetId));
  const [chosenCategoryKey, setChosenCategoryKey] = useState(null);
  // 수정 시 원래 설비의 현재 카테고리를 자동 표시한다.
  const categoryKey = chosenCategoryKey ?? String(commonAsset?.categoryKey ?? "");
  const categoryAssets = assetsForCategory(ctx.reportAssets ?? [], categoryKey);

  function changeReportTarget(value) {
    setReportTarget(value);
    setChosenCategoryKey("");
    setAssetId("");
    setLoc(value === "UNIT" ? (ctx.residentLocationId ?? "") : "");
  }

  function changeReportCategory(value) {
    setChosenCategoryKey(value);
    setAssetId("");
    setLoc("");
  }

  function changeReportAsset(value) {
    const selected = categoryAssets.find((asset) => sameId(asset.id, value));
    setAssetId(value);
    setLoc(selected?.locationId ?? "");
  }

  // 첨부할 사진 목록
  const [photos, setPhotos] = useState([]);

  // 신고 수정 시 기존 사진 교체 여부
  const [replacePhotos, setReplacePhotos] = useState(false);

  function changeLocation(value) {
    if (!sameId(loc, value)) setAssetId("");
    setLoc(value);
  }

  return (
    <ActionModal
      title={
        editing
          ? "신고 수정"
          : conversion
            ? technicianAccept
              ? "신고 접수"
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

        if (residentReport) {
          if (publicReportEnabled && reportTarget === "PUBLIC_FACILITY") {
            if (ctx.reportAssetsLoading || ctx.reportAssetsError ||
                !commonAsset || commonAsset.categoryKey !== categoryKey ||
                !sameId(commonAsset.locationId, locationId))
              throw new Error("조회 가능한 공용설비를 선택해 주세요.");
          } else {
            if (!ctx.residentUnits.some((unit) => sameId(unit.locationId, locationId)))
              throw new Error("접근 가능한 본인 세대를 선택해 주세요.");
            if (!editing && !sameId(locationId, ctx.residentLocationId))
              throw new Error("선택된 세대 정보가 변경되었습니다. 다시 확인해 주세요.");
          }
        }

        const selectedAssetId = isReport
          ? (publicReportEnabled && reportTarget === "PUBLIC_FACILITY" ? positive(assetId) : null)
          : positive(assetId, true);

        if (
          isStaff &&
          !(conversion && item?.assetId != null) &&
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
          ...(isReport ? { assetId: selectedAssetId } : {}),
          title,
          description: String(f.get("description") ?? ""),
        };

        // 사진 개수 최종 검증
        if (photos.length > 3) {
          throw new Error("사진은 최대 3장까지 첨부할 수 있습니다.");
        }

        // 신고 수정
        if (editing) {
          return {
            values,

            // 현재 선택된 사진 목록 복사
            photos: [...photos],

            // 기존 사진 교체 여부
            replacePhotos,
          };
        }

        // 신규 신고 및 작업지시 등록
        return {
          values: {
            ...ctx.scope,
            ...values,

            ...(!isReport
              ? {
                  // 신고 기반 작업지시
                  reportId: conversion ? item.id : null,

                  // 선택한 설비
                  assetId: selectedAssetId,

                  // 후속 작업지시 연결
                  relatedWorkOrderId: followUp ? positive(item.id) : null,

                  // 작업 우선순위
                  priority: f.get("priority"),

                  // 예상 소요시간
                  estimatedDurationMinutes,
                }
              : {}),
          },

          // 첨부 사진 목록
          photos: [...photos],

          // 신규 등록은 기존 사진 교체 대상 아님
          replacePhotos: false,
        };
      }}
      execute={({ values, photos, replacePhotos }) => {
        // =====================================================
        // 1. 기존 신고 수정
        // =====================================================

        if (editing) {
          // 기존 사진을 교체하거나 삭제하는 경우
          if (replacePhotos) {
            return workOrderPhotos.updateReport(item.id, values, photos, true);
          }

          // 제목 및 신고 내용만 수정
          return reports.update(item.id, values);
        }

        // =====================================================
        // 2. 신규 신고 등록
        // =====================================================

        if (isReport) {
          // 사진이 없는 경우
          if (photos.length === 0) {
            return reports.create(values);
          }

          // 사진이 포함된 신고 등록
          return workOrderPhotos.createReport(values, photos);
        }

        // =====================================================
        // 3. 작업지시 등록
        // =====================================================

        // 사진 없는 작업지시 등록
        if (photos.length === 0) {
          return orders.create(values);
        }

        // 사진 포함 작업지시 등록
        return workOrderPhotos.createWorkOrder(values, photos);
      }}
    >
      {conversion ? (
        <Info
          items={[
            ["원본 신고", `#${item.id}`],
            ["신고 위치", item.locationName || locationName(ctx, item.locationId)],
          ]}
        />
      ) : residentReport ? (
        <>
          {publicReportEnabled && (
            <Field label="신고 대상" as="select" value={reportTarget}
              onChange={(e) => changeReportTarget(e.target.value)}>
              <option value="UNIT">본인 세대</option>
              <option value="PUBLIC_FACILITY">공용시설</option>
            </Field>
          )}
          {publicReportEnabled && reportTarget === "PUBLIC_FACILITY" ? (
            <>
              <Field label="공용시설 종류" as="select" required value={categoryKey}
                disabled={ctx.reportAssetsLoading || !!ctx.reportAssetsError}
                onChange={(e) => changeReportCategory(e.target.value)}>
                <option value="">공용시설 종류를 선택하세요.</option>
                {(ctx.reportCategories ?? []).map((category) => (
                  <option key={category.key} value={category.key}>{category.name}</option>
                ))}
              </Field>
              <Field label="공용설비" as="select" required value={assetId}
                disabled={ctx.reportAssetsLoading || !!ctx.reportAssetsError || !categoryKey}
                onChange={(e) => changeReportAsset(e.target.value)}>
                <option value="">공용설비를 선택하세요.</option>
                {categoryAssets.map((asset) => (
                  <option key={asset.id} value={asset.id}>
                    {asset.locationName} · {asset.name}
                  </option>
                ))}
              </Field>
              {ctx.reportAssetsLoading ? (
                <p className="text-sm text-fixops-muted">공용설비 조회 중…</p>
              ) : ctx.reportAssetsError ? (
                <>
                  <Alert tone="error">{ctx.reportAssetsError}</Alert>
                  <Button type="button" variant="secondary" onClick={ctx.reloadReportAssets}>다시 조회</Button>
                </>
              ) : !commonAsset && assetId ? (
                <Alert>기존 설비가 조회되지 않습니다. 신고 가능한 공용시설 종류와 설비를 다시 선택해 주세요.</Alert>
              ) : !ctx.reportCategories?.length ? (
                <Alert>신고 가능한 공용시설 종류가 없습니다.</Alert>
              ) : categoryKey && !categoryAssets.length ? (
                <Alert>선택한 종류에 등록된 활성 공용설비가 없습니다.</Alert>
              ) : null}
              <Field label="신고 위치" value={commonAsset?.locationName ??
                (editing && sameId(item?.assetId, assetId) ? item?.locationName ?? "" : "")} disabled />
              <p className="text-sm text-fixops-muted">공용시설 방문 일정은 담당 기술자가 관리합니다.</p>
            </>
          ) : (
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

      {/* 작업지시 설비 선택 */}
      {!isReport && isStaff && (
        conversion && item?.assetId != null ? (
          <Field label="신고 대상 설비" value={item.assetName || assetName(ctx, item.assetId)}
            disabled hint="신고에 연결된 설비는 작업지시로 승계됩니다." />
        ) : (
          <AssetField ctx={ctx} locationId={loc} value={assetId} onChange={setAssetId} />
        )
      )}

      {/* 연관 작업지시가 있는 경우에만 표시 */}
      {!isReport && followUp && item?.id && (
        <Field
          label="연관 작업지시"
          value={item.title || `WO-${item.id}`}
          disabled
          className="disabled:bg-fixops-background disabled:text-fixops-muted disabled:cursor-not-allowed disabled:opacity-100"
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

      {/* ===================================================== */}
      {/* 신고 및 작업지시 공통 사진 첨부 영역 */}
      {/* ===================================================== */}

      {/* 신고 수정 시 기존 사진 교체 여부 선택 */}
      {editing && (
        <label className="flex items-start gap-2 rounded-xl border p-3">
          <input
            type="checkbox"
            checked={replacePhotos}
            onChange={(e) => {
              setReplacePhotos(e.target.checked);

              // 기존 사진 유지로 변경하면
              // 새로 선택한 사진은 초기화
              if (!e.target.checked) {
                setPhotos([]);
              }
            }}
          />

          <div className="grid gap-1">
            <span className="text-sm font-medium">기존 첨부 사진 변경</span>

            <span className="text-xs text-fixops-muted">
              선택하지 않으면 기존 사진이 유지됩니다.
            </span>
          </div>
        </label>
      )}

      {/* 신규 신고 및 작업지시 사진 첨부 */}
      {/* 신고 수정 시 사진 변경을 선택한 경우에도 표시 */}
      {(!editing || replacePhotos) && (
        <PhotoPicker files={photos} onChange={setPhotos} />
      )}

      {/* 신고 사진 교체 안내 */}
      {editing && replacePhotos && (
        <Alert>
          기존 첨부 사진은 새로 선택한 사진으로 교체됩니다. 사진을 선택하지 않고
          저장하면 기존 사진이 모두 삭제됩니다.
        </Alert>
      )}

      {/* ===================================================== */}
      {/* 작업지시 전용 입력 영역 */}
      {/* ===================================================== */}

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
        </>
      )}
    </ActionModal>
  );
}
