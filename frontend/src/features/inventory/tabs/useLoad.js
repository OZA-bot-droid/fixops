import { useCallback, useEffect, useState } from "react";
import { inventoryErrorMessage } from "../inventoryApi";

/** 목록 불러오기 공통: loading / error / data / reload. deps 가 바뀌면 다시 부른다 */
export default function useLoad(loader, deps) {
  const [state, setState] = useState({ loading: true, error: "", data: null });
  const [revision, setRevision] = useState(0);
  const reload = useCallback(() => setRevision((v) => v + 1), []);
  useEffect(() => {
    const controller = new AbortController();
    setState((s) => ({ ...s, loading: true, error: "" }));
    loader(controller.signal)
      .then((data) => !controller.signal.aborted && setState({ loading: false, error: "", data }))
      .catch((e) => !controller.signal.aborted && setState({ loading: false, error: inventoryErrorMessage(e), data: null }));
    return () => controller.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, revision]);
  return { ...state, reload };
}

/**
 * 쪽 번호 상태 (0부터).
 *   resetKey 가 바뀌면 (검색어·필터 변경) 1쪽으로 돌아간다.
 *   승인·반려 등으로 지금 쪽의 마지막 항목이 사라져 빈 쪽이 되면 앞 쪽으로 간다 (fixEmpty 를 결과마다 부른다).
 *   size: 한 쪽 크기 (기본 PAGE_SIZE 20). 화면마다 다르면 넘긴다 (예: 기술자 내 요청 내역 7, 2026-12-07)
 */
export function usePage(resetKey, size = PAGE_SIZE) {
  const [state, setState] = useState({ page: 0, key: resetKey });
  const page = state.key === resetKey ? state.page : 0;
  const setPage = useCallback((p) => setState({ page: p, key: resetKey }), [resetKey]);
  useEffect(() => { if (state.key !== resetKey) setState({ page: 0, key: resetKey }); }, [resetKey, state.key]);
  const fixEmpty = useCallback((data) => {
    if (page > 0 && data && data.items.length === 0 && data.total > 0) setPage(Math.max(0, Math.ceil(data.total / size) - 1));
  }, [page, setPage, size]);
  return [page, setPage, fixEmpty];
}

/** 이력·요청 목록의 한 쪽 크기 */
export const PAGE_SIZE = 10;
