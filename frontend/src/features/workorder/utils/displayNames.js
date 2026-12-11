// 이름 표시용 공통 함수
import { sameId } from "./ids";

// 동·호수 접미사 처리
function withSuffix(value, suffix) {
  const name = String(value ?? "").trim();

  return /^\d+$/.test(name) ? `${name}${suffix}` : name;
}

// 장소 이름 표시
export function locationName(ctx, locationId) {
  if (locationId == null) {
    return "—";
  }

  // 1. 일반 입주민의 본인 세대
  const residentUnit = ctx.residentUnits?.find((unit) =>
    sameId(unit.locationId, locationId),
  );

  if (residentUnit) {
    return `${withSuffix(residentUnit.buildingNo, "동")} ${withSuffix(
      residentUnit.unitNo,
      "호",
    )}`;
  }

  // 2. 관리자 및 기술자의 장소 목록
  const locations = ctx.locations ?? [];

  const location = locations.find((item) => sameId(item.id, locationId));

  if (location) {
    const parent =
      location.parentId == null
        ? null
        : locations.find((item) => sameId(item.id, location.parentId));

    // 아파트 동
    if (location.locationType === "BUILDING") {
      return withSuffix(location.name, "동");
    }

    // 아파트 세대
    if (location.locationType === "UNIT") {
      const unitName = withSuffix(location.name, "호");

      return parent ? `${withSuffix(parent.name, "동")} ${unitName}` : unitName;
    }

    // 공용시설
    if (location.locationType === "COMMON_AREA") {
      return parent?.locationType === "BUILDING"
        ? `${withSuffix(parent.name, "동")} ${location.name}`
        : location.name;
    }

    // 공장 생산라인 및 설비 위치
    if (
      parent &&
      ["LINE", "EQUIPMENT_LOCATION"].includes(location.locationType)
    ) {
      return `${parent.name} ${location.name}`;
    }

    return location.name;
  }

  if (ctx.locationsLoading) {
    return "장소 조회 중…";
  }

  if (ctx.locationsError) {
    return "장소 조회 실패";
  }

  return `장소 #${locationId} (이름 확인 불가)`;
}

// 회원 이름 표시
export function memberName(ctx, memberId, displayName = null) {
  // 1. 표시 대상 회원이 없는 경우
  if (memberId == null) {
    return "—";
  }

  // 2. 백엔드에서 반환한 회원 이름 우선 사용
  if (typeof displayName === "string" && displayName.trim()) {
    return displayName.trim();
  }

  // 3. 로그인한 본인의 이름
  if (sameId(ctx?.actor, memberId) && ctx?.actorName) {
    return ctx.actorName;
  }

  // 4. 조직 구성원 목록에서 조회
  const member = ctx?.members?.find((item) => sameId(item.member_id, memberId));

  if (member) {
    const name = member.display_name || member.name;

    if (typeof name === "string" && name.trim()) {
      return name.trim();
    }
  }

  // 5. 회원 정보 조회 중
  if (ctx?.membersLoading) {
    return "이름 조회 중…";
  }

  // 6. 회원 정보 조회 실패
  if (ctx?.membersError) {
    return "이름 조회 실패";
  }

  // 7. 조회 가능한 회원 정보가 없는 경우
  return "이름 확인 불가";
}

/**
 * 작업지시의 방문 예약 주체 표시
 */
export function bookingOwnerName(ctx, workOrder) {
  // 서버에서 예약 주체 이름을 제공하는 경우 우선 사용
  if (workOrder.bookingOwnerName) {
    return workOrder.bookingOwnerName;
  }

  // 예약 주체별 이름 또는 역할 표시
  switch (workOrder.bookingOwnerRole) {
    case "ADMIN":
      return workOrder.reportedByName || memberName(ctx, workOrder.reportedBy);

    case "TECHNICIAN":
      return workOrder.assignedTo != null
        ? workOrder.assignedToName || memberName(ctx, workOrder.assignedTo)
        : "미배정";

    case "USER":
      // 작업지시 등록자와 원본 신고자는 다를 수 있으므로
      // 확인되지 않은 회원 이름을 표시하지 않는다.
      return "신고자 (입주민)";

    default:
      return "미설정";
  }
}
