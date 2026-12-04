<script setup lang="ts">
import { computed,ref,onBeforeUnmount } from 'vue';
import {requestKey} from '../shared/requestKey';
import { commerceApi,downloadCommerce,CommerceError,commerceErrorMessage } from './api';
const emit=defineEmits<{batch:[id:string];denied:[error:string]}>();
const states={READY:'可写入',INVALID:'无效',CONFLICT:'冲突',UNCHANGED:'未变',STALE:'旧版本'};
interface Preview {id:string; filename:string; ready:number;unchanged:number;stale:number;invalid:number;conflict:number;replayed?:boolean;importId?:string;skipped?:number;rowDetailsAvailable?:boolean;rows:{row:number;externalOrderId:string;status:keyof typeof states;field?:string;reason?:string}[]}
interface Result {importId:string;applied:number;unchanged:number;stale:number;skipped:number;replayed?:boolean}
const preview=ref<Preview>(),result=ref<Result>(),skip=ref(false),busy=ref(false),error=ref('');
let task:AbortController|undefined,key='';
const canConfirm=computed(()=>!!preview.value?.ready&&!busy.value&&!preview.value.replayed&&(skip.value||preview.value.invalid+preview.value.conflict===0));
async function run(action:(signal:AbortSignal)=>Promise<void>){
  task?.abort();const t=task=new AbortController();busy.value=true;error.value='';
  try{await action(t.signal)}catch(e){if(!t.signal.aborted){if(e instanceof CommerceError&&e.status===401)emit('denied',commerceErrorMessage(e));else error.value=commerceErrorMessage(e)}}
  finally{if(task===t)busy.value=false}
}
function choose(e:Event){
  task?.abort();const input=e.target as HTMLInputElement,file=input.files?.[0];input.value='';preview.value=undefined;result.value=undefined;skip.value=false;error.value='';key=requestKey();
  if(!file)return;if(file.size>1048576){error.value='文件大小上限为 1 MiB';return}
  const body=new FormData();body.append('file',file);
  void run(async signal=>{const p=await commerceApi<Preview>('/imports/orders/preview',signal,{},body);if(!signal.aborted)preview.value=p});
}
function confirm(){
  const p=preview.value;if(!p||!canConfirm.value)return;
  void run(async signal=>{const r=await commerceApi<Result>(`/imports/orders/${encodeURIComponent(p.id)}/confirm`,signal,{},{skipInvalid:skip.value},key+(skip.value?'-skip':''));if(!signal.aborted){result.value=r;preview.value=undefined}});
}
onBeforeUnmount(()=>task?.abort());
</script>
<template>
  <div class="commerce-upload">
    <button :disabled="busy" @click="run(s=>downloadCommerce('/imports/orders/template','商城订单导入模板.xlsx',{},s))">下载标准订单模板（.xlsx）</button>
    <label>订单表格<input type="file" accept=".csv,.xlsx" :disabled="busy" @change="choose"></label>
  </div>
  <p v-if="error" role="alert">{{error}}</p><p v-if="busy" role="status">正在处理…</p>
  <template v-if="preview"><h2>{{preview.filename}}</h2>
    <p>可写入 {{preview.ready}}，未变 {{preview.unchanged}}，旧版本 {{preview.stale}}，<template v-if="preview.rowDetailsAvailable!==false">冲突 {{preview.conflict}}，无效 {{preview.invalid}}</template><template v-else>历史回执仅记录跳过 {{preview.skipped}} 行，无逐行明细</template>。</p>
    <p v-if="preview.replayed && preview.importId" role="status">检测到相同文件重放，未重复写入订单。批次 {{preview.importId}} <button @click="emit('batch',preview.importId)">查看本批订单</button></p>
    <div class="table-scroll"><table><thead><tr><th>行号</th><th>订单编号</th><th>预检结果</th><th>问题</th></tr></thead>
    <tbody><tr v-for="r in preview.rows" :key="r.row"><td>{{r.row}}</td><td>{{r.externalOrderId}}</td><td><span class="badge" :class="{inactive:r.status!=='READY'}">{{states[r.status]}}</span></td><td>{{[r.field,r.reason].filter(Boolean).join('：')}}</td></tr></tbody></table></div>
    <label v-if="!preview.replayed && preview.conflict+preview.invalid"><input v-model="skip" type="checkbox">跳过问题行并仅导入可用行</label>
  </template>
  <button class="primary" :disabled="!canConfirm" @click="confirm">确认导入</button>
  <span v-if="!busy && !result && !preview">请先选择订单表格</span><span v-else-if="preview && !preview.ready && !preview.replayed">没有可写入的订单</span>
  <section v-if="result" role="status"><h2>{{result.replayed?'检测到相同文件重放，未重复写入订单':'导入完成'}}</h2><p>批次 {{result.importId}}：写入 {{result.applied}}，相同 {{result.unchanged}}，旧版本 {{result.stale}}，跳过 {{result.skipped}}。</p><button @click="emit('batch',result.importId)">查看本批订单</button></section>
</template>
