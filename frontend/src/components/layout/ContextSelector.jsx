import Icon from "../ui/Icon";
import CustomSelect from "../ui/CustomSelect";

// Keep the v3.3/v3.4 export used by AppLayout's role badge.
export function ContextIcon({ name, className = "h-[18px] w-[18px]" }) {
  return <Icon name={name} size={18} className={className} />;
}

export default function ContextSelector({
  onChange,
  options = [],
  onRefresh,
  loading = false,
  error = "",
  searchable = true,
  ...props
}) {
  return (
    <div className="fixops-context-selector min-w-0 w-full sm:w-[220px] xl:w-[240px]">
      <CustomSelect
        {...props}
        options={options}
        onValueChange={onChange}
        onRefresh={onRefresh}
        loading={loading}
        error={error}
        searchable={searchable}
        variant="context"
        disabled={!onRefresh && !options.length}
      />
    </div>
  );
}
