import { Alert, Button } from "../../components/ui";
// Only pass read/reload callbacks. Never pass a mutation or submit handler.
export default function ReadRetryNotice({ error, busy, onRetry }) {
  if (!error) return null;
  return <div className="grid gap-2">
    <Alert tone="error">{error}</Alert>
    <div><Button type="button" variant="secondary" disabled={busy} onClick={onRetry}>다시 조회</Button></div>
  </div>;
}
