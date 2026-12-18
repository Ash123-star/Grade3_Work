import { onBeforeUnmount, ref, shallowRef } from 'vue';
import { request, RequestError } from '../shared/api';

// Replace stale reads on page changes; a late response must never repopulate a cleared view.
export function useDeskRead<T>(token: string, denied: (message: string) => void) {
  const data = shallowRef<T>(),
    error = ref(''),
    loading = ref(false);
  let active: AbortController | undefined;
  onBeforeUnmount(() => active?.abort());
  async function load(path: string, validate: (value: T) => boolean) {
    active?.abort();
    const controller = (active = new AbortController());
    data.value = undefined;
    loading.value = true;
    error.value = '';
    try {
      const value = await request<T>(path, token, controller.signal);
      if (controller.signal.aborted) return;
      if (!value || !validate(value)) throw new Error('数据格式异常，请稍后重试');
      data.value = value;
    } catch (e) {
      if (controller.signal.aborted) return;
      if (e instanceof RequestError && [401, 403].includes(e.status))
        denied('登录或管理员权限已失效，请重新登录');
      else error.value = e instanceof Error ? e.message : '读取失败，请重试';
    } finally {
      if (controller === active) loading.value = false;
    }
  }
  return { data, error, loading, load };
}
