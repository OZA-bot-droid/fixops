import { Link } from "react-router-dom";
import Icon from "./Icon";

export default function AuthBackButton({
  to = "/login",
  children = "로그인으로 돌아가기",
}) {
  return (
    <Link
      to={to}
      className="
        group inline-flex min-h-10 w-fit
        items-center gap-2 rounded-[9px]
        px-3 py-2 text-sm font-medium
        text-fixops-muted!
        transition-colors duration-200
        hover:bg-fixops-background
        hover:text-fixops-primary!
        active:bg-fixops-primary/10
        focus-visible:outline-2
        focus-visible:outline-fixops-primary
        motion-reduce:transition-none
      "
    >
      <span
        className="
        inline-flex transition-transform duration-200
        group-hover:-translate-x-[3px]
        motion-reduce:transition-none
        motion-reduce:group-hover:translate-x-0
      "
      >
        <Icon name="arrow-right" size={18} className="rotate-180" />
      </span>
      {children}
    </Link>
  );
}
