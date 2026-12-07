<script setup lang="ts">
import {onMounted,onBeforeUnmount,ref} from 'vue';
import {CommerceError,commerceApi,commerceErrorMessage,downloadCommerce} from './api';
import {commandKey} from '../crm/api';
const emit=defineEmits<{denied:[message:string]}>();
const labels={CREDIT:'订单入账',OPENING_USED:'期初已用',DEBIT:'消费',REVERSAL:'冲正'};
interface Entry {id:string;customerId:string;customerName:string;kind:keyof typeof labels;amount:string;balanceBefore:string;balanceAfter:string;actorName:string;businessAt:string;reason?:string;content?:string;evidenceRef?:string;reconciliationSource?:string;reversed:boolean}
const filters=ref({customerId:'',actorId:'',from:'',to:'',kind:''});
const applied=ref({...filters.value}),rows=ref<Entry[]>([]),cursor=ref(0),busy=ref(false),error=ref(''),notice=ref('');
const selected=ref<Entry>(),reason=ref(''),available=ref(false);
const controller=new AbortController(),key=commandKey(),limit=30;
async function run(fn:()=>Promise<void>){
  if(busy.value)return;
  busy.value=true;error.value='';
  try{await fn()}catch(e){
    if(controller.signal.aborted)return;
    if(e instanceof CommerceError&&(e.status===401||e.status===403)){
      rows.value=[];selected.value=undefined;available.value=false;notice.value='';
      if(e.status===401)emit('denied',commerceErrorMessage(e));
    }
    error.value=commerceErrorMessage(e);
  }finally{busy.value=false}
}
async function page(offset:number){
  const data=await commerceApi<Entry[]>('/member-value-audit',controller.signal,{...applied.value,cursor:String(offset),limit:String(limit)});
  rows.value=data;cursor.value=offset;available.value=true;selected.value=undefined;
}
function search(){void run(async()=>{applied.value={...filters.value};rows.value=[];available.value=false;notice.value='';await page(0)})}
function reverse(){
  const row=selected.value;
  if(!row||!reason.value.trim())return;
  void run(async()=>{
    const body={reason:reason.value.trim()};
    const result=await commerceApi<{id:string}>('/member-value/'+encodeURIComponent(row.customerId)+'/debits/'+encodeURIComponent(row.id)+'/reversal',
      controller.signal,{},body,key({id:row.id,...body}));
    selected.value=undefined;notice.value='已冲正，交易编号 '+result.id;
    rows.value=[];await page(0);
  });
}
onMounted(search);
onBeforeUnmount(()=>controller.abort());
</script>
<template>
  <section class="data-panel commerce-panel" aria-label="权益流水核查">
    <form @submit.prevent="search"><fieldset :disabled="busy"><legend>查询条件</legend>
      <label>客户编号<input v-model.trim="filters.customerId"></label>
      <label>经办人编号<input v-model.trim="filters.actorId"></label>
      <label>起始业务日<input type="date" v-model="filters.from"></label>
      <label>截止业务日<input type="date" v-model="filters.to" :min="filters.from"></label>
      <label>交易类型<select v-model="filters.kind"><option value="">全部</option><option v-for="(label,k) in labels" :key="k" :value="k">{{label}}</option></select></label>
      <button>查询流水</button>
      <button type="button" :disabled="!available" @click="run(()=>downloadCommerce('/member-value-audit/export','会员权益流水.xlsx',applied,controller.signal))">导出查询结果</button>
    </fieldset></form>
    <p v-if="error" role="alert">{{error}}</p><p v-if="notice" role="status">{{notice}}</p>
    <p v-if="available&&!rows.length">没有符合条件的交易</p>
    <div v-if="rows.length" class="table-scroll" tabindex="0" role="region" aria-label="权益交易">
      <table><thead><tr><th>交易编号</th><th>客户</th><th>类型</th><th>金额（元）</th><th>变动前 / 后</th><th>经办人</th><th>业务时间</th><th>内容 / 原因</th><th>操作</th></tr></thead>
        <tbody><tr v-for="row in rows" :key="row.id"><td>{{row.id}}</td><td>{{row.customerName}}</td><td>{{labels[row.kind]}}</td>
          <td>{{row.amount}}</td><td>{{row.balanceBefore}} / {{row.balanceAfter}}</td><td>{{row.actorName}}</td><td>{{new Date(row.businessAt).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'})}}</td><td>{{[row.content,row.reason].filter(Boolean).join(' / ')}}<div v-if="row.evidenceRef">凭据 {{row.evidenceRef}} · 批次 {{row.reconciliationSource}}</div></td>
          <td><button v-if="row.kind==='DEBIT'&&!row.reversed" :disabled="busy" @click="selected=row;reason=''">全额冲正</button><span v-if="row.reversed">已冲正</span></td>
        </tr></tbody></table>
    </div>
    <form v-if="selected" @submit.prevent="reverse"><p>确认冲正 {{selected.customerName}} 的交易 {{selected.id}}，退回 {{selected.amount}} 元</p>
      <label>冲正原因<textarea required maxlength="500" v-model.trim="reason"/></label>
      <button :disabled="busy||!reason">确认全额冲正</button><button type="button" :disabled="busy" @click="selected=undefined">取消</button>
    </form>
    <nav v-if="available&&(cursor||rows.length===limit)" class="pagination" aria-label="流水分页">
      <button :disabled="busy||!cursor" @click="run(()=>page(cursor-limit))">上一页</button>
      <button :disabled="busy||rows.length!==limit" @click="run(()=>page(cursor+limit))">下一页</button>
    </nav>
  </section>
</template>
