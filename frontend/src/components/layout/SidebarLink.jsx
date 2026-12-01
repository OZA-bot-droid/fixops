import Icon from "../ui/Icon";
import { NavLink } from "react-router-dom";

export const sidebarStateClass = (active) =>
  active
    ? "bg-fixops-sidebar-active font-semibold text-white"
    : "text-[#b2bed1] hover:bg-fixops-sidebar-active/60";

export function SidebarIcon({ children, nested = false }) {
  return (
    <span
      aria-hidden="true"
      className="flex w-6 shrink-0 items-center justify-center text-[#a3b0c7] transition-colors duration-150 group-hover:text-white group-aria-[current=page]:text-white group-data-[active=true]:text-white motion-reduce:transition-none"
    >
      <Icon name={children} size={nested ? 16 : 20} />
    </span>
  );
}

export default function SidebarLink({
  to,
  icon,
  children,
  onClick,
  end = false,
  nested = false,
}) {
  return (
    <NavLink
      to={to}
      end={end}
      onClick={onClick}
      className={({ isActive }) =>
        `group flex w-full min-w-0 items-center gap-3 rounded-[9px] pr-4 transition-colors motion-reduce:transition-none ${nested ? "min-h-10 pl-8 text-[13px]" : "min-h-[46px] px-4 text-[15px]"} ${sidebarStateClass(isActive)}`
      }
    >
      <SidebarIcon nested={nested}>{icon}</SidebarIcon>
      <span className="min-w-0 break-words py-2">{children}</span>
    </NavLink>
  );
}
