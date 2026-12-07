import { Link } from "react-router-dom";
import Icon from "./Icon";
import { buttonBase, buttonVariants, buttonSizes } from "./buttonStyles";

// index.css contains an unlayered a{color:inherit}; use Tailwind 4's
// important modifier only on link foreground colors to preserve the palette.
const linkColors = {
  primary: "text-white!",
  secondary: "text-fixops-text!",
  danger: "text-white!",
  soft: "text-fixops-primary!",
  ghost: "text-fixops-primary!",
  icon: "text-fixops-muted! hover:text-fixops-primary!",
  plain: "text-inherit!",
};

export default function LinkButton({
  to,
  children,
  variant = "soft",
  size = "md",
  arrow = true,
  fullWidth = false,
  className = "",
  ...props
}) {
  return (
    <Link
      {...props}
      to={to}
      className={`${buttonBase} ${buttonVariants[variant] ?? buttonVariants.soft} ${linkColors[variant] ?? linkColors.soft} ${buttonSizes[size] ?? buttonSizes.md} ${fullWidth ? "w-full" : ""} ${className}`}
    >
      {children}
      {arrow && <Icon name="arrow-right" size={16} />}
    </Link>
  );
}
