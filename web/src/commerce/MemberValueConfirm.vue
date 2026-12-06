<script setup lang="ts">
import {computed,onBeforeUnmount,ref} from 'vue';
import {commandKey,request,RequestError} from '../crm/api';
import {commerceApi,CommerceError,commerceErrorMessage} from './api';
const props=defineProps<{file:File;orders:{orderId:string;products:string[];paidAmount:string|null;issues:string[]}[]}>();
const emit=defineEmits<{denied:[message:string]}>();
const lifetime=new AbortController(),key=commandKey();
onBeforeUnmount(()=>lifetime.abort());
const search=ref(''),customers=ref<{id:string;name:string}[]>([]),customer=ref(''),note=ref('');
const confirmed=ref(false),busy=ref(false),error=ref(''),opened=ref(false);
const result=ref<{sourceId:string;balance:string;sourceUsed:string;used:string;applied:number}>();
const choices=ref(props.orders.map(o=>({orderNo:o.orderId,choice:'',amount:o.products.length===1?o.paidAmount??'':''})));
const blocked=computed(()=>props.orders.some(o=>o.issues.some(i=>i!=='多商品订单须确认会员实付分摊')));
async function run(fn:()=>Promise<void>){
  if(busy.value)return;
  busy.value=true;error.value='';
  try{await fn()}catch(e){
    if(lifetime.signal.aborted)return;
    if((e instanceof CommerceError||e instanceof RequestError)&&(e.status===401||e.status===403)){
      customers.value=[];customer.value='';result.value=undefined;opened.value=false;
      emit('denied','当前账号不再有权确认会员额度');return;
    }
    error.value=commerceErrorMessage(e);
  }finally{busy.value=false}
}
function find(){
  customer.value='';customers.value=[];
  void run(async()=>{
    const data=await request<{items:{id:string;name:string}[]}>('/customers/discovery?limit=50&search='+encodeURIComponent(search.value),
      sessionStorage.getItem('workpanel-token'),lifetime.signal);
    customers.value=data.items;
  });
}
function save(){
  if(!confirmed.value||!customer.value||blocked.value)return;
  void run(async()=>{
    const confirmation={completeHistory:confirmed.value,cutoffNote:note.value,orders:choices.value.map(o=>({
      orderNo:o.orderNo,memberProduct:o.choice==='member',memberPaid:o.choice==='member'?o.amount:'0'
    }))};
    const body=new FormData();body.append('file',props.file);
    body.append('confirmation',new Blob([JSON.stringify(confirmation)],{type:'application/json'}));
    result.value=await commerceApi('/member-value/'+encodeURIComponent(customer.value)+'/imports',lifetime.signal,{},body,key({customer:customer.value,confirmation}));
  });
}
</script>
<template>
  <button v-if="!opened" :disabled="blocked" @click="opened=true">核对客户并入账</button>
  <section v-else aria-label="会员入账确认">
    <template v-if="!result">
      <form @submit.prevent="find"><label>客户名称<input v-model.trim="search" maxlength="100" required></label><button :disabled="busy">查找客户</button></form>
      <form @submit.prevent="save"><fieldset :disabled="busy"><legend>确认来源与归属</legend>
        <label>目标客户<select v-model="customer" required><option value="">请选择</option><option v-for="c in customers" :key="c.id" :value="c.id">{{c.name}} · {{c.id}}</option></select></label>
        <div v-for="(o,i) in choices" :key="o.orderNo">
          <label>{{o.orderNo}} · {{props.orders[i].products.join('、')}}<select v-model="o.choice" required><option value="">请选择</option><option value="member">有效会员购买</option><option value="exclude">非会员或非有效支付</option></select></label>
          <label v-if="o.choice==='member'">会员实付（元）<input v-model="o.amount" required inputmode="decimal" pattern="[0-9]{1,14}(\.[0-9]{1,2})?"></label>
        </div>
        <label>数据截止及核对说明<textarea v-model.trim="note" maxlength="500" required/></label>
        <label><input v-model="confirmed" type="checkbox" required>已核对本表均属于所选客户；首次接入已包含完整会员购买历史及期初累计已省</label>
        <button :disabled="!confirmed||!customer">确认会员权益入账</button>
      </fieldset></form>
    </template>
    <p v-else role="status">入账回执 {{result.sourceId}}，新增 {{result.applied}} 笔；余额 {{result.balance}} 元。来源累计已省 {{result.sourceUsed}} 元，本地累计已用 {{result.used}} 元。</p>
    <p v-if="error" role="alert">{{error}}</p>
  </section>
</template>
