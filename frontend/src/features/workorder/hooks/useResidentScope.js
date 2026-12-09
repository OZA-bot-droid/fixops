import { useState } from "react";
import { myResidentUnits } from "../../member/complexApi";
import { useQuery } from "./useQuery";
import { positive } from "../utils/ids";

export function useResidentScope(base) {
  const { organizationId, complexId } = base.scope;

  // 1. 아파트 입주민인 경우에만 본인 세대 조회
  const required = base.role === "USER" && base.building;

  const enabled =
    required &&
    organizationId != null &&
    complexId != null &&
    base.actor != null;

  // 2. 사용자, 조직, 단지별 조회 범위 구분
  const scopeKey = JSON.stringify([
    base.actor,
    organizationId,
    complexId,
    base.role,
    required,
  ]);

  const [selection, setSelection] = useState(null);

  const queryKey = scopeKey;

  // 3. 기존 공통 useQuery Hook 사용
  const query = useQuery(queryKey, async (signal) => {
    if (!enabled) {
      return [];
    }

    const data = await myResidentUnits(organizationId, complexId, signal);

    if (!Array.isArray(data)) {
      throw new Error("본인 세대 응답 형식이 올바르지 않습니다.");
    }

    return data.map((unit) => ({
      locationId: positive(unit.location_id),
      buildingNo: unit.building_no,
      unitNo: unit.unit_no,
    }));
  });

  // 4. 조회된 본인 세대 목록
  const residentUnits =
    enabled && !query.loading && !query.error ? (query.data ?? []) : [];

  // 5. 현재 범위에서 선택된 세대 확인
  const selectedId = selection?.key === queryKey ? selection.locationId : null;

  const residentUnit =
    residentUnits.find((unit) => unit.locationId === selectedId) ??
    (residentUnits.length === 1 ? residentUnits[0] : null);

  // 6. 세대 선택
  function selectResidentLocation(value) {
    if (value === "" || value == null) {
      setSelection(null);
      return;
    }

    const locationId = positive(value);

    if (!residentUnits.some((unit) => unit.locationId === locationId)) {
      return;
    }

    setSelection({
      key: queryKey,
      locationId,
    });
  }

  // 7. 세대 목록 재조회
  function reload() {
    if (!enabled) {
      return false;
    }

    if (!query.reload()) {
      return false;
    }

    setSelection(null);

    return true;
  }

  return {
    required,
    residentUnits,
    residentUnit,
    residentLocationId: residentUnit?.locationId ?? null,
    selectResidentLocation,
    loading: enabled && query.loading,
    error: enabled ? query.error : "",
    reload,
  };
}
