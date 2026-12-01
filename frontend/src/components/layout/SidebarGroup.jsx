import Icon from "../ui/Icon";
import { useId } from "react";
import SidebarLink, { SidebarIcon, sidebarStateClass } from "./SidebarLink";

export default function SidebarGroup({
  title,
  icon,
  items,
  expanded,
  active,
  onToggle,
  onNavigate,
}) {
  const panelId = useId();
  if (!items.length) return null;
  if (items.length === 1) {
    const item = items[0];
    return (
      <SidebarLink
        to={item.url}
        icon={item.icon}
        end={item.url === "/member"}
        onClick={onNavigate}
      >
        {item.name}
      </SidebarLink>
    );
  }
  return (
    <section className="grid" aria-label={title}>
      <button
        type="button"
        aria-expanded={expanded}
        aria-controls={panelId}
        onClick={onToggle}
        data-active={active && !expanded}
        className={`group flex min-h-[46px] w-full items-center gap-3 rounded-[9px] px-4 text-left text-[15px] transition-colors motion-reduce:transition-none ${sidebarStateClass(active && !expanded)}`}
      >
        <SidebarIcon>{icon}</SidebarIcon>
        <span className="min-w-0 flex-1 font-semibold">{title}</span>
        <Icon
          name="chevron-right"
          size={16}
          className={`transition-transform duration-250 ease-in-out motion-reduce:transition-none ${expanded ? "rotate-90" : ""}`}
        />
      </button>
      <div
        id={panelId}
        inert={!expanded}
        aria-hidden={!expanded}
        className={`grid transition-[grid-template-rows,opacity] duration-250 ease-in-out motion-reduce:transition-none ${expanded ? "grid-rows-[1fr] opacity-100" : "grid-rows-[0fr] opacity-0"}`}
      >
        <div className="min-h-0 overflow-hidden">
          <div className="grid gap-1 pt-1">
            {items.map((item) => (
              <SidebarLink
                key={item.url}
                to={item.url}
                icon={item.icon}
                nested
                end={item.url === "/member"}
                onClick={onNavigate}
              >
                {item.name}
              </SidebarLink>
            ))}
          </div>
        </div>
      </div>
    </section>
  );
}
