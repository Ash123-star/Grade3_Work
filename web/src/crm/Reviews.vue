<script setup lang="ts">
import {computed,ref,onMounted} from 'vue';import {commandKey,useCrm,type Row} from './api';import {labels,show} from './contract';
import FollowupReview from './FollowupReview.vue';
import {DocumentChecked,ArrowRight} from '@element-plus/icons-vue';
import {resourceName} from './shareScope';
const p=defineProps<{customer?:string}>(),{call,run,busy,error,scope}=useCrm(),queue=ref(scope.user.role==='FOUNDER'?'all':scope.user.role==='ADMIN'?'mine':'assigned'),rows=ref<Row[]>([]),detail=ref<Row>(),reason=ref(''),cursor=ref(0),total=ref(0);
const changes=computed(()=>Object.entries(detail.value?.candidate?.changes??{}));
const access=computed(()=>detail.value?.kind==='CUSTOMER_ACCESS');
const actionKey=commandKey();
const states:Record<string,string>={PENDING:'待审核',APPROVED:'已通过',REJECTED:'已驳回',SUPERSEDED:'已撤回或作废'};
async function load(offset=0){detail.value=undefined;rows.value=[];cursor.value=offset;
 if(p.customer){rows.value=await call<Row[]>(`/customers/${encodeURIComponent(p.customer)}/change-requests`);total.value=rows.value.length}
 else{const r=await call(`/reviews?customerQueue=${queue.value}&cursor=${offset}&limit=20`);rows.value=r.items;total.value=r.total}}
onMounted(()=>run(()=>load()));
function open(id:string){void run(async()=>{detail.value=undefined;reason.value='';detail.value=await call('/reviews/'+encodeURIComponent(id))})}
function decide(approve:boolean|null){void run(async()=>{const r=detail.value!;if(approve===false&&!reason.value.trim())throw new Error('驳回须填写原因');
 const body=approve===null?{}:{approve,expectedVersion:r.expected_version,reason:reason.value.trim()};
 await call('/reviews/'+encodeURIComponent(r.id)+(approve===null?'/withdraw-customer':'/decision'),body,'POST',actionKey([r.id,body]));await load(cursor.value)})}
</script>
<template><div class="customer-reviews">
  <div class="review-heading"><h2>{{queue==='mine'?'我发起的客户申请':'客户申请审核'}}</h2>
    <label v-if="!customer">审核队列<select v-model="queue" :disabled="busy" @change="run(()=>load())">
      <option value="assigned">待我审核</option><option value="mine">我发起的</option><option v-if="scope.user.role==='FOUNDER'" value="all">全公司客户申请</option>
    </select></label>
  </div>
  <p v-if="error" role="alert">{{error}}</p><p v-if="busy" role="status" class="review-loading">正在读取申请…</p>
  <p v-if="!rows.length&&!busy" class="review-empty">暂无申请</p>
  <div v-if="rows.length" class="review-layout"><div><ul class="review-list"><li v-for="r in rows" :key="r.id">
    <button class="review-request" :aria-pressed="detail?.id===r.id" :disabled="busy" @click="open(r.id)">
      <span class="review-request-top"><strong>{{r.applicant_name}}</strong><span class="review-state" :class="'state-'+r.status">{{states[r.status]||r.status}}</span></span>
      <span class="review-request-reason">{{r.reason}}</span><span class="review-request-bottom">{{r.kind==='CUSTOMER_FOLLOWUP'?r.title||'客户跟进审核':r.kind==='CUSTOMER_ACCESS'?'读取权限申请':'资料修改申请'}}<ArrowRight aria-hidden="true"/></span>
    </button>
  </li></ul><nav v-if="!customer" class="review-pagination"><button v-if="cursor" @click="run(()=>load(cursor-20))">上一页</button><button v-if="cursor+20<total" @click="run(()=>load(cursor+20))">下一页</button></nav></div>
  <section v-if="detail" class="review-detail-panel"><div class="review-detail-heading">
    <h3>{{detail.candidate?.title||detail.display_references?.customers?.[detail.target_id]||'客户 #'+detail.target_id}}</h3><span class="review-state" :class="'state-'+detail.status">{{states[detail.status]||detail.status}}</span></div>
    <div class="review-reason"><span>申请理由</span><p>{{detail.reason}}</p></div>
    <dl v-if="access"><dt>申请范围（只读）</dt><dd>{{(detail.candidate?.requestedResources||[]).map(resourceName).join('、')}}</dd>
      <dt>结束时间（上海时间）</dt><dd>{{detail.candidate?.endsAt?new Date(detail.candidate.endsAt).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'}):'长期'}}</dd></dl>
    <FollowupReview v-else-if="detail.kind==='CUSTOMER_FOLLOWUP'" :detail="detail" :token="scope.token" @denied="scope.denied"/>
    <div v-else class="review-table"><table><thead><tr><th>字段</th><th>修改前</th><th>修改后</th></tr></thead><tbody><tr v-for="[field,value] in changes" :key="field">
      <th>{{labels[field]||field}}</th><td><del>{{show(field,detail.before_value?.changes?.[field])}}</del></td><td><ins>{{show(field,value)}}</ins></td>
    </tr></tbody></table></div>
    <h4>审核进度</h4><ol class="review-steps"><li v-for="s in detail.steps" :key="s.id"><div><strong>{{s.reviewer_name}}</strong><span class="review-state" :class="'state-'+s.state">{{states[s.state]||s.state}}</span></div><p v-if="s.reason">{{s.reason}}</p><time v-if="s.decided_at">{{show('createdAt',s.decided_at)}}</time></li></ol>
    <div v-if="detail.status==='PENDING'&&detail.applicant_id===scope.user.id" class="review-actions"><button :disabled="busy" @click="decide(null)">撤回申请</button></div>
    <div v-else-if="detail.status==='PENDING'&&detail.reviewer_id===scope.user.id" class="review-actions"><label>审核意见<textarea v-model.trim="reason"/></label>
      <button :disabled="busy" @click="decide(false)">驳回</button><button class="crm-button-primary" :disabled="busy" @click="decide(true)">{{access?'批准读取':detail.kind==='CUSTOMER_FOLLOWUP'?'通过并记录跟进':'通过并更新客户'}}</button></div>
  </section><div v-else class="review-placeholder"><DocumentChecked aria-hidden="true"/><h3>查看申请详情</h3></div></div></div></template>
<style scoped>
.customer-reviews{min-width:0}.review-heading{display:flex;justify-content:space-between;align-items:center;gap:20px;margin-bottom:24px}.review-heading h2{font-size:19px}.review-heading p{font-size:13px;color:#718079;margin-top:6px}.review-heading label{margin:0;min-width:200px}
.review-layout{display:grid;grid-template-columns:330px minmax(0,1fr);gap:24px;align-items:start}.review-list{list-style:none;margin:0;padding:0;display:grid;gap:12px}.review-list li{min-width:0}.review-list .review-request{display:block;width:100%;text-align:left;padding:18px;background:#fff;border:1px solid #e2e8e5;border-radius:10px;font-weight:400;color:#35443d}.review-list .review-request:hover{border-color:#a8c5b7;background:#fafcfb}.review-list .review-request[aria-pressed=true]{border-color:#28775f;box-shadow:inset 3px 0 #28775f;background:#f3f9f6}.review-request-top{display:flex;gap:12px;justify-content:space-between;align-items:center}.review-request-top strong{font-size:14px}.review-state{display:inline-flex;align-items:center;white-space:nowrap;font-size:11px;line-height:1.7;padding:2px 8px;background:#eef1f0;color:#6b7770;border-radius:5px;font-weight:500}.state-PENDING{background:#fff3da;color:#936624}.state-APPROVED{background:#e7f3ec;color:#277451}.state-REJECTED{background:#fbeceb;color:#a14b47}.review-request-reason{display:block;font-size:13px;line-height:1.8;margin:10px 0;color:#64726b;overflow-wrap:anywhere}.review-request-bottom{display:flex;gap:6px;align-items:center;color:#28775f;font-size:12px}.review-request-bottom svg{width:13px;height:13px}.review-pagination{display:flex;gap:8px;margin-top:16px}
.review-detail-panel,.review-placeholder{background:white;border:1px solid #e2e8e5;border-radius:12px;padding:24px;min-width:0}.review-detail-heading{display:flex;align-items:center;justify-content:space-between;gap:16px}.review-detail-heading h3{font-size:18px;line-height:1.6}.review-reason{margin-block:20px;padding:16px;background:#f6f8f7;border-radius:8px}.review-reason>span{font-size:12px;color:#79857e}.review-reason p{margin-top:7px;font-size:14px;line-height:1.8}.review-table{overflow-x:auto}.review-table table{white-space:normal;table-layout:fixed}.review-table th,.review-table td{padding:12px;font-size:13px;line-height:1.8;vertical-align:top}.review-table th:first-child{width:22%}.review-detail-panel h4{font-size:14px;margin:24px 0 16px}.review-steps{list-style:none;margin:0;padding:0 0 0 12px;border-left:1px solid #dfe6e1}.review-steps li{padding:0 0 20px 15px;position:relative}.review-steps li:before{content:'';width:7px;height:7px;background:#70a28a;border:3px solid #f3f8f5;border-radius:50%;position:absolute;left:-19px;top:4px}.review-steps li>div{display:flex;gap:10px;align-items:center;font-size:13px}.review-steps p,.review-steps time{display:block;font-size:12px;color:#718078;margin-top:7px}.review-actions{border-top:1px solid #e8ede9;padding-top:18px;display:flex;flex-wrap:wrap;gap:10px}.review-actions label{flex-basis:100%;margin:0 0 8px}.review-placeholder{text-align:center;padding:90px 24px;color:#829087}.review-placeholder>svg{width:46px;height:46px;color:#a4b8ac;margin-bottom:18px}.review-placeholder h3{font-size:17px;color:#52665a;margin:0 0 8px}.review-placeholder p{font-size:13px}.review-empty{padding:48px 24px;text-align:center;color:#7c8a82;background:white;border:1px dashed #dbe3de;border-radius:10px}.review-loading{font-size:13px;color:#718078;margin:12px 0}
@media(max-width:1100px){.review-layout{grid-template-columns:280px minmax(0,1fr)}}@media(max-width:800px){.review-layout{grid-template-columns:1fr}.review-placeholder{display:none}.review-heading{align-items:flex-start;flex-direction:column}.review-detail-panel{padding:16px}}
</style>
