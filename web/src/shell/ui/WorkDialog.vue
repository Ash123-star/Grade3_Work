<script setup lang="ts">
import { Dialog, DialogContent, DialogTitle, DialogDescription } from './dialog';
import { Button } from './button';
import { X } from 'lucide-vue-next';
const props = defineProps<{ title: string; busy?: boolean; wide?: boolean; closeLabel?: string }>();
const emit = defineEmits<{ close: [] }>();
function close() {
  if (!props.busy) emit('close');
}
</script>
<template>
  <Dialog
    :open="true"
    @update:open="
      (v) => {
        if (!v) close();
      }
    "
    ><DialogContent
      :show-close-button="false"
      class="work-dialog"
      :class="{ 'is-wide': wide }"
      @interact-outside.prevent
      ><header>
        <DialogTitle>{{ title }}</DialogTitle
        ><Button
          type="button"
          variant="ghost"
          size="icon"
          :disabled="busy"
          :aria-label="closeLabel || '关闭面板'"
          @click="close"
          ><X
        /></Button>
      </header>
      <DialogDescription class="sr-only">{{ title }}，按 Escape 返回</DialogDescription>
      <div class="work-dialog-body"><slot /></div>
      <slot name="footer" /></DialogContent
  ></Dialog>
</template>
