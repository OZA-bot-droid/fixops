import { useEffect, useRef, useState } from "react";
import { message } from "../utils/errors";

export function useQuery(key, load) {
  const [rev, setRev] = useState(0);

  const [result, setResult] = useState({
    key: null,
    rev: -1,
    data: null,
    error: "",
    loading: true,
  });

  // React 상태 갱신 전 연속 클릭까지 차단
  const reloadLock = useRef(false);

  useEffect(() => {
    const controller = new AbortController();

    reloadLock.current = true;

    setResult({
      key,
      rev,
      data: null,
      error: "",
      loading: true,
    });

    Promise.resolve()
      .then(() => {
        // 취소된 요청 결과 반영 방지
        if (controller.signal.aborted) return;

        return load(controller.signal);
      })
      .then((data) => {
        // 취소된 요청 결과 반영 방지
        if (controller.signal.aborted) return;

        setResult({
          key,
          rev,
          data,
          error: "",
          loading: false,
        });

        reloadLock.current = false;
      })
      .catch((error) => {
        // 취소된 요청 결과 반영 방지
        if (controller.signal.aborted) return;

        setResult({
          key,
          rev,
          data: null,
          error: message(error),
          loading: false,
        });

        reloadLock.current = false;
      });

    return () => {
      controller.abort();
    };
  }, [key, rev]);

  // 이전 요청의 조회 결과 구분
  const current =
    result.key === key && result.rev === rev
      ? result
      : {
          data: null,
          error: "",
          loading: true,
        };

  // 실제 재조회 시작 여부 확인
  function reload() {
    // 조회 중이거나 이미 재조회가 예약되어 있으면 무시
    if (current.loading || reloadLock.current) {
      return false;
    }

    // 상태 갱신 전에 즉시 잠금
    reloadLock.current = true;

    setRev((value) => value + 1);

    return true;
  }

  return {
    ...current,
    reload,
  };
}
