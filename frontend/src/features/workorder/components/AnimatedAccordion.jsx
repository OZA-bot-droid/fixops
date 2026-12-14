import { useId } from "react";
import Icon from "../../../components/ui/Icon";

// SidebarGroup과 동일한 전환 효과를 작업관리 카드에 적용한다.
export function AnimatedAccordion({ expanded, onToggle, summary, children }) {
  const panelId = useId();

  return (
    <div className="min-w-0 rounded-xl border border-fixops-border bg-white">
      <button
        type="button"
        aria-expanded={expanded}
        aria-controls={panelId}
        onClick={onToggle}
        className="flex w-full min-w-0 cursor-pointer items-center justify-between gap-3 rounded-xl p-3 text-left focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-fixops-primary"
      >
        {summary}
        <Icon
          name="chevron-right"
          size={16}
          className={`shrink-0 text-fixops-muted transition-transform duration-250 ease-in-out motion-reduce:transition-none ${expanded ? "rotate-90" : ""}`}
        />
      </button>
      <div
        id={panelId}
        inert={!expanded}
        aria-hidden={!expanded}
        className={`grid min-w-0 transition-[grid-template-rows,opacity] duration-250 ease-in-out motion-reduce:transition-none ${expanded ? "grid-rows-[1fr] opacity-100" : "grid-rows-[0fr] opacity-0"}`}
      >
        <div className="min-h-0 min-w-0 overflow-hidden">{children}</div>
      </div>
    </div>
  );
}
