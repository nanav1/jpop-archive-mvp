import { useEffect, useState } from "react";

const API = (import.meta.env.VITE_API_URL || "http://localhost:8085").replace(/\/$/, "");
export async function getJson(path, signal) {
  const url = API + path;
  console.info("[MVP API 요청]", { method: "GET", url, params: Object.fromEntries(new URL(url).searchParams) });
  const timeout = AbortSignal.timeout(30000);
  let response;
  try {
    response = await fetch(url, { signal: signal ? AbortSignal.any([signal, timeout]) : timeout });
  } catch (error) {
    if (!signal?.aborted) console.warn("[MVP API 요청 실패]", { url, error: error.message });
    throw new Error(timeout.aborted ? "API 응답 시간이 초과되었습니다." : "API에 연결하지 못했습니다.");
  }
  // 원문을 먼저 기록해도 같은 응답을 화면용 JSON으로 파싱할 수 있다.
  const raw = await response.text();
  console.info("[MVP API 응답 원문]", { url, status: response.status, body: raw });
  const body = raw && response.headers.get("content-type")?.includes("json")
    ? JSON.parse(raw)
    : null;
  if (!response.ok) throw new Error(body?.error || `요청에 실패했습니다 (HTTP ${response.status}).`);
  if (body === null) throw new Error("서버가 JSON 응답을 반환하지 않았습니다.");
  if (path.startsWith("/api/search?")) {
    console.info("[MVP MusicBrainz 검색 조건]", Object.fromEntries(
      Object.entries(body).map(([type, { endpoint, query, upstreamStatus }]) => [type, { endpoint, query, upstreamStatus }]),
    ));
  }
  return body;
}

export function useApi(path) {
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState(null);

  useEffect(() => {
    if (!path) return;
    const request = new AbortController();
    getJson(path, request.signal).then(
      (data) => {
        if (!request.signal.aborted) setResult({ path, attempt, data });
      },
      (error) => {
        if (!request.signal.aborted) setResult({ path, attempt, error: error.message });
      },
    );
    // 화면을 이동하면 이전 요청의 결과가 새 화면에 반영되지 않게 한다.
    return () => request.abort();
  }, [path, attempt]);

  const current = result?.path === path && result.attempt === attempt ? result : null;
  return {
    data: current?.data,
    error: current?.error,
    loading: Boolean(path && !current),
    retry: () => setAttempt((value) => value + 1),
  };
}
