export function Tabs({ items, value, onChange }) {
  return (
    <div className="mb-5 flex flex-wrap gap-1 border-b border-fixops-border">
      {items.map(([id, label]) => (
        <button
          key={id}
          type="button"
          aria-pressed={value === id}
          onClick={() => onChange(id)}
          className={`border-b-2 px-5 py-3 text-sm font-semibold transition-colors duration-200 ease-out motion-reduce:transition-none ${value === id ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted hover:text-fixops-text"}`}
        >
          {label}
        </button>
      ))}
    </div>
  );
}
