export const TOAST_LIMIT = 3;
export const TOAST_DURATION = { success: 4500, info: 4500, warning: null, error: null };
export function addToast(items, candidate) {
  if (!candidate || typeof candidate.message !== 'string' || !candidate.message.trim()) return items;
  const message = candidate.message.trim();
  const tone = Object.hasOwn(TOAST_DURATION, candidate.tone) ? candidate.tone : 'info';
  if (items.some(x => x.tone === tone && x.message === message)) return items;
  return [...items, { id: candidate.id, tone, message, announce: candidate.announce !== false }].slice(-TOAST_LIMIT);
}
export function removeToast(items, id) { return items.filter(x => x.id !== id); }
