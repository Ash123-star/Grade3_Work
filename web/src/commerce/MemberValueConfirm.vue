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
const override=ref(false),used=ref(''),expires=ref(''),basis=ref('');
const result=ref<{sourceId:string;balance:string;sourceUsed:string;used:string;applied:number;openingCreated:boolean}>();
const external=ref({amount:'',evidenceRef:'',reason:'',businessAt:''}),transaction=ref('');
function cents(value:string){const [whole,fraction='']=value.split('.');return BigInt(whole)*100n+BigInt(fraction.padEnd(2,'0'))}
const canReconcile=computed(()=>result.value&&!result.value.openingCreated&&cents(result.value.sourceUsed)>cents(result.value.used));
const choices=ref(props.orders.map(o=>({orderNo:o.orderId,choice:'',amount:o.products.length===1?o.paidAmount??'':''})));
const snapshotIssues=new Set(['同单会员到期日不一致','会员到期日无法识别','同单会员权益已省金额不一致','会员权益已省金额须为非负金额，最多两位小数']);
const needsDecision=computed(()=>props.orders.some(o=>o.issues.some(i=>snapshotIssues.has(i))));
const blocked=computed(()=>props.orders.some(o=>o.issues.some(i=>i!=='多商品订单须确认会员实付分摊'&&!snapshotIssues.has(i))));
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
  if(!confirmed.value||!customer.value||blocked.value||(needsDecision.value&&!override.value))return;
  void run(async()=>{
    const confirmation={completeHistory:confirmed.value,cutoffNote:note.value,
      ...(override.value?{snapshot:{openingUsed:used.value,expiresOn:expires.value,reason:basis.value}}:{}),orders:choices.value.map(o=>({
      orderNo:o.orderNo,memberProduct:o.choice==='member',memberPaid:o.choice==='member'?o.amount:'0'
    }))};
    const body=new FormData();body.append('file',props.file);
    body.append('confirmation',new Blob([JSON.stringify(confirmation)],{type:'application/json'}));
    result.value=await commerceApi('/member-value/'+encodeURIComponent(customer.value)+'/imports',lifetime.signal,{},body,key({customer:customer.value,confirmation}));
  });
}
function reconcile(){
  const receipt=result.value;
  if(!receipt||!canReconcile.value)return;
  void run(async()=>{
    const body={...external.value,expectedUsed:receipt.used,businessAt:new Date(external.value.businessAt+':00+08:00').toISOString()};
    const path='/member-value/'+encodeURIComponent(customer.value)+'/imports/'+encodeURIComponent(receipt.sourceId)+'/external-use';
    const entry=await commerceApi<{id:string;balance:string;used:string}>(path,lifetime.signal,{},body,key({path,body}));
    result.value={...receipt,used:entry.used,balance:entry.balance};transaction.value=entry.id;
    external.value={amount:'',evidenceRef:'',reason:'',businessAt:''};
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
        <label><input type="checkbox" v-model="override">人工核对客户累计已省与期限</label>
        <template v-if="override">
          <label>核实的累计已省（元）<input v-model="used" required inputmode="decimal" pattern="[0-9]{1,14}(\.[0-9]{1,2})?"></label>
          <label>核实的会员到期日（未知留空）<input type="date" v-model="expires"></label>
          <label>核对依据<textarea v-model.trim="basis" maxlength="500" required/></label>
        </template>
        <p v-if="needsDecision&&!override" role="status">该组累计已省或期限有待核对项。</p>
        <label>数据截止及核对说明<textarea v-model.trim="note" maxlength="500" required/></label>
        <label><input v-model="confirmed" type="checkbox" required>已核对本组全部订单均属于所选客户；首次接入已包含完整会员购买历史及期初累计已省</label>
        <button :disabled="!confirmed||!customer||(needsDecision&&!override)">确认会员权益入账</button>
      </fieldset></form>
    </template>
    <template v-else>
      <p role="status">入账回执 {{result.sourceId}}，新增 {{result.applied}} 笔；余额 {{result.balance}} 元。来源累计已省 {{result.sourceUsed}} 元，本地累计已用 {{result.used}} 元。</p>
      <form v-if="canReconcile" @submit.prevent="reconcile"><fieldset :disabled="busy"><legend>补记未登记的外部消费</legend>
        <label>外部逐笔凭据编号<input required maxlength="120" v-model.trim="external.evidenceRef"></label>
        <label>凭据金额（元）<input required inputmode="decimal" pattern="[0-9]{1,14}(\.[0-9]{1,2})?" v-model="external.amount"></label>
        <label>发生时间（上海）<input required type="datetime-local" v-model="external.businessAt"></label>
        <label>未重复登记的核对依据<textarea required maxlength="500" v-model.trim="external.reason"/></label>
        <button>确认补记外部消费</button>
      </fieldset></form>
      <p v-if="transaction" role="status">已补记，交易编号 {{transaction}}</p>
    </template>
    <p v-if="error" role="alert">{{error}}</p>
  </section>
</template>
