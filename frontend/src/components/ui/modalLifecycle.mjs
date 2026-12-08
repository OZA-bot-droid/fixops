// Shared dialog lifecycle; no mutation/API logic.
const stack = [];
let previousOverflow;
const selector = 'a[href], button, input, select, textarea, [tabindex], [contenteditable="true"]';
export function focusable(dialog) {
  return Array.from(dialog.querySelectorAll(selector)).filter(node =>
    node.tabIndex >= 0 && !node.matches(':disabled, input[type="hidden"]') &&
    !node.closest('[inert], [aria-hidden="true"]') &&
    node.getClientRects().length > 0 && getComputedStyle(node).visibility === 'visible'
  );
}
function focus(node) { node?.focus({preventScroll:true}); }
function initial(dialog) {
  if (dialog.contains(document.activeElement)) return;
  focus(focusable(dialog)[0] || dialog);
}
export function activateDialog(dialog, close, opener = document.activeElement) {
  const entry = {dialog, opener};
  if (!stack.length) {
    previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
  }
  stack.push(entry);
  const top = () => stack.at(-1) === entry;
  const keydown = event => {
    if (!top() || event.defaultPrevented || event.isComposing || event.keyCode === 229) return;
    // CustomSelect uses React key handlers; window bubble runs after those handlers.
    if (event.key === 'Escape') { event.preventDefault(); close(); return; }
    if (event.key !== 'Tab') return;
    const nodes = focusable(dialog);
    const active = document.activeElement;
    const index = nodes.indexOf(active);
    if (!nodes.length) { event.preventDefault(); focus(dialog); }
    else if (index < 0 || (event.shiftKey ? index === 0 : index === nodes.length - 1)) {
      event.preventDefault(); focus(event.shiftKey ? nodes.at(-1) : nodes[0]);
    }
  };
  const focusin = event => {
    if (top() && !dialog.contains(event.target)) focus(focusable(dialog)[0] || dialog);
  };
  window.addEventListener('keydown', keydown);
  document.addEventListener('focusin', focusin);
  initial(dialog);
  let cleaned = false;
  return () => {
    if (cleaned) return;
    cleaned = true;
    const wasTop = top();
    window.removeEventListener('keydown', keydown);
    document.removeEventListener('focusin', focusin);
    stack.splice(stack.indexOf(entry), 1);
    if (!stack.length) document.body.style.overflow = previousOverflow;
    if (wasTop) {
      const parent = stack.at(-1)?.dialog;
      if (opener?.isConnected && !opener.matches?.(':disabled') && (!parent || parent.contains(opener))) focus(opener);
      if (parent && !parent.contains(document.activeElement)) initial(parent);
    }
  };
}
