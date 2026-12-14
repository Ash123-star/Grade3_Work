<script setup lang="ts">
import {onBeforeUnmount,ref,watch} from 'vue';
import {Search,Close,Plus} from '@element-plus/icons-vue';
import {commerceApi,CommerceError,commerceErrorMessage,money} from './api';
import {commandKey,type Row} from '../crm/api';
const emit=defineEmits<{denied:[string]}>();
const props=defineProps<{revision:number}>();
const base='/member-value-audit/accounts',life=new AbortController();
const term=ref(''),options=ref<Row[]>([]),opened=ref(false),index=ref(0),loading=ref(false);
const detail=ref<Row>(),error=ref(''),saving=ref(false),success=ref(false),cursor=ref(0);
const localTime=()=>new Date(Date.now()+8*3600000).toISOString().slice(0,16);
const empty=()=>({title:'',amount:'',businessAt:localTime(),note:''});
const form=ref(empty());
let lookup:AbortController|undefined,read:AbortController|undefined,timer:number,makeKey=commandKey();
function fail(e:unknown) {
  if(e instanceof CommerceError&&[401,403].includes(e.status))emit('denied',e.message);
  else error.value=commerceErrorMessage(e);
}
function dismiss(){opened.value=false;lookup?.abort();clearTimeout(timer)}
function blur(event:FocusEvent){
  if(!(event.currentTarget as HTMLElement).contains(event.relatedTarget as Node|null))dismiss();
}
function editTerm(){
  read?.abort();loading.value=false;detail.value=undefined;success.value=false;
  search();
}
function search(){
  dismiss();options.value=[];index.value=0;error.value='';
  const search=term.value.trim();
  if(!search)return;
  const task=lookup=new AbortController();
  timer=window.setTimeout(async()=>{
    try {
      const page=await commerceApi<{items:Row[]}>(base,task.signal,{search,limit:'8'});
      if(!task.signal.aborted){options.value=page.items;opened.value=true}
    }catch(e){if(!task.signal.aborted)fail(e)}
  },240);
}
function move(step:number){
  if(!opened.value||!options.value.length)return;
  index.value=(index.value+step+options.value.length)%options.value.length;
  document.getElementById('member-'+index.value)?.scrollIntoView({block:'nearest'});
}
function clear(){dismiss();read?.abort();detail.value=undefined;error.value='';term.value='';success.value=false;loading.value=false}
async function choose(customer?:Row){
  if(!customer||saving.value)return;
  clear();term.value=customer.customerName;form.value=empty();makeKey=commandKey();
  await load(customer.customerId,0);
}
async function load(id:string,start:number){
  read?.abort();const task=read=new AbortController();loading.value=true;error.value='';
  try{
    const data=await commerceApi<Row>(`${base}/${encodeURIComponent(id)}/detail`,task.signal,{cursor:String(start),limit:'50'});
    if(!task.signal.aborted){detail.value=data;cursor.value=start}
  }catch(e){if(!task.signal.aborted)fail(e)}
  finally{if(read===task)loading.value=false}
}
async function save(){
  if(!detail.value||saving.value||loading.value)return;
  success.value=false;error.value='';
  if(!/^\d{1,8}(\.\d{1,2})?$/.test(form.value.amount)||Number(form.value.amount)<=0){error.value='金额应大于 0，最多两位小数，最高 99,999,999.99 元';return}
  saving.value=true;
  const id=detail.value.customer.customerId,body={...form.value,businessAt:form.value.businessAt+':00+08:00'};
  try{
    const data=await commerceApi<Row>(`${base}/${encodeURIComponent(id)}/activities`,life.signal,{},body,makeKey({id,body}));
    life.signal.throwIfAborted();
    detail.value.ledger=data.ledger;form.value=empty();makeKey=commandKey();success.value=true;
    await load(id,0);
  }catch(e){if(!life.signal.aborted)fail(e)}
  finally{saving.value=false}
}
watch(()=>props.revision,()=>{
  dismiss();
  if(detail.value&&!saving.value)void load(detail.value.customer.customerId,0);
});
const amount=ref('');let frame=0;
watch(()=>detail.value?.ledger.remaining,(current,last)=>{
  cancelAnimationFrame(frame);
  if(current==null||last==null||matchMedia('(prefers-reduced-motion: reduce)').matches){amount.value=current;return}
  const start=performance.now();
  function tick(now:number){
    const t=Math.min(1,(now-start)/650);
    amount.value=t===1?current:(Number(current)+(Number(last)-Number(current))*(1-t)**3).toFixed(2);
    if(t<1)frame=requestAnimationFrame(tick);
  }
  frame=requestAnimationFrame(tick);
});
onBeforeUnmount(()=>{dismiss();read?.abort();life.abort();cancelAnimationFrame(frame)});
</script>
<template>
  <div class="finder" :class="{compact:detail}" @focusout="blur">
    <Search/>
    <input v-model="term" type="text" maxlength="100" autocomplete="off" role="combobox" aria-autocomplete="list"
      aria-label="搜索会员姓名、编号或手机号" placeholder="搜索会员姓名、编号或手机号" :disabled="saving" aria-controls="member-list"
      :aria-expanded="opened" :aria-activedescendant="opened&&options.length?'member-'+index:undefined"
      @focus="search" @input="editTerm" @keydown.down.prevent="move(1)" @keydown.up.prevent="move(-1)"
      @keydown.enter.prevent="!$event.isComposing&&opened&&choose(options[index])" @keydown.esc="dismiss">
    <button v-if="term||detail" :disabled="saving" aria-label="清空搜索" title="清空搜索" @click="clear"><Close/></button>
    <div v-if="opened" id="member-list" role="listbox">
      <p v-if="!options.length">没有匹配的会员</p>
      <button v-for="(c,i) in options" :key="c.customerId" :id="'member-'+i" role="option" :aria-selected="i===index"
        @pointerdown.prevent @click="choose(c)">
        <span><b>{{c.customerName}}</b><small>{{[c.externalMemberId||c.customerId,c.phone].filter(Boolean).join(' · ')}}</small></span>
        <span>{{!c.hasLedger?'尚未建账':c.fullyReturned?'已全部返还':money(c.remaining)}}</span>
      </button>
    </div>
  </div>
  <p v-if="error" role="alert" class="alert error">{{error}}</p>
  <p v-if="loading&&!detail" role="status">正在查询…</p>
  <div v-if="detail" class="split">
    <div>
      <section class="panel quota">
        <h2>{{detail.customer.customerName}}</h2>
        <small>{{[detail.customer.externalMemberId||detail.customer.customerId,detail.customer.phone].filter(Boolean).join(' · ')}}</small>
        <template v-if="detail.ledger.hasLedger">
          <p>未返还金额</p><strong>{{detail.ledger.fullyReturned?'已全部返还':money(amount)}}</strong>
          <small v-if="Number(detail.ledger.exceeded)>0">超额返还 {{money(detail.ledger.exceeded)}}</small>
          <div class="meter"><i :style="{width:detail.ledger.progressPercent+'%'}"/></div>
          <div class="line"><span>累计已返还<br>{{money(detail.ledger.returned)}}</span><span>总额度 · {{detail.ledger.orderCount}} 单<br>{{money(detail.ledger.quota)}}</span></div>
        </template>
        <p v-else>尚未建账，暂无有效会员订单</p>
      </section>
      <form v-if="detail.ledger.hasLedger" class="panel" @submit.prevent="save">
        <h2>追加反馈活动</h2>
        <label>活动名称<input v-model.trim="form.title" maxlength="200" required></label>
        <label>金额（元）<input v-model.trim="form.amount" inputmode="decimal" placeholder="0.00" required></label>
        <label>活动时间（北京时间）<input v-model="form.businessAt" type="datetime-local" required></label>
        <label>备注<textarea v-model.trim="form.note" rows="2" maxlength="500" placeholder="选填"/></label>
        <p v-if="success" class="alert success" role="status">活动已追加</p>
        <button class="primary wide" :disabled="saving||loading||!form.title"><Plus/>追加活动</button>
      </form>
    </div>
    <section class="panel">
      <div class="line"><h2>反馈活动明细</h2><small>共 {{detail.totalActivities}} 笔</small></div>
      <p v-if="!detail.activities.length" class="empty-state">暂无反馈活动</p>
      <article v-for="a in detail.activities" :key="a.id" class="record" :class="{reversed:a.reversed}">
        <div class="line"><b>{{a.title}}</b><b>{{a.reversed?'已冲正 · ':''}}{{money(a.amount)}}</b></div>
        <p v-if="a.note">{{a.note}}</p>
        <small>{{new Date(a.businessAt).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'})}} · {{a.actorName}}</small>
      </article>
      <nav v-if="cursor||detail.nextCursor!=null" class="pagination">
        <button :disabled="!cursor||loading||saving" @click="load(detail.customer.customerId,cursor-50)">上一页</button>
        <button :disabled="detail.nextCursor==null||loading||saving" @click="load(detail.customer.customerId,detail.nextCursor)">下一页</button>
      </nav>
    </section>
  </div>
</template>
<style scoped>
.finder{display:flex;align-items:center;gap:8px;position:relative;z-index:2;margin:120px auto 20px;max-width:620px;background:#fff;padding:6px 12px 6px 20px;border:2px solid transparent;border-radius:var(--radius-search);box-shadow:var(--shadow-card);transition:margin 340ms var(--ease-spring),max-width 340ms var(--ease-spring)}
.finder.compact{margin-top:24px;max-width:490px}
.finder:focus-within{background:linear-gradient(#fff,#fff) padding-box,var(--gemini-accent) border-box}
.finder input,.finder input:focus,.finder button{border:0;box-shadow:none;outline:0}
.finder input:not([type=checkbox]){font-size:16px;padding-inline:0}
.finder [role=listbox]{position:absolute;inset:calc(100% + 8px) 0 auto;padding:6px;background:white;box-shadow:var(--shadow-float);border-radius:14px;max-height:42vh;overflow:auto}
.finder [role=option]{width:100%;justify-content:space-between;text-align:left;padding:12px}
.finder [aria-selected=true]{background:var(--status-success-bg)}
.finder p{margin:12px}
.quota.panel{background:var(--brand-dark-card);color:white;margin-bottom:20px;padding:24px}
.quota p{margin:28px 0 4px}.quota strong{font-size:32px;line-height:1.3}.quota small{color:#bce2d2}.quota .meter{background:#ffffff30}.quota .meter i{background:linear-gradient(125deg,#62c8a4,#63dccc,#a7b4ff)}
.reversed{color:#76827e;text-decoration:line-through}
@media(max-width:600px){.finder{padding:5px 8px;gap:4px}.finder input:not([type=checkbox]){font-size:14px}.finder button{padding:6px}}
</style>
