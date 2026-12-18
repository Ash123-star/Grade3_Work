import { requestKey } from './requestKey';

export interface Identity {
  id: string;
  name: string;
  role: string;
  status: string;
  must_change_password: boolean;
}

export type Row = Record<string, any>;

export class RequestError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly details: Row = {},
  ) {
    super(message);
  }
}

export async function request<T = Row>(
  path: string,
  token: string | null,
  signal: AbortSignal,
  body?: unknown,
  method = body === undefined ? 'GET' : 'POST',
  key?: string,
  file = false,
): Promise<T> {
  const form = body instanceof FormData;
  const res = await fetch('/api' + path, {
    signal,
    method,
    cache: 'no-store',
    headers: {
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(key ? { 'Idempotency-Key': key } : {}),
      ...(!form && body !== undefined ? { 'Content-Type': 'application/json' } : {}),
    },
    body: form ? body : JSON.stringify(body),
  });
  if (!res.ok) {
    const e = await res.json().catch(() => ({}));
    throw new RequestError(res.status, e.code, e.message ?? `请求失败（${res.status}）`, e);
  }
  if (file) return (await res.blob()) as T;
  const text = await res.text();
  return text ? JSON.parse(text) : (null as T);
}

export function commandKey() {
  let hash = '',
    key = '';
  return (body: unknown) => {
    const h = JSON.stringify(body);
    if (h !== hash) {
      hash = h;
      key = requestKey();
    }
    return key;
  };
}
