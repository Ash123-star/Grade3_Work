<script setup lang="ts">
import {computed,onBeforeUnmount,ref} from 'vue';
import {commerceApi,CommerceError,commerceErrorMessage,downloadCommerce} from './api';
import MemberValueConfirm from './MemberValueConfirm.vue';

interface Order {
  orderId:string; rows:number[]; products:string[]; userName:string;
  paidAmount:string|null; openingUsed:string|null; orderState:string; paymentState:string; issues:string[];
}
const emit=defineEmits<{denied:[message:string]}>();
const result=ref<{sourceRows:number;orders:Order[]}>(),busy=ref(false),error=ref('');
const source=ref<File>();
const selectedGroup=ref('');
const groups=computed(()=>[...new Set(result.value?.orders.map(o=>o.userName)??[])]);
const groupOrders=computed(()=>result.value?.orders.filter(o=>o.userName===selectedGroup.value)??[]);
let current:AbortController|undefined;
async function run(action:(signal:AbortSignal)=>Promise<void>){
  current?.abort();
  const task=current=new AbortController(); busy.value=true;error.value='';
  try{await action(task.signal);}
  catch(e){
    if(task.signal.aborted)return;
    if(e instanceof CommerceError && (e.status===401 || e.status===403))result.value=undefined;
    if(e instanceof CommerceError && e.status===401)emit('denied',commerceErrorMessage(e));
    else error.value=commerceErrorMessage(e);
  }finally{if(current===task)busy.value=false;}
}
function choose(event:Event){
  const input=event.target as HTMLInputElement,file=input.files?.[0];input.value='';
  current?.abort();result.value=undefined;source.value=undefined;selectedGroup.value='';error.value='';
  if(!file)return;
  if(file.size>1048576){error.value='文件大小上限为 1 MiB';return;}
  const body=new FormData();body.append('file',file);
  void run(async signal=>{
    const preview=await commerceApi<{sourceRows:number;orders:Order[]}>('/imports/member-orders/preview',signal,{},body);
    if(!signal.aborted){
      result.value=preview;source.value=file;
      if(groups.value.length===1)selectedGroup.value=groups.value[0];
    }
  });
}
onBeforeUnmount(()=>current?.abort());
</script>
<template>
  <div class="commerce-upload">
    <button :disabled="busy" @click="run(s=>downloadCommerce('/imports/member-orders/template','会员订单原表.xlsx',{},s))">下载会员订单原表</button>
    <label>会员订单原表<input type="file" accept=".xlsx,.csv" :disabled="busy" @change="choose"></label>
  </div>
  <p v-if="busy" role="status">正在读取原表…</p><p v-if="error" role="alert">{{error}}</p>
  <template v-if="result">
    <p role="status">来源 {{result.sourceRows}} 行，核对组 {{result.orders.length}} 个；未写入订单或余额。</p>
    <div class="table-scroll" role="region" aria-label="会员订单核对" tabindex="0">
      <table><thead><tr><th>来源行</th><th>订单编号</th><th>用户名称</th><th>商品</th><th>实付（元）</th><th>来源累计已省（元）</th><th>订单 / 支付状态</th><th>待核对</th></tr></thead>
        <tbody><tr v-for="o in result.orders" :key="o.rows[0]">
          <td>{{o.rows.join('、')}}</td><td>{{o.orderId||'缺失'}}</td><td>{{o.userName||'缺失'}}</td><td>{{o.products.join('、')}}</td>
          <td>{{o.paidAmount??'待核对'}}</td><td>{{o.openingUsed??'待核对'}}</td><td>{{o.orderState}} / {{o.paymentState}}</td>
          <td>{{o.issues.length?o.issues.join('；'):'待确认客户、会员商品及支付状态'}}</td>
        </tr></tbody>
      </table>
    </div>
    <label v-if="groups.length>1">来源用户组<select v-model="selectedGroup">
      <option value="">请选择要核对的来源用户</option>
      <option v-for="g in groups" :key="g" :value="g" :disabled="!g">{{g||'缺少用户名'}}</option>
    </select></label>
    <MemberValueConfirm v-if="source&&selectedGroup" :key="selectedGroup" :file="source" :orders="groupOrders" @denied="m=>{result=undefined;emit('denied',m)}"/>
  </template>
</template>
