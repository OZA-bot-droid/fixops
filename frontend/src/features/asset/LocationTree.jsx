import { useState } from "react";
import { StatusBadge } from "../../components/ui";
import { displayLocationName, LOCATION_LABELS, locationForest } from "./locationRules";

function Node({ node, selectedId, onSelect, expandedBuildingId, onToggleBuilding, collapsedRoots, onToggleRoot, separateUnits = false, buildingStatusFilter = "ALL", depth = 0 }) {
  const isBuilding = node.locationType === "BUILDING";
  const isRoot = separateUnits && depth === 0;
  // 공동주택에서는 동까지만 계층에 남기고, 호수는 선택된 동 전용 목록으로 분리한다.
  const visibleNodeChildren = isRoot && buildingStatusFilter !== "ALL"
    ? node.children.filter(child => child.locationType !== "BUILDING" || child.status === buildingStatusFilter)
    : node.children;
  const children = separateUnits && isBuilding
    ? visibleNodeChildren.filter(child => child.locationType !== "UNIT")
    : visibleNodeChildren;
  const [expanded, setExpanded] = useState(!isBuilding);
  const isExpanded = isRoot
    ? !collapsedRoots.has(String(node.id))
    : isBuilding
      ? String(expandedBuildingId) === String(node.id)
      : expanded;
  const displayName = displayLocationName(node);
  const hasUnitChildren = !separateUnits && node.locationType === "BUILDING"
    && node.children.some(child => child.locationType === "UNIT");
  return <li>
    <div className={`flex items-center gap-2 rounded-lg px-2 py-2 ${String(selectedId) === String(node.id) ? "bg-blue-50" : "hover:bg-fixops-background"}`}>
      {children.length > 0 ? <button type="button" className="h-8 w-8 shrink-0" aria-label={displayName + (isExpanded ? " 접기" : " 펼치기")} aria-expanded={isExpanded} onClick={() => isRoot ? onToggleRoot(node.id) : isBuilding ? onToggleBuilding(node.id) : setExpanded(v => !v)}><span className={`inline-block transition-transform duration-250 ease-in-out motion-reduce:transition-none ${isExpanded ? "rotate-90" : ""}`}>▸</span></button> : <span className="w-8 shrink-0" />}
      <button
        type="button"
        aria-pressed={String(selectedId) === String(node.id)}
        className="flex min-w-0 flex-1 flex-wrap items-center justify-between gap-2 text-left"
        onClick={() => onSelect(node.id)}
      >
        <span className="min-w-0 break-words"><span className="block text-sm font-semibold">{displayName}</span><span className="text-xs text-fixops-muted">{LOCATION_LABELS[node.locationType] || node.locationType} · {node.code}</span></span>
        <StatusBadge status={node.status} />
      </button>
    </div>
    {depth < 32 && children.length > 0 && (
      <div
        inert={!isExpanded}
        aria-hidden={!isExpanded}
        className={`grid transition-[grid-template-rows,opacity] duration-250 ease-in-out motion-reduce:transition-none ${isExpanded ? "grid-rows-[1fr] opacity-100" : "grid-rows-[0fr] opacity-0"}`}
      >
        <div className="min-h-0 overflow-hidden">
          {hasUnitChildren
            ? <div role="region" aria-label={`${displayName} 세대 목록`} className="ml-4 max-h-[25vh] overflow-y-auto border-l border-fixops-border pl-2">
                <ul>{node.children.map(child => (
                  <Node key={child.id} node={child} selectedId={selectedId} onSelect={onSelect}
                    expandedBuildingId={expandedBuildingId} onToggleBuilding={onToggleBuilding} collapsedRoots={collapsedRoots} onToggleRoot={onToggleRoot} buildingStatusFilter={buildingStatusFilter} depth={depth + 1} />
                ))}</ul>
              </div>
            : <ul className="ml-4 border-l border-fixops-border pl-2">{children.map(child => (
                <Node key={child.id} node={child} selectedId={selectedId} onSelect={onSelect}
                expandedBuildingId={expandedBuildingId} onToggleBuilding={onToggleBuilding} collapsedRoots={collapsedRoots} onToggleRoot={onToggleRoot} separateUnits={separateUnits} buildingStatusFilter={buildingStatusFilter} depth={depth + 1} />
              ))}</ul>}
        </div>
      </div>
    )}
  </li>;
}
export default function LocationTree({ items, selectedId, onSelect, separateUnits = false, buildingStatusFilter = "ALL" }) {
  const [expandedBuildingId, setExpandedBuildingId] = useState(null);
  const [collapsedRoots, setCollapsedRoots] = useState(new Set());
  const roots = locationForest(items);
  function toggleBuilding(id) {
    setExpandedBuildingId(current => String(current) === String(id) ? null : id);
  }
  function toggleRoot(id) {
    const next = new Set(collapsedRoots);
    const key = String(id);
    if (next.has(key)) next.delete(key); else next.add(key);
    setCollapsedRoots(next);
  }
  return <ul aria-label="위치 계층" className="grid gap-1">{roots.map(node => (
    <Node key={node.id} node={node} selectedId={selectedId} onSelect={onSelect}
      expandedBuildingId={expandedBuildingId} onToggleBuilding={toggleBuilding} collapsedRoots={collapsedRoots} onToggleRoot={toggleRoot} separateUnits={separateUnits} buildingStatusFilter={buildingStatusFilter} />
  ))}</ul>;
}
