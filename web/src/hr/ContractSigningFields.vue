<script setup lang="ts">
import { Input } from '../shell/ui/input';
import { Checkbox } from '../shell/ui/checkbox';

defineProps<{ today: string; endsOn?: string; signedError?: boolean; salaryError?: boolean }>();
const signedOn = defineModel<string>('signedOn');
const monthlySalary = defineModel<string>('monthlySalary');
const confirmed = defineModel<boolean>('confirmed');
</script>

<template>
  <label>
    签署日期（必填）
    <Input v-model="signedOn" type="date" :max="endsOn && endsOn < today ? endsOn : today"
      :aria-invalid="signedError || undefined" required />
  </label>
  <label>
    月薪（元，选填）
    <Input v-model.trim="monthlySalary" inputmode="decimal" maxlength="12"
      placeholder="留空保留员工当前月薪" :aria-invalid="salaryError || undefined" />
  </label>
  <label><Checkbox v-model="confirmed" /> 已核对原件与签署信息（必填）</label>
</template>
