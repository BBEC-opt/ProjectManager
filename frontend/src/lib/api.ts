export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    message: string,
    public fieldErrors: Record<string, string> = {},
    public requestId = "",
  ) {
    super(message);
  }
}
let csrf: { token: string; headerName: string } | null = null;
export async function api<T>(
  path: string,
  method = "GET",
  body?: unknown,
  signal?: AbortSignal,
  key?: string,
): Promise<T> {
  const headers: Record<string, string> = {};
  if (method !== "GET") {
    if (!csrf) {
      const response = await fetch("/api/v1/auth/csrf", {
        cache: "no-store",
        credentials: "same-origin",
        signal,
      });
      if (!response.ok) throw new Error("无法建立安全会话，请重试");
      csrf = await response.json();
    }
    headers[csrf!.headerName] = csrf!.token;
    headers["Content-Type"] = "application/json";
    headers["Idempotency-Key"] = key ?? crypto.randomUUID();
  }
  const response = await fetch(`/api/v1${path}`, {
    method,
    headers,
    credentials: "same-origin",
    cache: "no-store",
    body: body === undefined ? undefined : JSON.stringify(body),
    signal,
  });
  const result = await response.json().catch(() => ({}));
  if (path.startsWith("/auth/") || result.code === "CSRF_INVALID") csrf = null;
  if (!response.ok)
    throw new ApiError(
      response.status,
      result.code ?? "REQUEST_FAILED",
      result.message ?? "请求失败，请稍后重试",
      result.fieldErrors,
      result.requestId,
    );
  return result as T;
}
export async function all<T>(path: string, signal?: AbortSignal): Promise<T[]> {
  const items: T[] = [];
  let cursor: string | null = null;
  do {
    const result: { items: T[]; nextCursor: string | null } = await api(
      `${path}${path.includes("?") ? "&" : "?"}limit=100${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ""}`,
      "GET",
      undefined,
      signal,
    );
    items.push(...result.items);
    cursor = result.nextCursor;
  } while (cursor);
  return items;
}
