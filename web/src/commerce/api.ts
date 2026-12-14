export const orderStatuses = {
  PENDING_PAYMENT: '待支付',
  PAID: '已支付',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
  REFUNDED: '已退款',
  PARTIALLY_REFUNDED: '部分退款',
};
export const memberStatuses = { ACTIVE: '有效', EXPIRED: '已到期', DISABLED: '已停用' };
export function money(value: string | number) {
  const [integer, fraction=''] = String(value).split('.');
  return '¥' + integer.replace(/\B(?=(\d{3})+(?!\d))/g, ',') + '.' + fraction.padEnd(2,'0');
}

export interface Counts { applied: number; unchanged: number; stale: number }
export interface Receipt {
  id: string;
  sha256: string;
  importedAt: string;
  members: Counts;
  orders: Counts;
  replayed: boolean;
}
export interface Member {
  customerId: string;
  customerName: string;
  externalMemberId: string;
  level: string;
  status: keyof typeof memberStatuses;
  joinedAt: string | null;
  expiresAt: string | null;
}
export interface Order {
  externalOrderId: string;
  externalMemberId: string | null;
  status: keyof typeof orderStatuses;
  currency: string;
  amount: string;
  orderedAt: string;
  sourceUpdatedAt: string;
  importId: string;
  sourceRow: number;
}
export interface OrderGroup {
  status: Order['status'];
  currency: string;
  orderCount: number;
  amount: string;
}
export interface Overview { orderCount: number; groups: OrderGroup[] }
export interface Page<T> { items: T[]; total: number; nextCursor: string | null }

export class CommerceError extends Error {
  constructor(public status: number, public data: { message?: string; traceId?: string; section?: string;
    row?: number; field?: string }) {
    super(data.message || '请求失败，请稍后重试');
  }
}

export function commerceErrorMessage(error: unknown): string {
  if (!(error instanceof CommerceError)) return error instanceof Error ? error.message : '请求失败';
  const { section, row, field, traceId } = error.data;
  const fields: Record<string, string> = { amount: '金额', externalOrderId: '订单编号', externalMemberId: '会员编号', currency: '币种', orderedAt: '下单时间', sourceUpdatedAt: '源更新时间', status: '状态' };
  const location = [section === 'orders' ? '订单列表' : section === 'members' ? '会员列表' : '', row ? `第 ${row} 条` : '', field ? fields[field] ?? field : ''].filter(Boolean).join(' · ');
  return `${location ? location + '：' : ''}${error.message}${traceId ? `（追踪号：${traceId}）` : ''}`;
}

export async function exportCommerceOrders(query: Record<string,string>,signal:AbortSignal):Promise<void> {
  return downloadCommerce('/orders/export',`商城订单.${query.format==='csv'?'csv':'xlsx'}`,query,signal);
}
export async function downloadCommerce(path:string,filename:string,query:Record<string,string>,signal:AbortSignal){
  const url=new URL(`/api/commerce${path}`,window.location.origin);
  for(const [field,value] of Object.entries(query))if(value)url.searchParams.set(field,value);
  const response=await fetch(url,{headers:{Authorization:`Bearer ${sessionStorage.getItem('workpanel-token')??''}`},signal});
  if(!response.ok)throw new CommerceError(response.status,await response.json().catch(()=>({message:'导出失败，请重试'})));
  const blob=await response.blob();
  if(signal.aborted)return;
  const link=document.createElement('a'),objectUrl=URL.createObjectURL(blob);
  link.href=objectUrl;link.download=filename;
  document.body.append(link);link.click();link.remove();
  window.setTimeout(()=>URL.revokeObjectURL(objectUrl),1000);
}

export async function commerceApi<T>(path: string, signal: AbortSignal,
  query: Record<string, string> = {}, body?: FormData | Record<string,unknown>,key?:string): Promise<T> {
  const url = new URL('/api/commerce' + path, window.location.origin);
  for (const [field, value] of Object.entries(query)) {
    if (value) url.searchParams.set(field, value);
  }
  const response = await fetch(url, {
    method: body ? 'POST' : 'GET',
    headers: { Authorization: `Bearer ${sessionStorage.getItem('workpanel-token') ?? ''}`, ...(key?{'Idempotency-Key':key}:{}),...(body && !(body instanceof FormData)?{'Content-Type':'application/json'}:{}) },
    signal,
    body:body instanceof FormData?body:JSON.stringify(body),
  });
  const data = await response.json().catch(() => null);
  if (!response.ok || data === null) {
    throw new CommerceError(response.status, data ?? { message: '服务响应无效，请稍后重试' });
  }
  return data as T;
}
