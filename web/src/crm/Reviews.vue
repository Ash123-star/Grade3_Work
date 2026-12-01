<script setup lang="ts">
import {computed,ref,onMounted} from 'vue';import {useCrm,type Row} from './api';import {labels,show} from './contract';
const p=defineProps<{customer?:string}>(),{call,run,busy,error,scope}=useCrm(),queue=ref(scope.user.role==='FOUNDER'?'all':'assigned'),rows=ref<Row[]>([]),detail=ref<Row>(),reason=ref(''),cursor=ref(0),total=ref(0);
const changes=computed(()=>Object.entries(detail.value?.candidate?.changes??{}));
const states:Record<string,string>={PENDING:'待审核',APPROVED:'已通过',REJECTED:'已驳回',SUPERSEDED:'已撤回或作废'};
async function load(offset=0){detail.value=undefined;rows.value=[];cursor.value=offset;
 if(p.customer){rows.value=await call<Row[]>(`/customers/${encodeURIComponent(p.customer)}/change-requests`);total.value=rows.value.length}
 else{const r=await call(`/reviews?customerQueue=${queue.value}&cursor=${offset}&limit=20`);rows.value=r.items;total.value=r.total}}
onMounted(()=>run(()=>load()));
function open(id:string){void run(async()=>{reason.value='';detail.value=await call('/reviews/'+encodeURIComponent(id))})}
function decide(approve:boolean|null){void run(async()=>{const r=detail.value!;if(approve===false&&!reason.value.trim())throw new Error('驳回须填写原因');
 await call('/reviews/'+encodeURIComponent(r.id)+(approve===null?'/withdraw-customer':'/decision'),approve===null?{}:{approve,expectedVersion:r.expected_version,reason:reason.value.trim()});await load(cursor.value)})}
</script>
<template><h2>客户修改审核</h2><label v-if="!customer">审核队列<select v-model="queue" :disabled="busy" @change="run(()=>load())"><option value="assigned">待我审核</option><option value="mine">我发起的</option><option v-if="scope.user.role==='FOUNDER'" value="all">全公司客户申请</option></select></label>
<p v-if="error" role="alert">{{error}}</p><p v-if="!rows.length&&!busy">暂无修改申请</p><ul class="crm-list"><li v-for="r in rows" :key="r.id"><button :disabled="busy" @click="open(r.id)">{{r.applicant_name}} · {{r.reason}} · {{states[r.status]||r.status}}</button></li></ul><nav v-if="!customer"><button v-if="cursor" @click="run(()=>load(cursor-20))">上一页</button><button v-if="cursor+20<total" @click="run(()=>load(cursor+20))">下一页</button></nav>
<section v-if="detail"><h3>{{detail.display_references?.customers?.[detail.target_id]||'客户 #'+detail.target_id}}</h3><p>修改理由：{{detail.reason}}</p><table><thead><tr><th>字段</th><th>修改前</th><th>修改后</th></tr></thead><tbody><tr v-for="[field,value] in changes" :key="field"><th>{{labels[field]||field}}</th><td><del>{{show(field,detail.before_value?.changes?.[field])}}</del></td><td><ins>{{show(field,value)}}</ins></td></tr></tbody></table><ol><li v-for="s in detail.steps">{{s.reviewer_name}} · {{states[s.state]||s.state}} {{s.reason}} {{s.decided_at}}</li></ol>
<div v-if="detail.status==='PENDING'&&detail.applicant_id===scope.user.id"><button :disabled="busy" @click="decide(null)">撤回申请</button></div><div v-else-if="detail.status==='PENDING'&&detail.reviewer_id===scope.user.id"><label>审核意见<textarea v-model.trim="reason"/></label><button :disabled="busy" @click="decide(false)">驳回</button><button :disabled="busy" @click="decide(true)">通过并更新客户</button></div></section></template>
