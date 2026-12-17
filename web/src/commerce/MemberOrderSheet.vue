<script setup lang="ts">
import { Button } from '../shell/ui/button';
import { Input } from '../shell/ui/input';
import { Table, TableHeader, TableRow, TableHead, TableCell, TableBody } from '../shell/ui/table';

import { computed, onBeforeUnmount, ref } from 'vue';
import { CommerceError, commerceErrorMessage } from './api';
import { prepareMemberOrders, downloadMemberTemplate, type MemberReceipt } from './memberOrders';
import { Checkbox } from '../shell/ui/checkbox';
const emit = defineEmits<{ denied: [message: string] }>();
const busy = ref(false),
  error = ref(''),
  accepted = ref(false);
const batch = ref<Awaited<ReturnType<typeof prepareMemberOrders>>>(),
  receipt = ref<MemberReceipt>();
const result = computed(() => batch.value?.preview);
const labels = { OPEN: '开通', RENEW: '续期', APPLY: '兑现', SKIP: '跳过', ERROR: '异常', DUPLICATE: '重复' };
let current: AbortController | undefined;
async function run(action: (signal: AbortSignal) => Promise<void>) {
  current?.abort();
  const task = (current = new AbortController());
  busy.value = true;
  error.value = '';
  try {
    await action(task.signal);
  } catch (e) {
    if (task.signal.aborted) return;
    if (e instanceof CommerceError && (e.status === 401 || e.status === 403)) batch.value = undefined;
    if (e instanceof CommerceError && [401, 403].includes(e.status)) emit('denied', commerceErrorMessage(e));
    else error.value = commerceErrorMessage(e);
  } finally {
    if (current === task) busy.value = false;
  }
}
function choose(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  current?.abort();
  batch.value = undefined;
  receipt.value = undefined;
  error.value = '';
  accepted.value = false;
  if (file && !/\.xlsx$/i.test(file.name)) {
    error.value = '请选择 .xlsx 原表';
    input.value = '';
    return;
  }
  if (!file) return;
  void run(async (signal) => {
    const output = await prepareMemberOrders(file, signal);
    if (!signal.aborted) batch.value = output;
  });
}
function confirm() {
  const ready = batch.value;
  if (!ready || !accepted.value || receipt.value || busy.value) return;
  void run(async (signal) => {
    const output = await ready.confirm(signal);
    if (!signal.aborted) receipt.value = output;
  });
}
onBeforeUnmount(() => current?.abort());
</script>
<template>
  <div class="commerce-upload">
    <Button variant="outline" :disabled="busy" @click="run(downloadMemberTemplate)">
      下载会员订单原表
    </Button>
    <label>会员订单原表（必填）<Input type="file" accept=".xlsx" :disabled="busy" @change="choose" /></label>
  </div>
  <p v-if="busy" role="status">正在处理…</p>
  <p v-if="error" role="alert">{{ error }}</p>
  <template v-if="result">
    <p role="status">
      来源 {{ result.sourceRows }} 行，归组 {{ result.orders.length }} 单。{{
        receipt ? '已收到导入回执。' : '仅预检，尚未写入。'
      }}
    </p>
    <div class="table-scroll" role="region" aria-label="会员订单核对" tabindex="0">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>来源行</TableHead>
            <TableHead>订单编号</TableHead>
            <TableHead>匹配客户</TableHead><TableHead>处理方式</TableHead><TableHead>变更前</TableHead
            ><TableHead>扣减</TableHead><TableHead>变更后</TableHead><TableHead>核对说明</TableHead></TableRow
          ></TableHeader
        >
        <TableBody
          ><TableRow v-for="o in result.decisions" :key="o.rows.join('-')"
            ><TableCell>{{ o.rows.join('、') }}</TableCell
            ><TableCell>{{ o.orderId || '缺失' }}</TableCell
            ><TableCell>{{ o.customerLabel || '未匹配' }}</TableCell
            ><TableCell>{{ labels[o.action] || o.action }}</TableCell
            ><TableCell>{{ o.before ?? '—' }}</TableCell
            ><TableCell>{{ o.deducted ?? '—' }}</TableCell
            ><TableCell>{{ o.after ?? '—' }}</TableCell
            ><TableCell>{{ o.message }}</TableCell></TableRow
          ></TableBody
        ></Table
      >
    </div>
    <p v-if="receipt" role="status">
      批次 {{ receipt.batchId }} · 已导入 {{ receipt.imported }}，开通 {{ receipt.opened }}，续期
      {{ receipt.renewed }}，跳过 {{ receipt.skipped }}，扣减 {{ receipt.deducted }} 元
    </p>
    <div v-else-if="result.confirmable && result.previewToken" class="hr-actions">
      <label><Checkbox v-model="accepted" /> 已核对客户、会员期和金额（必填）</label
      ><Button :disabled="busy || !accepted" @click="confirm">确认导入</Button>
    </div>
    <p v-else>{{ result.blockedReason || '当前原表没有可确认的数据' }}</p></template
  >
</template>
