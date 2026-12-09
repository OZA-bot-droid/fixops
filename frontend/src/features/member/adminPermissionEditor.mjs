export function togglePermissionBundle(current, codes) {
  const selected = new Set(current);
  const bundle = [...new Set(codes)];
  if (!bundle.length) return [...selected];
  const allEnabled = bundle.every(code => selected.has(code));
  for (const code of bundle) {
    if (allEnabled) selected.delete(code);
    else selected.add(code);
  }
  return [...selected];
}
