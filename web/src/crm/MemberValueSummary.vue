<script setup lang="ts">
import {ref,watch} from 'vue';
import {useCrm,RequestError,type Row} from './api';
import {show} from './contract';
import DetailDrawer from '../shared/DetailDrawer.vue';
const props=defineProps<{customer:string;data:Row}>(),emit=defineEmits<{lost:[]}>();
const {call,run,busy,error,alive}=useCrm();
const open=ref(false),rows=ref<Row[]>([]),cursor=ref(0),more=ref(false);
const kinds:Record<string,string>={CREDIT:'会员实付入账',OPENING_USED:'期初已兑现权益',DEBIT:'权益兑现',REVERSAL:'权益兑现冲正'};
// Keep decimal strings exact, including values above Number.MAX_SAFE_INTEGER.
function money(value:unknown){
 if(typeof value!=='string'||! /^-?\d+(?:\.\d{1,4})?$/.test(value))return '未提供';
 const [integer,fraction='']=value.split('.');return integer.replace(/\B(?=(\d{3})+(?!\d))/g,',')+'.'+fraction.padEnd(2,'0')+' 元';
}
async function load(offset=0){
 rows.value=[];more.value=false;
 try{const result=await call<Row[]>('/commerce/member-value/'+encodeURIComponent(props.customer)+'/entries?cursor='+offset+'&limit=20');
  if(!alive()||!open.value||props.data.canReadMemberHistory!==true)return;
  rows.value=result;cursor.value=offset;more.value=result.length===20;
 }catch(e){if(e instanceof RequestError&&[401,403,404].includes(e.status)){open.value=false;rows.value=[];emit('lost');}throw e;}
}
watch(()=>props.data,()=>{rows.value=[];open.value=false;});
function history(){open.value=true;cursor.value=0;void run(()=>load());}
</script>
<template><section v-if="data.memberValueEnabled" class="member-money" aria-label="会员金额">
<header><h2>会员消费与权益兑现</h2><button v-if="data.canReadMemberHistory===true" type="button" @click="history">查看权益流水</button></header>
<dl v-if="data.memberValue"><div><dt>累计确认会员实付</dt><dd>{{money(data.memberValue.total)}}</dd></div><div><dt>累计已兑现权益金额</dt><dd>{{money(data.memberValue.used)}}</dd></div><div><dt>剩余可消费金额</dt><dd>{{money(data.memberValue.balance)}}</dd></div></dl>
<p v-else>暂无可展示的金额，请确认会员金额已建账且已获得查看授权。</p>
<p class="money-note">仅统计已确认的会员金额；权益兑现不代表现金退款。<span v-if="data.memberValue?.expiresOn"> 有效期至 {{data.memberValue.expiresOn}}。</span></p>
<DetailDrawer v-if="open&&data.canReadMemberHistory===true" title="会员权益流水" @close="open=false;rows=[]">
<p v-if="error" role="alert">{{error}} <button :disabled="busy" @click="run(()=>load(cursor))">重试</button></p><p v-if="busy" role="status">正在读取流水…</p>
<p v-else-if="!error&&!rows.length">暂无流水</p><ol class="money-entries"><li v-for="r in rows" :key="r.id"><h3>{{kinds[r.kind]??'权益变动'}} · {{money(r.amount)}}</h3><p>{{show('createdAt',r.businessAt)}} · {{r.actorName}}</p><p v-if="r.detail?.content">{{r.detail.content}}</p><p v-if="r.detail?.reason">{{r.detail.reason}}</p><p v-if="data.memberValue&&r.balanceAfter!==undefined">变动后余额：{{money(r.balanceAfter)}}</p></li></ol>
<button v-if="cursor" :disabled="busy" @click="run(()=>load(Math.max(0,cursor-20)))">上一页流水</button><button v-if="more" :disabled="busy" @click="run(()=>load(cursor+20))">下一页流水</button>
</DetailDrawer></section></template>
<style scoped>
.member-money{padding:20px 30px;border-bottom:1px solid #e0e6e1;background:#f7faf8}header{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}h2{font-size:17px;margin:0}dl{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}dt{color:#607569;font-size:13px}dd{font-size:21px;font-weight:600;margin:6px 0;overflow-wrap:anywhere}.money-note{font-size:12px;color:#607569}.money-entries{padding-left:20px}.money-entries li{border-bottom:1px solid #dce5de;padding:12px 0}.money-entries h3{font-size:16px}@media(max-width:600px){.member-money{padding:16px}dl{grid-template-columns:1fr}dd{font-size:19px}}
</style>
