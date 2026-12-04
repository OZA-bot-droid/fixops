export const buttonBase =
  "inline-flex items-center justify-center gap-2 rounded-[9px] font-semibold transition-colors duration-150 disabled:cursor-not-allowed disabled:opacity-50 motion-reduce:transition-none";
export const buttonVariants = {
  primary: "bg-fixops-primary text-white hover:bg-fixops-primary-hover",
  secondary:
    "border border-fixops-border bg-white text-fixops-text hover:bg-fixops-background",
  danger: "bg-fixops-danger text-white hover:brightness-95",
  ghost: "text-fixops-primary hover:bg-blue-50",
  soft: "bg-fixops-primary/10 text-fixops-primary hover:bg-fixops-primary/15 active:bg-fixops-primary/20",
  icon: "text-fixops-muted hover:bg-fixops-background hover:text-fixops-primary",
  plain: "bg-transparent text-inherit",
};
export const buttonSizes = {
  sm: "min-h-9 px-3 text-xs",
  md: "min-h-11 px-5 text-[13px]",
  lg: "min-h-12 px-6 text-sm",
  icon: "size-9 shrink-0 p-0",
  none: "",
};
