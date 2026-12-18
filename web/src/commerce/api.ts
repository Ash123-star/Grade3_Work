export function money(value: string | number) {
  const [integer, fraction = ''] = String(value).split('.');
  return '¥' + integer.replace(/\B(?=(\d{3})+(?!\d))/g, ',') + '.' + fraction.padEnd(2, '0');
}

export class CommerceError extends Error {
  constructor(
    public status: number,
    public data: { message?: string; traceId?: string; section?: string; row?: number; field?: string },
  ) {
    super(data.message || '请求失败，请稍后重试');
  }
}

export function commerceErrorMessage(error: unknown): string {
  if (!(error instanceof CommerceError)) return error instanceof Error ? error.message : '请求失败';
  const { section, row, field, traceId } = error.data;
  const fields: Record<string, string> = {
    amount: '金额',
    externalOrderId: '订单编号',
    externalMemberId: '会员编号',
    currency: '币种',
    orderedAt: '下单时间',
    sourceUpdatedAt: '源更新时间',
    status: '状态',
  };
  const location = [
    section === 'orders' ? '订单列表' : section === 'members' ? '会员列表' : '',
    row ? `第 ${row} 条` : '',
    field ? fields[field] ?? field : '',
  ]
    .filter(Boolean)
    .join(' · ');
  return `${location ? location + '：' : ''}${error.message}${traceId ? `（追踪号：${traceId}）` : ''}`;
}

export async function downloadCommerce(
  path: string,
  filename: string,
  query: Record<string, string>,
  signal: AbortSignal,
) {
  const url = new URL(`/api/commerce${path}`, window.location.origin);
  for (const [field, value] of Object.entries(query)) if (value) url.searchParams.set(field, value);
  const response = await fetch(url, {
    cache: 'no-store',
    headers: { Authorization: `Bearer ${sessionStorage.getItem('workpanel-token') ?? ''}` },
    signal,
  });
  if (!response.ok)
    throw new CommerceError(response.status, await response.json().catch(() => ({ message: '导出失败，请重试' })));
  const blob = await response.blob();
  if (signal.aborted) return;
  const link = document.createElement('a'),
    objectUrl = URL.createObjectURL(blob);
  link.href = objectUrl;
  link.download = filename;
  document.body.append(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
}

export async function commerceApi<T>(
  path: string,
  signal: AbortSignal,
  query: Record<string, string> = {},
  body?: FormData | Record<string, unknown>,
  key?: string,
): Promise<T> {
  const url = new URL('/api/commerce' + path, window.location.origin);
  for (const [field, value] of Object.entries(query)) {
    if (value) url.searchParams.set(field, value);
  }
  const response = await fetch(url, {
    method: body ? 'POST' : 'GET',
    cache: 'no-store',
    headers: {
      Authorization: `Bearer ${sessionStorage.getItem('workpanel-token') ?? ''}`,
      ...(key ? { 'Idempotency-Key': key } : {}),
      ...(body && !(body instanceof FormData) ? { 'Content-Type': 'application/json' } : {}),
    },
    signal,
    body: body instanceof FormData ? body : JSON.stringify(body),
  });
  const data = await response.json().catch(() => null);
  if (!response.ok || data === null) {
    throw new CommerceError(response.status, data ?? { message: '服务响应无效，请稍后重试' });
  }
  return data as T;
}
