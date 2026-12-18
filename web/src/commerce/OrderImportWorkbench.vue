<script setup lang="ts">
import {computed,onBeforeUnmount,ref} from 'vue';
import {Download,UploadFilled} from '@element-plus/icons-vue';
import {commerceApi,CommerceError,commerceErrorMessage,downloadCommerce,money} from './api';
import {commandKey,type Row} from '../crm/api';
const emit=defineEmits<{denied:[string];confirmed:[]}>();
const input=ref<HTMLInputElement>(),busy=ref(false),error=ref(''),report=ref<Row>(),issues=ref(true);
const summary=computed(()=>report.value?.summary),id=ref(''),name=ref(''),confirmed=ref(false);
const ctrl=new AbortController(),key=commandKey();
onBeforeUnmount(()=>ctrl.abort());
async function run(action:()=>Promise<void>){
  if(busy.value)return;
  busy.value=true;error.value='';
  try{await action()}catch(e){
    if(e instanceof CommerceError&&[401,403].includes(e.status))emit('denied',e.message);
    else if(!ctrl.signal.aborted)error.value=commerceErrorMessage(e);
  }finally{busy.value=false}
}
function download(problems=false){
  const path=problems?`/imports/sheets/${id.value}/skipped-export`:'/imports/template';
  void run(()=>downloadCommerce(path,problems?'问题行.xlsx':'商城订单导入模板.xlsx',{format:'xlsx'},ctrl.signal));
}
function preview(files?:FileList|null){
  if(!files?.length)return;
  const batch=Array.from(files);
  if(input.value)input.value.value='';
  void run(async()=>{
    report.value=undefined;confirmed.value=false;name.value='';
    const file=batch[0];
    if(batch.length!==1||!/\.(csv|xlsx)$/i.test(file.name)||file.size>5*1024*1024)throw Error('请选择一份 5 MiB 以内的 XLSX 或 CSV 文件');
    const body=new FormData();body.append('file',file);name.value=file.name;
    const data=await commerceApi<Row>('/imports/sheets/preview',ctrl.signal,{},body);
    report.value=data;id.value=data.id;issues.value=!!data.skippedDetails.length;
  });
}
function confirm(){
  void run(async()=>{
    report.value=await commerceApi<Row>(`/imports/sheets/${id.value}/confirm`,ctrl.signal,{},{skipInvalid:true},key(id.value));
    confirmed.value=true;issues.value=!!report.value.skippedDetails.length;emit('confirmed');
  });
}
</script>
<template>
  <div class="split" :aria-busy="busy">
    <section class="panel">
      <div class="line"><h2>订单导入</h2><button class="text-button" :disabled="busy" @click="download()"><Download/>下载商城订单导入模板</button></div>
      <input hidden ref="input" type="file" accept=".xlsx,.csv" @change="preview(input?.files)">
      <button class="dropzone" :disabled="busy" @click="input?.click()" @dragover.prevent @drop.prevent="preview($event.dataTransfer?.files)">
        <UploadFilled/><b>{{name||'选择或拖入文件'}}</b><small>商城订单 · XLSX / CSV · ≤ 5 MiB</small>
      </button>
      <small>会员编号留空的订单视为访客订单，不计入会员额度。</small>
      <p v-if="busy" role="status">正在处理…</p>
      <p v-if="error" role="alert" class="alert error">{{error}}</p>
      <template v-if="summary">
        <div class="totals">
          <span><b>{{summary.validRows}}</b>{{confirmed?'已录入':'合法订单'}}</span>
          <span><b>{{summary.affectedCustomers}}</b>累加客户</span>
          <span><b>{{summary.skippedRows}}</b>跳过</span>
        </div>
        <small>共 {{summary.totalRows}} 行 · 未变化 {{summary.unchangedRows}} 行</small>
        <p v-if="confirmed" class="alert success" role="status">已完成录入 · 新增 {{report?.applied}} 笔</p>
        <p v-else-if="!summary.validRows&&!summary.unchangedRows" class="warning">没有可导入的订单</p>
        <button v-else class="primary wide" :disabled="busy" @click="confirm">{{summary.skippedRows?'跳过问题行并':''}}确认录入</button>
      </template>
    </section>
    <section class="panel">
      <div class="line">
        <nav class="segment" aria-label="导入明细">
          <button :aria-pressed="issues" @click="issues=true">跳过的问题行</button>
          <button :aria-pressed="!issues" @click="issues=false">额度累加</button>
        </nav>
        <button v-if="issues&&summary?.skippedRows" :disabled="busy" @click="download(true)"><Download/>导出问题行</button>
      </div>
      <p v-if="!report" class="empty-state">暂无预检结果</p>
      <template v-else-if="issues">
        <p v-if="!summary.skippedRows" class="empty-state">没有问题行</p>
        <article v-for="r in report.skippedDetails" :key="r.row" class="record">
          <div class="line"><b>第 {{r.row}} 行 · {{r.fields.join('、')}}</b><span class="field-error">{{r.reason}}</span></div>
          <p>订单号：{{r.externalOrderId||'空'}} · 会员编号：{{r.rawCustomerRef||'空'}}</p><small>{{r.suggestion}}</small>
        </article>
      </template>
      <template v-else>
        <p v-if="!summary.affectedCustomers" class="empty-state">没有新增额度</p>
        <article v-for="c in report.customerAccumulations" :key="c.customerId" class="record">
          <div class="line"><b>{{c.customerName}} · {{c.orderCount}} 笔</b><b>+{{money(c.addedAmount)}}</b></div>
          <p>{{c.externalMemberId||c.customerId}} · {{money(c.previousQuota)}} → {{money(c.newQuota)}}</p>
          <small>{{c.orderIds.join('、')}}</small>
        </article>
      </template>
    </section>
  </div>
</template>
<style scoped>
.dropzone,.alert,.warning{margin:18px 0}
.totals{display:grid;grid-template-columns:repeat(3,1fr);text-align:center;font-size:13px;margin:26px 0 16px}
.totals b{display:block;font-size:26px;color:var(--brand-emerald)}
.totals span+span{border-left:1px solid var(--border-subtle)}
.totals span:last-child b{color:var(--status-warn-fg)}
.record .field-error{margin:0}
</style>
