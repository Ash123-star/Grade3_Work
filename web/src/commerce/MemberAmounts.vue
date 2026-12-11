<script setup lang="ts">
import {onMounted,onBeforeUnmount,ref} from 'vue';
import {commerceApi,CommerceError,commerceErrorMessage} from './api';
import type {Page} from './api';
interface Account {customerId:string;customerName:string;externalMemberId:string|null;hasLedger:boolean;total:string|null;used:string|null;balance:string|null;expiresOn:string|null}
const emit=defineEmits<{denied:[message:string]}>();
const search=ref(''),applied=ref(''),cursor=ref(0),page=ref<Page<Account>|null>(null),busy=ref(false),error=ref('');
const limit=20;let task:AbortController|undefined;
function money(value:string|null){
 if(value==null||!/^\d+(\.\d+)?$/.test(value))return '—';
 const [whole,fraction='']=value.split('.');return whole.replace(/\B(?=(\d{3})+(?!\d))/g,',')+'.'+fraction.padEnd(2,'0');
}
async function load(offset=0){
 task?.abort();const current=new AbortController();task=current;cursor.value=offset;busy.value=true;error.value='';page.value=null;
 try{const result=await commerceApi<Page<Account>>('/member-value-audit/accounts',current.signal,{search:applied.value,cursor:String(offset),limit:String(limit)});if(!current.signal.aborted)page.value=result;}
 catch(e){if(!current.signal.aborted){page.value=null;error.value=commerceErrorMessage(e);if(e instanceof CommerceError&&e.status===401)emit('denied',error.value)}}
 finally{if(task===current)busy.value=false}
}
function submit(){applied.value=search.value.trim();void load(0)}
onMounted(()=>void load());onBeforeUnmount(()=>task?.abort());
</script>
<template>
<section class="data-panel commerce-panel member-amounts" aria-label="会员客户金额" :aria-busy="busy">
 <form class="commerce-filters" @submit.prevent="submit"><label>搜索会员客户<input v-model="search" type="search" maxlength="100" placeholder="客户姓名、会员编号或客户编号"></label><button class="primary" :disabled="busy">查询金额</button></form>
 <div class="amounts-intro"><p>按客户核对购卡实付与权益兑现余额</p><p class="muted">金额单位：元。返还指权益兑现，不是现金退款；待返还金额为剩余可兑现余额。</p></div>
 <p v-if="busy" role="status" class="commerce-feedback">正在读取会员金额…</p>
 <div v-if="error" class="alert error commerce-feedback"><p role="alert">{{error}}</p><button @click="load(cursor)">重试</button></div>
 <template v-if="page">
 <p class="amounts-count">共 {{page.total}} 位会员客户</p>
 <p v-if="!page.items.length" class="empty-state commerce-empty">没有符合条件的会员客户。</p>
 <div v-else class="table-scroll commerce-table" tabindex="0" role="region" aria-label="会员金额列表">
 <table><thead><tr><th scope="col">会员客户</th><th scope="col">购卡金额</th><th scope="col">已返还金额</th><th scope="col">待返还金额</th><th scope="col">账本状态</th></tr></thead>
 <tbody><tr v-for="row in page.items" :key="row.customerId">
 <th scope="row" data-label="会员客户"><RouterLink :to="'/crm/customers/'+encodeURIComponent(row.customerId)">{{row.customerName}}</RouterLink><small v-if="row.externalMemberId" class="member-reference">{{row.externalMemberId}}</small></th>
 <td data-label="购卡金额" class="member-amount">{{money(row.total)}}</td><td data-label="已返还金额" class="member-amount">{{money(row.used)}}</td><td data-label="待返还金额" class="member-amount member-balance">{{money(row.balance)}}</td>
 <td data-label="账本状态"><span class="badge" :class="{inactive:!row.hasLedger}">{{row.hasLedger?'已建账':'未建账'}}</span></td>
 </tr></tbody></table></div>
 <nav v-if="page.total>limit" class="pagination" aria-label="会员金额分页"><span>第 {{Math.floor(cursor/limit)+1}} 页</span><div><button :disabled="busy||cursor===0" @click="load(Math.max(0,cursor-limit))">上一页</button><button :disabled="busy||!page.nextCursor" @click="page.nextCursor&&load(Number(page.nextCursor))">下一页</button></div></nav>
 <p class="muted amounts-note">未建账的会员暂不显示金额。仅统计已明确关联客户的会员，未关联的来源记录不计入会员客户。</p>
 </template>
</section>
</template>
<style scoped>
.amounts-intro,.amounts-count,.amounts-note{padding:0 24px}.amounts-intro{padding-top:6px}.amounts-intro p{margin:8px 0}.amounts-count{font-size:13px;color:#607569}.member-reference{display:block;margin-top:6px;font-weight:400;color:#718078;overflow-wrap:anywhere}.member-amount{font-variant-numeric:tabular-nums;font-weight:600;overflow-wrap:anywhere}.member-balance{color:#176651}.amounts-note{font-size:12px;margin:20px 0}.member-amounts .commerce-filters{grid-template-columns:minmax(220px,460px) auto;justify-content:start;align-items:end}.member-amounts th a{overflow-wrap:anywhere}@media(max-width:650px){.member-amounts .commerce-filters{grid-template-columns:minmax(0,1fr) auto}.amounts-intro,.amounts-count,.amounts-note{padding-inline:16px}}@media(max-width:400px){.member-amounts .commerce-table tr{grid-template-columns:1fr}}
</style>
