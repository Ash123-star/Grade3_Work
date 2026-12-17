import { commerceApi, downloadCommerce } from './api';

const root = '/imports/member-orders';
export type MemberDecision = {
  orderId: string;
  rows: number[];
  action: 'OPEN' | 'RENEW' | 'APPLY' | 'SKIP' | 'ERROR' | 'DUPLICATE';
  winner: string;
  customerLabel: string | null;
  message: string;
  before: string | null;
  deducted: string | null;
  after: string | null;
};
export type MemberPreview = {
  sourceRows: number;
  orders: { orderId: string; expiresOn: string; orderAmount: string | null; issues: string[] }[];
  decisions: MemberDecision[];
  confirmable: boolean;
  blockedReason: string;
  previewToken: string | null;
  comparison?: { orderId: string; status: string; previousRows: number[]; currentRows: number[]; changedFields: string[] }[];
};
export type MemberReceipt = {
  batchId: string;
  imported: number;
  opened: number;
  renewed: number;
  skipped: number;
  deducted: string;
};
export function downloadMemberTemplate(signal: AbortSignal) {
  return downloadCommerce(`${root}/template`, '会员订单原表.xlsx', {}, signal);
}

// The original file, preview and retry key stay together until this selection is discarded.
export async function prepareMemberOrders(file: File, signal: AbortSignal, previous?: File) {
  for (const item of previous ? [file, previous] : [file]) {
    if (!/\.xlsx$/i.test(item.name) || !item.size || item.size > 1048576)
      throw new Error('请选择非空的 .xlsx 原表，每份不超过 1 MiB');
  }
  const form = new FormData();
  form.append('file', file);
  if (previous) form.append('previousFile', previous);
  const preview = await commerceApi<MemberPreview>(`${root}/preview`, signal, {}, form);
  if (!Array.isArray(preview.decisions) || preview.decisions.length !== preview.orders?.length)
    throw new Error('当前服务未返回会员核对结果，请检查后端版本');
  const token = preview.previewToken;
  const key = crypto.randomUUID();
  return {
    preview,
    async confirm(confirmSignal: AbortSignal) {
      if (!preview.confirmable || !token) throw new Error(preview.blockedReason || '请重新预检');
      const body = new FormData();
      body.append('file', file);
      body.append('previewToken', token);
      const result = await commerceApi<MemberReceipt>(`${root}/confirm`, confirmSignal, {}, body, key);
      if (!result.batchId || !Number.isInteger(result.imported)) throw new Error('未收到完整回执，请重试原批次');
      return result;
    },
  };
}
