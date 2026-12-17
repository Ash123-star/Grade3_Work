<script setup lang="ts">
import { Button } from '../shell/ui/button';
import { Textarea } from '../shell/ui/textarea';

import { ref } from 'vue';
type Draft = { employee_id: string; version: number; fields: Record<string, string> };
const props = defineProps<{ draft: Draft; latest: Draft | null; busy: boolean }>();
const emit = defineEmits<{
  save: [fields: Record<string, string>, version: number];
  close: [];
  compared: [];
}>();
const fields = ref({ ...props.draft.fields });
const baseline = ref(props.draft);
const labels: Record<string, string> = {
  employer: '用人单位',
  employee: '员工姓名',
  term: '合同期限与试用约定',
  work: '工作内容及地点',
  hours: '工作时间与休假',
  pay: '劳动报酬',
  benefits: '社会保险与福利',
  protection: '劳动保护',
  termination: '变更、解除与争议处理',
  additional: '补充约定',
};
function compare() {
  const latest = props.latest;
  if (!latest) return;
  for (const key of Object.keys(labels))
    if ((fields.value[key] ?? '') === (baseline.value.fields[key] ?? ''))
      fields.value[key] = latest.fields[key] ?? '';
  baseline.value = latest;
  emit('compared');
}
function submit() {
  const changed = Object.fromEntries(
    Object.entries(fields.value).filter(([k, v]) => v !== (baseline.value.fields[k] ?? '')),
  );
  if (!props.latest && Object.keys(changed).length) emit('save', changed, baseline.value.version);
}
</script>
<template>
  <form aria-label="未签合同草稿" @submit.prevent="submit">
    <fieldset :disabled="busy">
      <legend>未签合同草稿 · v{{ baseline.version }}</legend>
      <template v-for="(label, key) in labels" :key="key">
        <label>{{ label }}<Textarea v-model="fields[key]" maxlength="4000" /></label>
        <p v-if="latest && (latest.fields[key] ?? '') !== (baseline.fields[key] ?? '')">
          {{ label }}（服务器 v{{ latest.version }}）：{{ latest.fields[key] || '未填写' }}
        </p>
      </template>
      <Button variant="outline" v-if="latest" type="button" @click="compare">已核对差异，继续编辑</Button>
      <Button variant="outline" type="submit" :disabled="!!latest">保存草稿</Button
      ><Button variant="outline" type="button" @click="emit('close')">关闭草稿</Button>
    </fieldset>
  </form>
</template>
