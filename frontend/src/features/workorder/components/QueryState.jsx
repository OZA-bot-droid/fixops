import { Alert, Button, Card } from "../../../components/ui";

export function QueryState({ query, children }) {
  if (query.loading)
    return (
      <Card className="p-8 text-sm text-fixops-muted" role="status">
        조회 중…
      </Card>
    );
  if (query.error)
    return (
      <Card className="grid gap-3 p-5">
        <Alert tone="error">{query.error}</Alert>
        <Button variant="secondary" onClick={query.reload}>
          다시 조회
        </Button>
      </Card>
    );
  return children(query.data);
}
