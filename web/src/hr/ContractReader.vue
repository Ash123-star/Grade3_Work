<script setup lang="ts">
import { computed, ref, onBeforeUnmount, onMounted } from 'vue';
import PdfPages from './PdfPages.vue';
import WorkDialog from '../shell/ui/WorkDialog.vue';
import { Button } from '../shell/ui/button';
import { Badge } from '../shell/ui/badge';
import { Download, FileText, FileDown } from 'lucide-vue-next';
import { request, RequestError, type Row } from '../shared/api';
import { downloadBlob } from './employee-documents';

const props = defineProps<{ token: string; contractId: string; employeeId?: string; records?: Row[] }>();
const emit = defineEmits<{ switch: [id: string]; close: []; denied: [string] }>();
const focusMode = ref(false);
const root = '/hr/contracts/' + encodeURIComponent(props.contractId),
  contract = ref<Row>(),
  versions = ref<Row[]>([]),
  selected = ref<Row>(),
  url = ref(''),
  error = ref(''),
  loading = ref(false),
  downloading = ref(false);
const info = computed(() => {
  const raw = selected.value?.snapshot ?? {};
  return {
    ...raw,
    attachment_id: raw.attachment_id ?? raw.attachmentId,
    pdfId: raw.pdfId ?? raw.pdf_id,
    signed_on: raw.signed_on ?? raw.signedOn,
    starts_on: raw.starts_on ?? raw.startsOn,
    ends_on: raw.ends_on ?? raw.endsOn,
  };
});
const sameFile = computed(() => !!info.value.attachment_id && info.value.attachment_id === info.value.pdfId);
let operation = new AbortController();
function clear() {
  operation.abort();
  operation = new AbortController();
  if (url.value) URL.revokeObjectURL(url.value);
  url.value = '';
  error.value = '';
  downloading.value = false;
}
onBeforeUnmount(clear);
function fail(e: unknown, signal: AbortSignal) {
  if (signal.aborted) return;
  if (e instanceof RequestError && [401, 403].includes(e.status)) {
    clear();
    versions.value = [];
    contract.value = undefined;
    emit('denied', '合同访问权限已失效，请重新登录');
    return;
  }
  error.value = e instanceof Error ? e.message : '读取合同失败，请重试';
}
async function file(v: Row, original: boolean, signal: AbortSignal) {
  const path = root + '/versions/' + v.version + '/' + (original ? 'original' : 'pdf');
  const response = await fetch('/api' + path, {
    headers: { Authorization: `Bearer ${props.token}` },
    signal,
    cache: 'no-store',
  });
  if (!response.ok) {
    const problem = await response.json().catch(() => ({}));
    throw new RequestError(
      response.status,
      problem.code,
      problem.message || '该版本缺少文件，请核对归档记录',
    );
  }
  const encoded = response.headers.get('Content-Disposition')?.match(/filename\*=UTF-8''([^;]+)/i)?.[1];
  const name = encoded ? decodeURIComponent(encoded) : `合同-v${v.version}`;
  const blob = await response.blob();
  signal.throwIfAborted();
  return { blob, name };
}
async function documentFor(v: Row, signal: AbortSignal) {
  if (!v.hasPdf) throw new Error('此版本暂无签署 PDF，请补档。');
  const { blob } = await file(v, false, signal);
  if (blob.type.split(';')[0] !== 'application/pdf' || (await blob.slice(0, 5).text()) !== '%PDF-')
    throw new Error('返回的文件不是 PDF，请核对归档记录。');
  return blob;
}
async function choose(v: Row) {
  clear();
  selected.value = v;
  loading.value = true;
  const signal = operation.signal;
  try {
    if (!v.hasPdf) return;
    const result = await documentFor(v, signal);
    signal.throwIfAborted();
    url.value = URL.createObjectURL(result);
  } catch (e) {
    fail(e, signal);
  } finally {
    if (!signal.aborted) loading.value = false;
  }
}
async function load() {
  clear();
  loading.value = true;
  const signal = operation.signal;
  try {
    const [c, history] = await Promise.all([
      request(root, props.token, signal),
      request<Row[]>(root + '/history', props.token, signal),
    ]);
    signal.throwIfAborted();
    if (c.id !== props.contractId || (props.employeeId && c.employee_id !== props.employeeId))
      throw new Error('合同与所选员工不匹配');
    contract.value = c;
    versions.value = history.filter((v) => v.originalState !== 'MISSING');
    const current = versions.value.find((v) => v.version === c.version);
    if (!current) throw new Error('当前版本缺少原件，请联系管理员核对归档文件');
    await choose(current);
  } catch (e) {
    fail(e, signal);
  } finally {
    if (!signal.aborted) loading.value = false;
  }
}
async function download(original: boolean) {
  const v = selected.value;
  if (!v || downloading.value) return;
  const signal = operation.signal;
  downloading.value = true;
  error.value = '';
  try {
    if (original) {
      const { blob, name } = await file(v, true, signal);
      signal.throwIfAborted();
      downloadBlob(blob, name);
    } else {
      const blob = await documentFor(v, signal);
      signal.throwIfAborted();
      downloadBlob(blob, `${info.value.title || contract.value?.title || '合同'}-v${v.version}.pdf`);
    }
  } catch (e) {
    fail(e, signal);
  } finally {
    if (!signal.aborted) downloading.value = false;
  }
}
onMounted(load);
</script>
<template>
  <WorkDialog title="合同记录" wide @close="emit('close')"
    ><div class="reader-head">
      <FileText /><strong>{{ info.title || contract?.title || '合同文件' }}</strong
      ><Badge v-if="selected && !selected.hasPdf" variant="outline">待补档</Badge
      ><Button variant="outline" @click="focusMode = !focusMode">{{
        focusMode ? '显示信息' : '专注阅读'
      }}</Button
      ><Button
        v-if="!sameFile"
        variant="outline"
        :disabled="!selected || selected.originalState === 'MISSING' || downloading"
        @click="download(true)"
        ><Download />下载原件</Button
      ><Button class="accent-btn" :disabled="!url || downloading" @click="download(false)"
        ><FileDown />{{ sameFile ? '下载合同' : '下载 PDF' }}</Button
      >
    </div>
    <div
      class="reader-columns"
      :class="{ 'single-version': versions.length < 2 && !records?.length, 'focus-mode': focusMode }"
    >
      <div v-if="!focusMode && (versions.length > 1 || records?.length)" class="reader-index">
        <template v-if="records?.length">
          <h3>合同列表</h3>
          <Button
            v-for="r in records"
            :key="r.id"
            variant="ghost"
            :aria-pressed="r.id === contractId"
            @click="r.id !== contractId && emit('switch', r.id)"
          >
            {{ r.employee_name }}<small>{{ r.title }}</small>
          </Button>
        </template>
        <template v-if="versions.length > 1">
          <h3>修订记录</h3>
          <Button
            v-for="v in versions"
            :key="v.version"
            variant="ghost"
            :aria-pressed="selected === v"
            @click="choose(v)"
            >v{{ v.version }} {{ v.version === contract?.version ? '当前版本' : '历史版本'
            }}<small>{{ String(v.changed_at || '').slice(0, 10) }}</small></Button
          >
        </template>
      </div>
      <div class="paper">
        <p v-if="loading" role="status">正在加载合同…</p>
        <p v-if="error" role="alert">
          {{ error }} <Button variant="outline" @click="selected ? choose(selected) : load()">重试</Button>
        </p>
        <p v-if="selected && !selected.hasPdf && !loading" class="missing-document">
          待补档 · 此版本没有可预览的签署 PDF。请在合同管理中通过修订上传新签署件。
        </p>
        <PdfPages v-if="url" :key="url" :url="url" />
      </div>
      <div v-if="!focusMode" class="reader-meta">
        <h3>版本信息</h3>
        <small>合同版本</small>
        <p>{{ selected ? 'v' + selected.version : '—' }}</p>
        <template v-if="contract?.employee_name"
          ><small>所属员工</small>
          <p>{{ contract.employee_name }}</p></template
        >
        <template
          v-for="[label, key] in [
            ['签署日期', 'signed_on'],
            ['生效日期', 'starts_on'],
            ['截止日期', 'ends_on'],
          ]"
          ><small>{{ label }}</small>
          <p>{{ info[key] || '未记录' }}</p></template
        >
        <p v-if="selected?.originalState === 'SHARED_ORIGINAL'">此历史版本与旧版共用原件。</p>
      </div>
    </div></WorkDialog
  >
</template>
