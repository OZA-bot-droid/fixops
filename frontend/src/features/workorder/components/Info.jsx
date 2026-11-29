export function Info({ items }) { return <dl className="grid gap-4 sm:grid-cols-2">
        {items.map(([label, value]) => <div key={label} className="border-b border-fixops-border pb-3">
            <dt className="mb-1 text-xs text-fixops-muted">
                {label}
            </dt>
            <dd className="break-words text-sm font-medium">
                {value ?? '—'}
            </dd>
        </div>)}
    </dl>; }
