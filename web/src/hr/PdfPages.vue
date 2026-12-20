<script setup lang="ts">
import { ref, shallowRef, onMounted, onBeforeUnmount, watch, nextTick } from 'vue';
import { Button } from '../shell/ui/button';
import { ChevronLeft, ChevronRight, ZoomIn, ZoomOut } from 'lucide-vue-next';
import type { PDFDocumentLoadingTask, PDFDocumentProxy, RenderTask } from 'pdfjs-dist';
const props = defineProps<{ url: string }>();
const frame = ref<HTMLDivElement>(),
  doc = shallowRef<PDFDocumentProxy>(),
  page = ref(1),
  scale = ref(100),
  width = ref(0),
  error = ref('');
const ratios = ref<number[]>([]);
const ctrl = new AbortController();
let job: PDFDocumentLoadingTask | undefined,
  resize: ResizeObserver | undefined,
  scheduled = 0;
const drawings = new Map<number, { canvas: HTMLCanvasElement; task?: RenderTask }>();
function release(n: number) {
  const record = drawings.get(n);
  if (!record) return;
  drawings.delete(n);
  record.task?.cancel();
  record.canvas.remove();
  record.canvas.width = record.canvas.height = 0;
}
function sheetAt(n: number) {
  return frame.value?.querySelector<HTMLElement>(`[data-page="${n}"]`);
}
async function paint(n: number) {
  const host = sheetAt(n),
    pdf = doc.value;
  if (!host || !pdf || drawings.has(n)) return;
  const canvas = document.createElement('canvas');
  const record: { canvas: HTMLCanvasElement; task?: RenderTask } = { canvas };
  drawings.set(n, record);
  try {
    const sheet = await pdf.getPage(n);
    if (drawings.get(n) !== record) return;
    const base = sheet.getViewport({ scale: 1 });
    ratios.value[n - 1] = base.height / base.width;
    const viewport = sheet.getViewport({
      scale: Math.min((width.value * 2) / base.width, 4096 / Math.max(base.width, base.height)),
    });
    canvas.width = Math.floor(viewport.width);
    canvas.height = Math.floor(viewport.height);
    canvas.setAttribute('aria-label', `合同第 ${n} 页`);
    record.task = sheet.render({ canvas, viewport });
    await record.task.promise;
    if (drawings.get(n) === record) {
      host.appendChild(canvas);
      host.dataset.loaded = 'true';
    }
  } catch {
    if (drawings.get(n) === record) host.dataset.failed = 'true';
  }
}
// Keep page slots in document order; only the visible range and its neighbours need bitmaps.
function update() {
  const box = frame.value;
  if (!box || !doc.value || !width.value) return;
  const top = box.scrollTop,
    bottom = top + box.clientHeight;
  let lo = 1,
    hi = doc.value.numPages;
  while (lo < hi) {
    const mid = Math.ceil((lo + hi) / 2);
    if ((sheetAt(mid)?.offsetTop ?? Infinity) <= top + 15) lo = mid;
    else hi = mid - 1;
  }
  let last = lo,
    active = lo,
    best = 0;
  for (let i = lo; i <= doc.value.numPages; i++) {
    const el = sheetAt(i);
    if (!el || el.offsetTop >= bottom) break;
    const height = Math.min(bottom, el.offsetTop + el.offsetHeight) - Math.max(top, el.offsetTop);
    if (height > best) {
      best = height;
      active = i;
    }
    last = i;
  }
  page.value = bottom >= box.scrollHeight - 1 && top > 0 ? doc.value.numPages : active;
  for (const n of drawings.keys()) if (n < lo - 1 || n > last + 1) release(n);
  for (let i = Math.max(1, lo - 1); i <= Math.min(doc.value.numPages, last + 1); i++) void paint(i);
}
function schedule() {
  cancelAnimationFrame(scheduled);
  scheduled = requestAnimationFrame(update);
}
function jump(n: number) {
  const box = frame.value,
    el = sheetAt(n);
  if (!box || !el) return;
  box.scrollTop = el.offsetTop - 14;
  schedule();
}
async function fit() {
  const box = frame.value;
  if (!box) return;
  const w = Math.floor((Math.min(860, Math.max(120, box.clientWidth - 30)) * scale.value) / 100);
  if (w === width.value) return;
  const anchor = sheetAt(page.value),
    fraction = anchor ? (box.scrollTop + 14 - anchor.offsetTop) / Math.max(1, anchor.offsetHeight) : 0;
  for (const n of drawings.keys()) release(n);
  width.value = w;
  await nextTick();
  if (ctrl.signal.aborted) return;
  if (anchor) box.scrollTop = anchor.offsetTop + fraction * anchor.offsetHeight - 14;
  if (scale.value === 100) box.scrollLeft = 0;
  schedule();
}
watch(scale, fit);
onMounted(async () => {
  try {
    const [pdf, worker, response] = await Promise.all([
      // Both realms need the legacy build on browsers without Uint8Array.toHex (e.g. Edge 135).
      import('pdfjs-dist/legacy/build/pdf.mjs'),
      import('pdfjs-dist/legacy/build/pdf.worker.min.mjs?worker&url'),
      fetch(props.url, { signal: ctrl.signal }),
    ]);
    if (!response.ok) throw Error();
    const data = await response.arrayBuffer();
    ctrl.signal.throwIfAborted();
    pdf.GlobalWorkerOptions.workerSrc = worker.default;
    job = pdf.getDocument({
      data,
      isEvalSupported: false,
      stopAtErrors: true,
      cMapUrl: `${import.meta.env.BASE_URL}pdfjs/cmaps/`,
      cMapPacked: true,
      standardFontDataUrl: `${import.meta.env.BASE_URL}pdfjs/standard_fonts/`,
    });
    const file = await job.promise;
    const first = (await file.getPage(1)).getViewport({ scale: 1 });
    ctrl.signal.throwIfAborted();
    ratios.value = Array(file.numPages).fill(first.height / first.width);
    doc.value = file;
    await nextTick();
    if (!frame.value) return;
    resize = new ResizeObserver(fit);
    resize.observe(frame.value);
    await fit();
  } catch {
    if (!ctrl.signal.aborted) error.value = '无法显示此 PDF，请下载文件核对。';
  }
});
onBeforeUnmount(() => {
  ctrl.abort();
  resize?.disconnect();
  cancelAnimationFrame(scheduled);
  for (const n of drawings.keys()) release(n);
  void job?.destroy();
});
</script>
<template>
  <section class="pdf-frame" aria-label="合同 PDF 预览">
    <div class="pdf-nav">
      <Button variant="ghost" size="icon-sm" aria-label="上一页" :disabled="page <= 1" @click="jump(page - 1)"
        ><ChevronLeft /></Button
      >{{ page }} / {{ doc?.numPages ?? '…'
      }}<Button
        variant="ghost"
        size="icon-sm"
        aria-label="下一页"
        :disabled="!doc || page >= doc.numPages"
        @click="jump(page + 1)"
        ><ChevronRight /></Button
      ><Button variant="ghost" size="icon-sm" aria-label="缩小" :disabled="scale <= 50" @click="scale -= 25"
        ><ZoomOut /></Button
      ><button class="fit" aria-label="适应宽度" @click="scale = 100">
        {{ scale === 100 ? '适宽' : scale + '%' }}</button
      ><Button variant="ghost" size="icon-sm" aria-label="放大" :disabled="scale >= 200" @click="scale += 25"
        ><ZoomIn
      /></Button>
    </div>
    <div ref="frame" class="pdf-scroll" tabindex="0" aria-label="连续滚动阅读合同" @scroll.passive="schedule">
      <p v-if="error" role="alert">{{ error }}</p>
      <p v-else-if="!doc" role="status">正在加载合同…</p>
      <div
        v-for="(ratio, i) in ratios"
        :key="i"
        :data-page="i + 1"
        class="pdf-sheet"
        :style="{ width: width + 'px', height: Math.round(width * ratio) + 'px' }"
      >
        <span>第 {{ i + 1 }} 页</span>
      </div>
    </div>
  </section>
</template>
<style scoped>
.pdf-frame {
  height: 100%;
  width: 100%;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  grid-template-rows: 48px minmax(0, 1fr);
}
.pdf-nav {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 8px;
  background: #f6f7f9;
  border-bottom: 1px solid #e2e7ee;
}
.pdf-nav button {
  margin: 0;
  padding: 6px;
  width: 32px;
  height: 32px;
  align-items: center;
}
.pdf-scroll {
  overflow: auto;
  position: relative;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
  padding: 14px;
  min-width: 0;
}
.pdf-sheet {
  position: relative;
  margin: 0 auto 16px;
  background: #fff;
  box-shadow: 0 1px 6px #15202f20;
  display: grid;
  place-items: center;
  color: #697382;
}
.pdf-sheet:last-child {
  margin-bottom: 0;
}
.pdf-sheet[data-failed]::after {
  content: '该页显示失败，请下载合同核对。';
  position: absolute;
  background: white;
  color: #a1342b;
}
.pdf-sheet :deep(canvas) {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  display: block;
  max-width: none;
  margin: auto;
  background: white;
  box-shadow: 0 1px 6px #15202f20;
}
@media (max-width: 800px) {
  .pdf-frame {
    height: 65vh;
  }
}
</style>
