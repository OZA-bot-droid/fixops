export const LOCATION_LABELS = Object.freeze({
  COMPLEX: "공동주택 단지",
  BUILDING: "동",
  UNIT: "세대",
  COMMON_AREA: "공용 공간",
  FACTORY: "공장",
  AREA: "작업 구역",
  LINE: "생산 라인",
  EQUIPMENT_LOCATION: "설비 설치 위치",
});
export const VIRTUAL_NO_DONG_CODE = "0";
export const VIRTUAL_NO_DONG_LABEL = "단일동";
export const CHILD_TYPES = Object.freeze({
  COMPLEX: ["BUILDING", "COMMON_AREA"],
  BUILDING: ["UNIT", "COMMON_AREA"],
  FACTORY: ["AREA"],
  AREA: ["LINE"],
  LINE: ["EQUIPMENT_LOCATION"],
  UNIT: [],
  COMMON_AREA: [],
  EQUIPMENT_LOCATION: [],
});
export function allowedTypes(kind, parent) {
  if (parent)
    return parent.status === "ACTIVE"
      ? CHILD_TYPES[parent.locationType] || []
      : [];
  return kind === "BUILDING"
    ? ["COMPLEX"]
    : kind === "FACTORY"
      ? ["FACTORY"]
      : [];
}
const locationCollator = new Intl.Collator("ko", {
  numeric: true,
  sensitivity: "base",
});
const compareText = (a, b) =>
  locationCollator.compare(String(a ?? ""), String(b ?? "")) ||
  String(a ?? "").localeCompare(String(b ?? ""), "ko");

// Flatten the sorted tree in parent-first order so each building stays beside its units.
export function flattenLocations(nodes, depth = 0) {
  return nodes.flatMap((node) => [
    { ...node, depth },
    ...flattenLocations(node.children, depth + 1),
  ]);
}

// 위치명은 그대로 두고 화면에 표시할 때만 동·호 접미사를 보완한다. 층수만 있는 호명은 층으로 표시한다.
export function displayLocationName(location) {
  let name = String(location?.name ?? "").trim();
  if (
    location?.locationType === "BUILDING" &&
    location?.code === VIRTUAL_NO_DONG_CODE
  ) {
    return VIRTUAL_NO_DONG_LABEL;
  }
  const floorOnly =
    location?.locationType === "UNIT" && /^(?:지하)?\d+층호?$/u.test(name);
  if (floorOnly) return name.endsWith("호") ? name.slice(0, -1) : name;
  const suffix = location?.locationType === "UNIT" ? "호" : "";
  return suffix && !name.endsWith(suffix) ? `${name}${suffix}` : name;
}

// 동 선택 영역에서는 숫자만 등록된 동에도 화면에서 '동' 접미사를 붙인다.
export function displayBuildingName(location) {
  const name = displayLocationName(location);
  if (location?.locationType !== "BUILDING" || name === VIRTUAL_NO_DONG_LABEL) {
    return name;
  }
  return /^\d+$/u.test(name) ? `${name}동` : name;
}

// 설비 목록과 수정 화면에서 위치의 마지막 이름만 보이지 않도록 전체 상위 경로를 만든다.
export function locationPathMap(locations) {
  const byId = new Map(
    locations.map((location) => [String(location.id), location]),
  );
  const paths = new Map();

  for (const location of locations) {
    const names = [];
    const visited = new Set();
    let current = location;
    while (current && !visited.has(String(current.id)) && names.length < 32) {
      visited.add(String(current.id));
      names.unshift(displayLocationName(current));
      current =
        current.parentId == null ? null : byId.get(String(current.parentId));
    }
    paths.set(String(location.id), names.join(" > "));
  }

  return paths;
}

const locationRank = (type) =>
  type === "BUILDING" || type === "UNIT" ? 0 : type === "COMMON_AREA" ? 1 : 0;

const factoryParentTypes = new Set([
  "FACTORY",
  "AREA",
  "LINE",
  "EQUIPMENT_LOCATION",
]);

function sortLocationSiblings(nodes, parentType = null) {
  if (!factoryParentTypes.has(parentType)) {
    nodes.sort(
      (a, b) =>
        locationRank(a.locationType) - locationRank(b.locationType) ||
        compareText(a.code, b.code) ||
        compareText(a.name, b.name) ||
        compareText(a.id, b.id),
    );
  }

  for (const node of nodes) {
    sortLocationSiblings(node.children, node.locationType);
  }
}

export function locationForest(items) {
  const nodes = new Map(
    items.map((item) => [String(item.id), { ...item, children: [] }]),
  );
  const roots = [];
  for (const node of nodes.values()) {
    const parent = nodes.get(String(node.parentId));
    if (!parent || node.parentId == null) {
      roots.push(node);
      continue;
    }
    const seen = new Set([String(node.id)]);
    let cursor = parent;
    while (cursor && !seen.has(String(cursor.id))) {
      seen.add(String(cursor.id));
      cursor =
        cursor.parentId == null ? null : nodes.get(String(cursor.parentId));
    }
    if (cursor) roots.push(node);
    else parent.children.push(node);
  }
  sortLocationSiblings(roots);
  return roots;
}
