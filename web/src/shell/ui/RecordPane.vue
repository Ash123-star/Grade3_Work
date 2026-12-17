<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch, nextTick } from 'vue';
import { ChevronUp, ChevronDown, Maximize2, Minimize2, X } from 'lucide-vue-next';
const props = defineProps<{
  title: string;
  index: number;
  count: number;
  closeLabel?: string;
  busy?: boolean;
  nested?: boolean;
}>();
const emit = defineEmits<{ close: []; select: [index: number] }>();
const expanded = ref(false),
  panel = ref<HTMLDialogElement>();
const narrow = matchMedia('(max-width: 1100px)');
let previous: HTMLElement | null;
function mode() {
  const el = panel.value;
  if (!el) return;
  const modal = !props.nested && (narrow.matches || expanded.value);
  if (el.open && el.matches(':modal') === modal) return;
  el.close();
  if (modal) el.showModal();
  else el.show();
}
function close() {
  if (!props.busy && !props.nested) emit('close');
}
function escape(e: KeyboardEvent) {
  if (e.key === 'Escape' && !e.defaultPrevented && !document.querySelector('[data-slot="dialog-content"]'))
    close();
}
watch(expanded, mode);
// Reopen the mobile modal after the nested reader has consumed its Escape event.
watch(
  () => props.nested,
  (nested) => {
    if (nested) mode();
    else requestAnimationFrame(mode);
  },
);
watch(
  () => props.index,
  () => panel.value?.scrollTo(0, 0),
);
onMounted(() => {
  previous = document.activeElement as HTMLElement;
  mode();
  narrow.addEventListener('change', mode);
  window.addEventListener('keydown', escape, true);
});
onBeforeUnmount(() => {
  window.removeEventListener('keydown', escape, true);
  narrow.removeEventListener('change', mode);
  panel.value?.close();
  nextTick(() => previous?.isConnected && previous.focus({ preventScroll: true }));
});
</script>
<template>
  <dialog ref="panel" class="record-pane" :aria-label="title" :class="{ expanded }" @cancel.prevent="close">
    <header class="pane-head">
      <strong>{{ title }}</strong>
      <template v-if="index >= 0 && count > 1">
        <small aria-live="polite">{{ index + 1 }} / {{ count }}</small>
        <button aria-label="上一条" :disabled="busy || index === 0" @click="emit('select', index - 1)">
          <ChevronUp />
        </button>
        <button aria-label="下一条" :disabled="busy || index + 1 >= count" @click="emit('select', index + 1)">
          <ChevronDown />
        </button>
      </template>
      <button
        class="pane-expand"
        :aria-label="expanded ? '收起详情' : '展开详情'"
        @click="expanded = !expanded"
      >
        <Minimize2 v-if="expanded" /><Maximize2 v-else />
      </button>
      <button :aria-label="closeLabel || '关闭详情'" :disabled="busy" @click="close"><X /></button>
    </header>
    <div class="pane-inner"><slot /></div>
  </dialog>
</template>
