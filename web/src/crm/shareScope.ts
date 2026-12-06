import { labels } from './contract';

export const collections: Record<string,string> = {
  'collection:entries': '全部补充资料', 'collection:progress': '全部跟进记录',
};
export function resourceName(resource: string) {
  return collections[resource] || (resource.startsWith('field:') && labels[resource.slice(6)]) || resource;
}
export function shanghaiInput(now = new Date()) {
  return new Date(now.getTime() + 8 * 3600000).toISOString().slice(0, 16);
}
export function shanghaiInstant(input: string) {
  return input ? input + ':00+08:00' : null;
}
