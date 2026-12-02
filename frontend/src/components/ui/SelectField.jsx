import {
  Children,
  Fragment,
  isValidElement,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
} from "react";
import CustomSelect from "./CustomSelect";

function flatten(children) {
  return Children.toArray(children).flatMap((child) =>
    isValidElement(child) && child.type === Fragment
      ? flatten(child.props.children)
      : [child],
  );
}
function optionText(children) {
  const parts = Children.toArray(children);
  return parts.every((x) => typeof x === "string" || typeof x === "number")
    ? parts.join("").replace(/\s+/g, " ").trim()
    : null;
}
export function normalizeOptions(children, options) {
  if (options != null) {
    const rows = options.map((o) => ({
      ...o,
      value: String(o.value),
      label: String(o.label),
    }));
    return new Set(rows.map((o) => o.value)).size === rows.length ? rows : null;
  }
  const nodes = flatten(children).filter(
    (child) => typeof child !== "string" || child.trim() !== "",
  );
  if (
    nodes.some(
      (n) =>
        !isValidElement(n) ||
        n.type !== "option" ||
        optionText(n.props.children) === null,
    )
  )
    return null;
  const rows = nodes.map((n) => ({
    value: String(n.props.value ?? optionText(n.props.children)),
    label: String(n.props.label ?? optionText(n.props.children)),
    disabled: !!n.props.disabled,
  }));
  return new Set(rows.map((o) => o.value)).size === rows.length ? rows : null;
}

// Preserve actual select semantics and actual React ChangeEvent, not a synthetic object.
export default function SelectField({
  children,
  options,
  label,
  id,
  className = "",
  nativeClassName = "",
  variant = "default",
  searchable,
  placeholder,
  native = false,
  invalid = false,
  describedBy,
  "aria-describedby": ignoredDescription,
  "aria-invalid": ignoredInvalid,
  ...props
}) {
  const normalized = normalizeOptions(children, options);
  const roleLabels = {
    ADMIN: "조직 관리자",
    TECHNICIAN: "현장 기술자",
    USER: "일반 사용자",
    PLATFORM_ADMIN: "플랫폼 관리자",
  };
  const rows =
    normalized?.map((o) => ({
      ...o,
      label:
        Object.hasOwn(roleLabels, o.label) && o.value === o.label
          ? roleLabels[o.label]
          : o.label,
    })) ?? null;
  const nodes =
    options != null
      ? options.map((o, i) => (
          <option key={i} value={String(o.value)} disabled={o.disabled}>
            {o.label}
          </option>
        ))
      : children;
  // Deliberate fallback: features outside the tested single-select contract remain native.
  const special =
    props.multiple ||
    Number(props.size) > 1 ||
    rows == null ||
    props.ref ||
    props.onFocus ||
    props.onBlur ||
    props.onKeyDown ||
    props.onInput ||
    props.onClick;
  if (native || special)
    return (
      <select
        id={id}
        aria-describedby={describedBy}
        aria-invalid={invalid || undefined}
        className={nativeClassName}
        {...props}
      >
        {nodes}
      </select>
    );
  return (
    <SingleSelect
      {...props}
      id={id}
      label={label}
      rows={rows}
      nodes={nodes}
      className={className}
      variant={variant}
      searchable={searchable}
      placeholder={placeholder}
      invalid={invalid}
      describedBy={describedBy}
    />
  );
}

function SingleSelect({
  id,
  label,
  rows,
  nodes,
  className,
  variant,
  searchable,
  placeholder,
  invalid,
  describedBy,
  value,
  defaultValue,
  onChange,
  onInvalid,
  disabled,
  required,
  name,
  form,
  "aria-label": ariaLabel,
  "aria-labelledby": labelledBy,
  ...props
}) {
  const select = useRef(null),
    trigger = useRef(null),
    frame = useRef(0);
  const controlled = value !== undefined && value !== null;
  const [current, setCurrent] = useState(
    String(value ?? defaultValue ?? rows.find((o) => !o.disabled)?.value ?? ""),
  );
  const [validation, setValidation] = useState("");
  const errorId = `${id}-native-error`;
  function sync() {
    if (select.current) {
      setCurrent(select.current.value);
      if (select.current.validity.valid) setValidation("");
    }
  }
  useLayoutEffect(() => {
    sync();
  });
  useEffect(() => {
    const node = select.current,
      owner = node?.form;
    const reset = () => {
      cancelAnimationFrame(frame.current);
      frame.current = requestAnimationFrame(() => {
        if (controlled && select.current) select.current.value = String(value);
        setValidation("");
        sync();
      });
    };
    owner?.addEventListener("reset", reset);
    return () => {
      owner?.removeEventListener("reset", reset);
      cancelAnimationFrame(frame.current);
    };
  }, [form, controlled, value]);
  function choose(next) {
    const node = select.current;
    if (
      !node ||
      node.disabled ||
      !rows.some((o) => o.value === next && !o.disabled)
    )
      return false;
    if (node.value !== next) {
      node.value = next;
      node.dispatchEvent(new Event("change", { bubbles: true }));
      cancelAnimationFrame(frame.current);
      frame.current = requestAnimationFrame(sync);
    }
    return true;
  }
  return (
    <div className="relative min-w-0">
      <select
        {...props}
        ref={select}
        id={`${id}-native`}
        name={name}
        form={form}
        disabled={disabled}
        required={required}
        {...(controlled ? { value } : { defaultValue })}
        tabIndex={-1}
        aria-hidden="true"
        className="sr-only pointer-events-none"
        onFocus={() => trigger.current?.focus()}
        onChange={(e) => {
          setCurrent(e.target.value);
          if (e.target.validity.valid) setValidation("");
          onChange?.(e);
        }}
        onInvalid={(e) => {
          onInvalid?.(e);
          if (e.defaultPrevented) return;
          e.preventDefault();
          setValidation(e.target.validationMessage || "항목을 선택해 주세요.");
          const first = e.target.form?.querySelector(
            "input:invalid, select:invalid, textarea:invalid",
          );
          if (!first || first === e.target) trigger.current?.focus();
        }}
      >
        {nodes}
      </select>
      <CustomSelect
        id={id}
        label={label}
        options={rows}
        value={current}
        onValueChange={choose}
        triggerRef={trigger}
        disabled={disabled}
        required={required}
        invalid={invalid || !!validation}
        describedBy={
          [describedBy, validation && errorId].filter(Boolean).join(" ") ||
          undefined
        }
        variant={variant}
        searchable={searchable ?? rows.length >= 12}
        placeholder={placeholder}
        className={className}
        aria-label={ariaLabel}
        aria-labelledby={labelledBy}
      />
      {validation && (
        <p
          id={errorId}
          role="alert"
          className="mt-2 text-xs text-fixops-danger"
        >
          {validation}
        </p>
      )}
    </div>
  );
}
