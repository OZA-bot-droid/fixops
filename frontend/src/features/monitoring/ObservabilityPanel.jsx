import { useEffect, useState } from "react";
import api, { unwrap } from "../../api/client";
import { Field, Button } from "../../components/ui";
const card = "rounded-xl border border-fixops-border bg-white p-5";
const date = (v) => new Date(v * 1000).toLocaleString("ko-KR");
const fmt = (v) => (v == null ? "—" : Number(v).toLocaleString("ko-KR"));
export default function ObservabilityPanel({ tab }) {
  const [minutes, setMinutes] = useState(60),
    [revision, setRevision] = useState(0),
    [state, setState] = useState({}),
    [selected, setSelected] = useState(null);
  useEffect(() => {
    const c = new AbortController();
    let timer;
    setState({});
    setSelected(null);
    async function load() {
      try {
        const d = unwrap(
          await api.get("/platform/monitoring/observability", {
            params: { minutes },
            signal: c.signal,
            timeout: 20000,
          }),
        );
        if (!d?.state) throw Error("invalid");
        if (!c.signal.aborted) setState({ data: d });
      } catch (e) {
        if (!c.signal.aborted)
          setState({ error: e.response?.status || "연결 실패" });
      } finally {
        if (!c.signal.aborted) timer = setTimeout(load, 30000);
      }
    }
    load();
    return () => {
      c.abort();
      clearTimeout(timer);
    };
  }, [minutes, revision]);
  const d = state.data,
    t = d?.traces?.find((x) => x.id === selected) || d?.traces?.[0];
  return (
    <section className="grid gap-4">
      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-44">
          <Field
            as="select"
            label="조회 기간"
            value={minutes}
            searchable={false}
            onChange={(e) => setMinutes(Number(e.target.value))}
          >
            <option value={15}>15분</option>
            <option value={60}>1시간</option>
            <option value={360}>6시간</option>
          </Field>
        </div>

        <Button
          type="button"
          variant="secondary"
          onClick={() => setRevision((v) => v + 1)}
        >
          새로고침
        </Button>
      </div>
      {state.error ? (
        <div role="alert" className={card}>
          관측성 API 조회 실패 ({state.error})
        </div>
      ) : !d ? (
        <div role="status" className={card}>
          Trace 조회 중…
        </div>
      ) : d.state === "unavailable" ? (
        <div className={card}>
          Jaeger 연결 실패 또는 Query API 미지원. 실행 상태와 JAEGER_QUERY_URL을
          확인하세요.
        </div>
      ) : (
        <>
          <div className={card}>
            <p className="text-sm text-fixops-muted">
              Jaeger 수집 표본 기준 · 서비스별 최대 100 Trace · 전체 API 통계가
              아닙니다. {d.capped ? "조회 상한 도달 · " : ""}
              {d.failed ? `일부 서비스 조회 실패 ${d.failed}건 · ` : ""}
              {date(d.generatedAt)}
            </p>
            <p className="mt-2 text-sm">
              계측 서비스: {d.services.join(", ") || "미수집"}
            </p>
          </div>
          {!d.count ? (
            <div className={card}>
              조회 기간에 수집된 Trace가 없습니다. OTel 활성화 및 실제 API
              호출을 확인하세요.
            </div>
          ) : (
            <>
              <div className="grid gap-3 sm:grid-cols-3">
                {[
                  ["수집 Trace", d.count],
                  ["오류 Trace", d.errors],
                  ["1초 이상 Trace", d.slow],
                ].map(([k, v]) => (
                  <div key={k} className={card}>
                    <p className="text-sm text-fixops-muted">{k}</p>
                    <p className="mt-2 text-3xl font-bold">{fmt(v)}</p>
                  </div>
                ))}
              </div>
              {tab === "performance" && (
                <div className={card}>
                  <h3 className="mb-3 font-bold">
                    서비스별 Span 통계 (SERVER / MCP CLIENT·INTERNAL)
                  </h3>
                  <Stats rows={d.performance} dependency={false} />
                </div>
              )}
              {tab === "dependency" && (
                <div className={card}>
                  <h3 className="mb-3 font-bold">관측된 서비스 간 호출 관계</h3>
                  <Stats rows={d.edges} dependency />
                </div>
              )}
              {tab === "trace" && (
                <>
                  <div className={card}>
                    <h3 className="mb-3 font-bold">최근 Trace (최대 50건)</h3>
                    <div className="max-h-80 overflow-auto">
                      <table className="w-full text-left text-sm">
                        <thead>
                          <tr>
                            {["Trace ID", "발생 시각", "소요시간", "상태"].map(
                              (k) => (
                                <th key={k} className="p-2">
                                  {k}
                                </th>
                              ),
                            )}
                          </tr>
                        </thead>
                        <tbody>
                          {d.traces.map((x) => (
                            <tr
                              key={x.id}
                              className="border-t border-fixops-border"
                            >
                              <td className="p-2">
                                <button
                                  type="button"
                                  onClick={() => setSelected(x.id)}
                                  className="font-mono text-fixops-primary underline"
                                  aria-pressed={t?.id === x.id}
                                >
                                  {x.id.slice(0, 12)}…
                                </button>
                              </td>
                              <td className="p-2">{date(x.start)}</td>
                              <td className="p-2">{fmt(x.ms)} ms</td>
                              <td className="p-2">
                                {x.error ? "오류" : "오류 미검출"}
                              </td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  </div>
                  {t && (
                    <div className={card}>
                      <h3 className="font-bold">Span 타임라인</h3>
                      <p className="my-2 break-all font-mono text-xs">{t.id}</p>
                      <div className="grid gap-2">
                        {t.spans.map((s) => (
                          <div
                            key={s.id}
                            className="grid items-center gap-2 sm:grid-cols-[160px_1fr_90px]"
                          >
                            <span className="text-xs">
                              {s.service} · {s.kind}
                            </span>
                            <div className="relative h-5 rounded bg-slate-100">
                              <div
                                className={`absolute h-full rounded ${s.error ? "bg-red-500" : "bg-blue-500"}`}
                                style={{
                                  left: `${(100 * s.offsetMs) / Math.max(1, t.ms)}%`,
                                  width: `${Math.min(100 - (100 * s.offsetMs) / Math.max(1, t.ms), Math.max(0.5, (100 * s.ms) / Math.max(1, t.ms)))}%`,
                                }}
                              />
                            </div>
                            <span className="text-right text-xs">
                              {fmt(s.ms)} ms
                            </span>
                          </div>
                        ))}
                      </div>
                      <p className="mt-3 text-xs text-fixops-muted">
                        중첩 Span의 시간을 합산하지 않습니다. 원본 속성 및 요청
                        내용은 표시하지 않습니다.
                      </p>
                    </div>
                  )}
                </>
              )}
            </>
          )}
        </>
      )}
    </section>
  );
}
function Stats({ rows, dependency }) {
  return rows?.length ? (
    <div className="overflow-x-auto">
      <table className="w-full text-left text-sm">
        <thead>
          <tr>
            {[
              dependency ? "호출 관계" : "서비스",
              "표본 수",
              "평균 ms",
              "P95 ms",
              "오류 표본",
            ].map((k) => (
              <th className="p-2" key={k}>
                {k}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr
              className="border-t border-fixops-border"
              key={
                r.service
                  ? `${r.service}:${r.kind || "server"}`
                  : `${r.source}:${r.target}`
              }
            >
              <td className="p-2">
                {r.service
                  ? `${r.service} · ${r.kind || "server"}`
                  : `${r.source} → ${r.target}`}
              </td>
              {[r.count, r.avg, r.p95, r.errors].map((v, i) => (
                <td className="p-2 tabular-nums" key={i}>
                  {fmt(v)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  ) : (
    <p className="text-sm text-fixops-muted">
      해당 Span이 수집되지 않았습니다.
    </p>
  );
}
