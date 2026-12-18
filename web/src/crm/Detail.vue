<script setup lang="ts">
import {computed,onMounted,onBeforeUnmount,ref} from 'vue';
import {useRoute} from 'vue-router';
import {ArrowLeft,OfficeBuilding,User,EditPen,Plus,Phone,Message,ChatDotRound,Document} from '@element-plus/icons-vue';
import {useCrm,commandKey,RequestError,type Row} from './api';
import {directoryKeys,labels,show,options} from './contract';
import MemberValueSummary from './MemberValueSummary.vue';
import DetailDrawer from '../shared/DetailDrawer.vue';
import Grants from './Grants.vue';
import Reviews from './Reviews.vue';
import ProfileEditor from './ProfileEditor.vue';
import Membership from './Membership.vue';

const p=defineProps<{id:string}>(),route=useRoute(),{scope,call,run,busy,error,download}=useCrm();
const base='/customers/'+encodeURIComponent(p.id),founder=scope.user.role==='FOUNDER',business=founder||scope.user.role==='ADMIN';
const tabs:Record<string,string>={profile:'档案与联系人',entries:'补充条目',...(founder?{grants:'逐项授权'}:{}),progress:'跟进记录',...(business?{membership:'会员与权益',orders:'商城订单',deliveries:'线下交付'}:{}),tasks:'关联任务',reviews:'修改申请'};
const task=ref<Row>(),phases:Record<string,string>={DISPATCHED:'待接收',RECEIVED:'进行中',FEEDBACK:'待验收',ACCEPTED:'已验收',ARCHIVED:'已归档',WITHDRAWN:'已撤回'};
const tab=String(route.query.tab||'profile'),data=ref<Row>(),editing=ref(false),entry=ref<Row>(),reason=ref(''),notice=ref('');
const stage=ref(''),note=ref(''),method=ref('OTHER'),next=ref(''),uploads=ref<{file:File;id?:string}[]>([]),uploaded=ref(0);
const rows=ref<Row[]>([]),offset=ref(0),total=ref(0),active=computed(()=>data.value?.customer.status!=='ARCHIVED');
const contacts=computed<Row[]>(()=>[...(data.value?.customer.contacts??[])].sort((a,b)=>Number(b.isPrimary===true)-Number(a.isPrimary===true)));
const profileGroups=computed(()=>{
 const customer=data.value?.customer??{},enterprise=customer.kind==='ENTERPRISE';
 const groups=[
  {title:enterprise?'企业资料':'个人资料',column:'main',icon:enterprise?OfficeBuilding:User,fields:enterprise?['industry','companyScale','creditCode','website','address','companyProfile']:['gender','birthDate','address']},
  {title:'获客与客户备注',column:'main',icon:Document,fields:['source','tags','note']},
  {title:'商城绑定信息',column:'aside',icon:Document,fields:['externalId']},
  {title:'我方跟进信息',column:'aside',icon:User,fields:['ownerName','lastFollowUpAt']},
  {title:enterprise?'企业联系渠道':'客户联系渠道',column:'aside',icon:Phone,fields:['phone','email','wechat']},
 ];
 return groups.map(group=>({...group,fields:group.fields.filter(field=>Object.prototype.hasOwnProperty.call(customer,field))})).filter(group=>group.fields.length);
});
const longFields=new Set(['companyProfile','note','address','tags']);
function profileLabel(field:string){return data.value?.customer.kind==='ENTERPRISE'&&['phone','email'].includes(field)?'企业'+labels[field]:labels[field]}
const directoryQuery=Object.fromEntries(directoryKeys.filter(k=>typeof route.query[k]==='string').map(k=>[k,route.query[k]]));
const contactChannels=[{field:'phone',label:'电话',icon:Phone},{field:'email',label:'邮箱',icon:Message},{field:'wechat',label:'微信',icon:ChatDotRound}];
const tabCounts=computed<Record<string,number>>(()=>({entries:data.value?.entries?.length,progress:data.value?.progress?.length}));
function tabLink(name:string){return {path:route.path,query:{...directoryQuery,tab:name}}}
let key=commandKey(),generation=0,loadNumber=0,timer:ReturnType<typeof setTimeout>|undefined;
const canAppend=computed(()=>active.value&&(founder||data.value?.canAppendProgress===true));
function current(ticket:number){return ticket===generation&&!!data.value&&(founder||!document.hidden)}
function clearSensitive(){
  generation++;loadNumber++;clearTimeout(timer);data.value=undefined;rows.value=[];total.value=0;task.value=undefined;
  editing.value=false;entry.value=undefined;reason.value='';notice.value='';stage.value='';note.value='';
  next.value='';method.value='OTHER';uploads.value=[];uploaded.value=0;key=commandKey();
}
async function load(){
  if(!founder&&document.hidden)return;
  const ticket=++loadNumber,started=performance.now();
  try {
    const result=await call(base);
    if(ticket!==loadNumber)return;
    clearTimeout(timer);
    if(result.nextAccessChangeAt!=null){
      const remaining=Date.parse(result.nextAccessChangeAt)-Date.parse(result.accessCheckedAt)-(performance.now()-started);
      if(!Number.isFinite(remaining))throw new Error('无法核实授权期限，请刷新');
      if(remaining<=0){clearSensitive();timer=setTimeout(recheck,0);return}
      timer=setTimeout(recheck,Math.min(remaining,2147483647));
    }
    data.value=result;
  }catch(e){if(ticket===loadNumber){clearSensitive();error.value=e instanceof Error?e.message:'无法核实客户权限'}}
}
async function page(n:number){
  const ticket=generation;rows.value=[];task.value=undefined;
  const params=new URLSearchParams({limit:'20',cursor:String(n)});if(tab!=='tasks')params.set('customerId',p.id);
  const r=await call((tab==='tasks'?base+'/tasks':tab==='orders'?'/commerce/orders':'/offline-deliveries')+'?'+params);
  if(ticket!==generation||!data.value)return;rows.value=r.items;offset.value=n;total.value=r.total;
}
async function openTask(id:string){
  task.value=undefined;const ticket=generation;
  const result=await call('/tasks/'+encodeURIComponent(id));if(current(ticket))task.value=result;
}
async function loadTab(){await load();if(data.value&&['orders','deliveries','tasks'].includes(tab))await page(0)}
function recheck(){
  clearSensitive();
  if(document.hidden)return;
  const ticket=generation;error.value='';
  void loadTab().catch(e=>{if(current(ticket))error.value=e instanceof Error?e.message:'无法核实客户权限'});
}
onMounted(()=>{
  if(!founder)document.addEventListener('visibilitychange',recheck);
  void run(async()=>{if(!Object.prototype.hasOwnProperty.call(tabs,tab))throw new Error('此分区不存在或未授权');await loadTab()});
});
onBeforeUnmount(()=>{document.removeEventListener('visibilitychange',recheck);clearSensitive()});
function saved(){if(!editing.value||!current(generation))return;editing.value=false;notice.value=founder?'已保存':'申请已提交，正式资料尚未改变';void run(load)}
async function refreshEditor(){
 const ticket=generation,before=data.value;
 await load();
 if(!current(ticket)||!before||!data.value)return;
 if(!founder&&(['editableFields','editableContactIds'] as const).some(k=>JSON.stringify(before[k])!==JSON.stringify(data.value?.[k]))){
   editing.value=false;notice.value='可编辑范围已变更，请重新打开资料';return;
 }
 return data.value;
}
function saveEntry(){void run(async()=>{
 const ticket=generation,e=entry.value!, changes={title:e.title,content:e.content};
 const body=founder?{...changes,version:e.version||0}:{changes,reason:reason.value,changeType:e.id?'ENTRY_UPDATE':'ENTRY_CREATE',expectedVersion:e.id?e.version:data.value!.expectedVersion,...(e.id?{entryId:e.id}:{})};
 await call(base+(founder?'/entries'+(e.id?'/'+encodeURIComponent(e.id):''):'/change-requests'),body,founder&&e.id?'PUT':'POST',key(body));if(!current(ticket))return;key=commandKey();entry.value=undefined;reason.value='';notice.value=founder?'条目已保存':'条目申请已提交';await load();
})}
function selectFiles(list:FileList|null){if(!list)return;const files=Array.from(list);if(files.length+uploads.value.length>5||files.some(f=>f.size>10*1024*1024)){error.value='最多 5 个附件，每个不超过 10 MiB';return}uploads.value.push(...files.map(file=>({file})))}
function progress(){void run(async()=>{const ticket=generation;uploaded.value=0;for(const u of uploads.value){if(!u.id){const form=new FormData();form.append('file',u.file);u.id=(await call('/attachments',form)).id}if(ticket!==generation)return;uploaded.value++}
 const body={stage:stage.value,note:note.value,followUpType:method.value,nextFollowUpAt:next.value?new Date(next.value).toISOString():null,attachmentIds:uploads.value.map(u=>u.id)};
 const saved=await call(base+'/progress',body,'POST',key(body));if(!current(ticket))return;key=commandKey();uploads.value=[];stage.value='';note.value='';next.value='';
 notice.value=saved.status==='PENDING_REVIEW'?`跟进已提交，${saved.reviewerName?'等待'+saved.reviewerName+'审核':'等待分配审核人'}`:'跟进已记录';await load()})}
function attachment(f:Row){void run(async()=>{const ticket=generation;try{await download('/attachments/'+encodeURIComponent(f.id),f.filename,()=>current(ticket))}catch(e){if(!current(ticket))return;if(e instanceof RequestError&&e.status===404)await load();throw e}})}
</script>
<template><div class="crm-detail"><div class="detail-breadcrumb"><RouterLink class="detail-back" :to="{path:'/crm',query:directoryQuery}"><ArrowLeft aria-hidden="true"/>客户目录</RouterLink><span>/</span><span>客户详情</span></div><p v-if="error" role="alert" class="detail-alert">{{error}}</p><p v-if="notice" role="status" class="detail-notice">{{notice}}</p>
<template v-if="data"><div class="detail-shell"><header class="detail-header"><div class="detail-identity"><div class="detail-company-mark"><component :is="data.customer.kind==='ENTERPRISE'?OfficeBuilding:User" aria-hidden="true"/></div><div class="detail-title"><div class="detail-eyebrow">{{show('kind',data.customer.kind)}}<span v-if="data.customer.industry"> · {{data.customer.industry}}</span></div><h1>{{data.customer.name||'客户 #'+id}}</h1><div class="detail-badges"><span v-for="k in ['tier','lifecycleStage','status'].filter(k=>data!.customer[k])" :key="k" :class="'badge-'+k"><i v-if="k==='status'"/>{{show(k,data.customer[k])}}</span></div></div></div><div class="detail-header-actions"><button v-if="tab==='profile'&&(founder||(active&&data.editableFields?.length))" class="detail-edit" @click="editing=true"><EditPen aria-hidden="true"/>{{founder?'编辑资料':'申请修改资料'}}</button><RouterLink v-if="canAppend" class="detail-primary" :to="tabLink('progress')"><Plus aria-hidden="true"/>记录跟进</RouterLink></div></header>
<nav class="detail-tabs" aria-label="客户业务分区"><RouterLink v-for="(label,k) in tabs" :key="k" :aria-current="k===tab?'page':undefined" :to="tabLink(k)">{{label}}<span v-if="tabCounts[k]!==undefined" class="detail-tab-count">{{tabCounts[k]}}</span></RouterLink></nav>
<MemberValueSummary :key="id" :customer="id" :data="data" @lost="recheck"/><div class="detail-content"><section v-if="tab==='profile'" class="detail-profile">
<div v-for="column in ['main','aside']" :key="column" :class="'detail-column-'+column">
<section v-if="column==='main'&&data.customer.kind!=='INDIVIDUAL'&&Array.isArray(data.customer.contacts)" class="detail-contacts detail-panel"><div class="detail-section-heading"><h2><User aria-hidden="true"/>企业联系人</h2><span>{{contacts.length}} 位联系人</span></div><p v-if="!data.customer.contacts.length" class="detail-empty">暂无可见联系人</p>
<div class="detail-contact-grid"><article v-for="contact in contacts" :key="contact.id" class="detail-contact" :class="{'is-primary':contact.isPrimary}"><div class="detail-contact-person"><span class="detail-avatar" aria-hidden="true">{{String(contact.name||'联').slice(0,1)}}</span><div><div class="detail-contact-heading"><h3>{{contact.name}}</h3><span v-if="contact.isPrimary" class="detail-tag main-contact">主联系人</span></div><p class="detail-contact-role">{{contact.role||'职务未填写'}}<span v-if="contact.decisionRole"> · {{show('decisionRole',contact.decisionRole)}}</span></p></div></div>
<dl class="detail-contact-channels"><template v-for="channel in contactChannels" :key="channel.field"><div v-if="contact[channel.field]"><dt><component :is="channel.icon" aria-hidden="true"/>{{channel.label}}</dt><dd>{{contact[channel.field]}}</dd></div></template></dl><p v-if="contact.note" class="detail-contact-note">{{contact.note}}</p></article></div></section>
<section v-for="group in profileGroups.filter(g=>g.column===column)" :key="group.title" class="detail-panel"><div class="detail-section-heading"><h2><component :is="group.icon" aria-hidden="true"/>{{group.title}}</h2><RouterLink v-if="group.title==='我方跟进信息'" :to="tabLink('progress')" class="detail-text-link">查看记录</RouterLink></div><dl class="detail-facts"><div v-for="field in group.fields" :key="field" :class="[{'detail-wide':longFields.has(field)},'field-'+field]"><dt>{{profileLabel(field)}}</dt><dd v-if="field==='tags'&&Array.isArray(data.customer[field])" class="detail-tags"><span v-for="tag in data.customer[field]" :key="tag" class="detail-tag">{{tag}}</span><span v-if="!data.customer[field].length">未填写</span></dd><dd v-else-if="field==='ownerName'" class="detail-owner"><span class="detail-avatar" aria-hidden="true">{{String(data.customer[field]||'未').slice(0,1)}}</span>{{show(field,data.customer[field])}}</dd><dd v-else>{{show(field,data.customer[field])}}</dd></div></dl></section>
</div></section>
<section v-else-if="tab==='entries'" class="detail-module detail-entries"><div class="detail-module-heading"><div><h2>补充条目</h2><p>合作背景、服务约定与客户补充资料</p></div><button v-if="active&&(founder||data.canProposeEntry)" @click="entry={title:'',content:''};reason=''">{{founder?'新增条目':'提议新增补充条目'}}</button></div><p v-if="!data.entries.length" class="detail-empty">暂无可见条目</p><article v-for="e in data.entries" :key="e.id"><div class="detail-entry-heading"><h3><Document aria-hidden="true"/>{{e.title}}</h3><button v-if="active&&(founder||data.editableEntryIds?.includes(e.id))" @click="entry={...e};reason=''">{{founder?'编辑条目':'申请修改条目'}}</button></div><p>{{e.content}}</p></article>
<DetailDrawer v-if="entry" title="补充条目" :busy="busy" @close="entry=undefined"><p v-if="error" role="alert">{{error}}</p><form @submit.prevent="saveEntry"><label>标题<input v-model.trim="entry.title" required maxlength="100"></label><label>内容<textarea v-model.trim="entry.content" required maxlength="4000"/></label><label v-if="!founder">修改理由<textarea required v-model.trim="reason"/></label><button :disabled="busy">{{founder?'保存条目':'提交审核'}}</button><button type="button" @click="entry=undefined">取消</button></form></DetailDrawer></section>
<div v-else-if="tab==='grants'&&founder" class="detail-module"><Grants :id="id" :data="data" @saved="run(load)"/></div>
<section v-else-if="tab==='progress'" class="detail-module detail-progress" :class="{'is-archived':!canAppend}"><div v-if="canAppend" class="detail-progress-composer"><div class="detail-module-heading"><div><h2>记录跟进</h2><p>记录沟通内容，安排下一次联系</p></div></div><form @submit.prevent="progress"><div class="crm-grid"><label>跟进方式<select v-model="method"><option v-for="(s,v) in options.followUpType" :value="v">{{s}}</option></select></label><label>阶段<input v-model.trim="stage" required maxlength="100" list="stages"><datalist id="stages"><option>初次联系</option><option>需求确认</option><option>服务回访</option></datalist></label><label>下次跟进时间<input type="datetime-local" v-model="next"></label></div><label>跟进内容<textarea v-model.trim="note" maxlength="1000"/></label><label @dragover.prevent @drop.prevent="selectFiles($event.dataTransfer?.files??null)">跟进附件<input type="file" multiple :disabled="busy" @change="selectFiles(($event.target as HTMLInputElement).files);($event.target as HTMLInputElement).value=''"></label><ul v-if="uploads.length"><li v-for="(u,i) in uploads">{{u.file.name}} {{u.id?'已上传':''}} <button type="button" :disabled="busy" @click="uploads.splice(i,1)">移除</button></li></ul><p class="detail-form-hint">{{founder?'提交后不可修改或删除。':'直属上级通过后进入正式跟进记录。'}}</p><button class="crm-button-primary" :disabled="busy">{{busy?'正在保存 '+uploaded+'/'+uploads.length:founder?'保存跟进':'提交审核'}}</button></form></div>
<div class="detail-progress-history">
  <div class="detail-module-heading"><div><h2>跟进记录</h2><p v-if="data.customer.ownerName">我方跟进负责人：{{data.customer.ownerName}}</p><p>已记录 {{data.progress.length}} 次沟通</p></div></div>
  <article v-for="r in data.pendingProgress" :key="r.reviewId" class="detail-progress-record">
    <h3>{{r.status==='REJECTED'?'已驳回':'待审核'}} · {{r.stage}}</h3>
    <time>{{r.actorName}} · {{show('createdAt',r.createdAt)}}</time>
    <p>{{r.note}}</p><p>审核人：{{r.reviewerName||'待分配'}}</p>
    <p v-if="r.rejectReason">驳回原因：{{r.rejectReason}}</p>
    <RouterLink :to="tabLink('reviews')">查看申请</RouterLink>
  </article>
  <p v-if="!data.progress.length" class="detail-empty">暂无正式跟进记录</p>
  <article v-for="r in data.progress" :key="r.id" class="detail-progress-record">
    <header><h3>{{r.stage}}</h3><span class="detail-tag">{{show('followUpType',r.followUpType)}}</span></header>
    <time>{{show('createdAt',r.createdAt)}}</time>
    <p>跟进人：{{r.actorName}} · {{r.actorPosition}} <span v-if="r.approvedByName">审核人：{{r.approvedByName}}</span></p>
    <p>{{r.note}}</p><p v-if="r.nextFollowUpAt" class="detail-next-followup">下次跟进：{{show('nextFollowUpAt',r.nextFollowUpAt)}}</p>
    <div v-if="r.attachments?.length" class="detail-record-files"><button v-for="f in r.attachments" :key="f.id" @click="attachment(f)"><Document aria-hidden="true"/>{{f.filename}}</button></div>
  </article>
</div></section>
<div v-else-if="tab==='membership'" class="detail-module"><Membership :base="base" :data="data" @saved="run(load)"/></div>
<section v-else-if="['orders','deliveries','tasks'].includes(tab)" class="detail-module detail-business"><div class="detail-module-heading"><h2>{{tabs[tab]}}</h2></div><p v-if="!busy&&!rows.length" class="detail-empty">暂无记录</p><div class="detail-business-table">
<table v-if="tab==='tasks'&&rows.length"><thead><tr><th>任务名称</th><th>状态</th><th>负责人</th><th>截止时间</th></tr></thead><tbody><tr v-for="r in rows" :key="r.id"><td><button type="button" :disabled="busy" @click="run(()=>openTask(r.id))">{{r.title}}</button></td><td>{{phases[r.phase]??'状态未知'}}</td><td>{{r.ownerName}}</td><td>{{show('orderedAt',r.deadline)}}</td></tr></tbody></table>
<DetailDrawer v-if="tab==='tasks'&&task" :title="task.title" @close="task=undefined"><p v-if="task.fields?.content">{{task.fields.content}}</p><p>参与人：{{(task.participants??[]).map((r:Row)=>r.name).join('、')||'无'}}</p><p>截止时间：{{show('orderedAt',task.deadline)}}</p><button @click="task=undefined">关闭任务详情</button></DetailDrawer>
<table v-if="tab==='orders'&&rows.length"><thead><tr><th>订单号</th><th>状态</th><th>原始订单金额（非实收）</th><th>下单时间</th><th>导入批次 / 行号</th></tr></thead><tbody><tr v-for="r in rows" :key="r.externalOrderId"><td>{{r.externalOrderId}}</td><td>{{show('orderStatus',r.status)}}</td><td>{{r.amount}} {{r.currency}}</td><td>{{show('orderedAt',r.orderedAt)}}</td><td>{{r.importId}} / {{r.sourceRow}}</td></tr></tbody></table>
<template v-if="tab==='deliveries'"><details v-for="r in rows" :key="r.id"><summary>{{r.title}} · {{r.businessDate}}</summary><p>{{r.ownerName}} · {{(r.participantDetails||[]).map((v:Row)=>v.name).join('、')}} · {{show('activityStatus',r.activityStatus)}} / {{show('deliveryStatus',r.deliveryStatus)}}</p></details></template>
<button v-if="offset" @click="run(()=>page(offset-20))">上一页</button><button v-if="offset+20<total" @click="run(()=>page(offset+20))">下一页</button></div></section>
<div v-else-if="tab==='reviews'" class="detail-module"><Reviews :customer="id"/></div></div></div>
<ProfileEditor v-if="editing" :profile="data.customer" :version="data.expectedVersion" :refresh="refreshEditor" :editable="founder?undefined:data.editableFields" @saved="saved" @close="editing=false"/></template><p v-else-if="busy" class="detail-empty" role="status">正在读取客户资料…</p></div></template>
<style scoped>
.crm-detail{--detail-green:#246d53;--detail-ink:#263a31;--detail-muted:#7a8880;max-width:1400px;margin-inline:auto;min-width:0;color:var(--detail-ink)}
.crm-detail svg{display:inline-block;width:17px;height:17px;flex:none;vertical-align:middle}
.detail-breadcrumb{display:flex;align-items:center;gap:12px;font-size:13px;color:#8c978f;margin:0 0 20px}
.detail-back{display:inline-flex;align-items:center;gap:7px;text-decoration:none;color:#53685b}
.detail-back svg{width:14px;height:14px}
.detail-shell{background:#fff;border:1px solid #e0e6e1;border-radius:14px;overflow:hidden;box-shadow:0 4px 20px #213e2d04}
.detail-header{display:flex;justify-content:space-between;align-items:center;gap:24px;padding:28px 30px}
.detail-identity{display:flex;align-items:center;gap:18px;min-width:0}.detail-title{min-width:0}
.detail-company-mark{width:70px;height:70px;border:1px solid #dbe9df;border-radius:16px;background:#eef5f0;display:grid;place-items:center;flex:none;color:var(--detail-green)}
.detail-company-mark svg{width:33px;height:33px;stroke-width:1}
.detail-eyebrow{font-size:12px;color:var(--detail-muted);margin-bottom:5px;letter-spacing:.4px}
.detail-header h1{font-size:25px;line-height:1.5;margin:0 0 9px;letter-spacing:-.4px;overflow-wrap:anywhere}
.detail-badges,.detail-tags,.detail-contact-heading{display:flex;flex-wrap:wrap;align-items:center;gap:7px}
.detail-badges span,.detail-tag{display:inline-flex;align-items:center;gap:5px;background:#f0f3f1;color:#627369;padding:2px 8px;border-radius:5px;font-size:11px;font-weight:500;line-height:1.6}
.detail-badges .badge-tier{color:#977331;background:#fbf3e1}.detail-badges .badge-lifecycleStage{color:#387b58;background:#edf6ef}.detail-badges i{width:5px;height:5px;border-radius:50%;background:currentColor}
.detail-header-actions{display:flex;align-items:center;gap:10px;flex:none}
.detail-header-actions .detail-edit,.detail-header-actions .detail-primary{display:inline-flex;justify-content:center;align-items:center;gap:7px;min-height:40px;border-radius:7px;padding:9px 13px;font-size:13px;font-weight:500;white-space:nowrap;text-decoration:none}
.detail-header-actions .detail-edit{background:#fff;border:1px solid #dce3de;color:#52665a}.detail-header-actions .detail-primary{background:var(--detail-green);color:white;border:1px solid var(--detail-green)}
.detail-header-actions .detail-primary:hover{background:#195c43}.detail-header-actions svg{width:15px;height:15px}
.detail-tabs{display:flex;overflow-x:auto;gap:24px;padding:0 30px;border-bottom:1px solid #e7ece8;scrollbar-width:thin}
.detail-tabs a{white-space:nowrap;text-decoration:none;font-size:13px;min-height:50px;display:flex;gap:7px;align-items:center;color:#7c8981;border-bottom:2px solid transparent;padding:0 2px}
.detail-tabs a[aria-current=page]{color:var(--detail-green);border-color:var(--detail-green);font-weight:650}
.detail-tab-count{font-size:10px;padding:0 5px;line-height:17px;border-radius:4px;background:#f0f3f1;color:#87958b}.detail-tabs a[aria-current=page] .detail-tab-count{background:#eaf3ec;color:#498363}
.detail-content{background:#f6f8f6;padding:24px;min-width:0}
.detail-profile{display:grid;grid-template-columns:minmax(0,1fr) 288px;gap:20px;align-items:start;padding:0}
.detail-column-main,.detail-column-aside{display:grid;gap:18px;min-width:0;align-content:start}
.detail-panel{min-width:0;background:#fff;border:1px solid #e3e9e4;border-radius:10px;padding:0}
.detail-section-heading{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:16px 20px;border-bottom:1px solid #eef1ee}
.detail-section-heading h2{display:flex;align-items:center;gap:8px;font-size:15px;line-height:1.5;margin:0;font-weight:650}
.detail-section-heading h2 svg{width:16px;height:16px;color:#71867a}.detail-section-heading>span{color:#8a978e;font-size:11px;white-space:nowrap}
.detail-text-link{font-size:11px;text-decoration:none;white-space:nowrap}
.detail-contact-grid{padding:0 20px}
.detail-contact{padding:20px 0;display:grid;grid-template-columns:minmax(140px,.75fr) minmax(0,1.3fr);column-gap:18px;align-items:start;min-width:0}
.detail-contact+.detail-contact{border-top:1px solid #edf1ed}.detail-contact-person{display:flex;gap:12px;align-items:center;min-width:0}
.detail-avatar{display:inline-flex;align-items:center;justify-content:center;flex:none;width:38px;height:38px;border-radius:50%;background:#f0edf6;color:#796b92;font-size:15px;font-weight:600}
.detail-contact:nth-child(even) .detail-avatar{background:#e9f2f2;color:#547d7e}.detail-contact.is-primary .detail-avatar{background:#e8f3eb;color:#367651}
.detail-contact-heading h3{font-size:15px;line-height:1.6;margin:0;font-weight:650}.detail-tag.main-contact{font-size:10px;padding:1px 6px;color:#35764e;background:#e9f4ec}
.detail-contact-role{font-size:12px;line-height:1.8;color:#8a948d;margin-top:4px}
.detail-contact-channels{display:grid;grid-template-columns:1fr;gap:8px;margin:0}.detail-contact-channels>div{display:flex;gap:12px;min-width:0;align-items:baseline}
.detail-contact-channels dt{display:flex;align-items:center;gap:5px;width:48px;flex:none;color:#8a978f;font-size:11px}.detail-contact-channels svg{width:12px;height:12px}.detail-contact-channels dd{margin:0;line-height:1.7;font-size:13px;color:#43564a;overflow-wrap:anywhere}
.detail-contact-note{grid-column:1/-1;margin:14px 0 0 50px;padding-left:10px;border-left:2px solid #e9eee9;font-size:12px;color:#8c978f;line-height:1.8}
.detail-facts{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:18px 26px;margin:0;padding:20px}
.detail-facts>div{min-width:0}.detail-facts dt{font-size:11px;color:#8a978f;margin-bottom:6px;line-height:1.6}
.detail-facts dd{margin:0;font-size:13px;font-weight:400;color:#3b5144;line-height:1.85;overflow-wrap:anywhere;white-space:pre-wrap}
.detail-facts .detail-wide{grid-column:1/-1}.detail-facts .field-companyProfile,.detail-facts .field-note{border-top:1px solid #eef1ee;padding-top:16px}
.detail-facts .field-note dd{padding:12px 14px;border-radius:6px;background:#f7f9f6;color:#647468}
.detail-column-aside .detail-facts{grid-template-columns:1fr;gap:18px}.detail-column-aside .detail-owner{display:flex;align-items:center;gap:10px;font-size:14px;font-weight:600;padding-block:3px}
.detail-owner .detail-avatar{width:32px;height:32px;font-size:13px;background:#e9f1eb;color:#537960}
.detail-column-aside .field-lastFollowUpAt{padding-top:15px;border-top:1px solid #eef1ee}
.detail-empty{margin:0;padding:28px;color:#8a978f;font-size:13px;line-height:1.8;text-align:center}
.detail-alert,.detail-notice{padding:12px 16px;margin-bottom:16px;border-radius:8px;font-size:13px}.detail-alert{background:#fff0ec;color:#a14b37}.detail-notice{background:#e8f3eb;color:#3d7450}
.detail-module{padding:0}.detail-module-heading{display:flex;justify-content:space-between;align-items:center;gap:20px;margin-bottom:20px}.detail-module-heading h2{font-size:19px}.detail-module-heading p{font-size:13px;color:#849087;margin-top:5px}
.detail-entry-heading{display:flex;justify-content:space-between;align-items:center;gap:16px}.detail-entry-heading h3{display:flex;gap:8px;align-items:center;font-size:15px}.detail-entry-heading h3 svg{color:#7c9182}.detail-entry-heading button{font-size:12px}
.detail-entries article{background:#fff;border:1px solid #e3e9e4;border-radius:10px;padding:18px 22px;margin-bottom:14px}.detail-entries article>p{font-size:13px;color:#718078;line-height:1.9;white-space:pre-wrap;margin-top:12px}
.detail-module :deep(form){background:#fff;border:1px solid #e3e9e4;border-radius:10px;padding:20px;margin-block:16px}.detail-module :deep(label){font-size:12px;color:#6c7d72}.detail-module :deep(input),.detail-module :deep(select),.detail-module :deep(textarea){font-size:13px;border-color:#dce4de}
.detail-progress{display:grid;grid-template-columns:320px minmax(0,1fr);gap:24px;align-items:start}.detail-progress.is-archived{grid-template-columns:1fr}.detail-progress .crm-grid{grid-template-columns:1fr;gap:0}.detail-progress form{margin:0}.detail-progress label{margin:0 0 18px}.detail-progress .detail-module-heading{margin-bottom:16px}.detail-form-hint{font-size:11px;color:#8a978f;margin-bottom:16px}.detail-progress-record{position:relative;margin:0 0 16px 12px;padding:18px 20px;border:1px solid #e3e9e4;border-radius:10px;background:white}.detail-progress-record:before{content:'';position:absolute;left:-18px;top:25px;width:9px;height:9px;border-radius:50%;background:#82a28e;border:3px solid #f6f8f6}.detail-progress-history{border-left:1px solid #dfe7df;padding-left:6px;margin-left:5px}.detail-progress-history>.detail-module-heading{margin-left:12px}.detail-progress-record header{display:flex;align-items:center;gap:10px;flex-wrap:wrap}.detail-progress-record h3{font-size:15px;margin:0}.detail-progress-record time{display:block;color:#8a978f;font-size:11px;margin-top:6px}.detail-progress-record>p{font-size:13px;line-height:1.9;color:#566c5c;white-space:pre-wrap;margin-top:14px}.detail-progress-record .detail-next-followup{font-size:12px;color:#8a978f;border-top:1px solid #eef2ee;padding-top:12px}.detail-record-files{display:flex;flex-wrap:wrap;gap:8px;margin-top:12px}.detail-record-files button{display:flex;gap:6px;align-items:center;font-size:12px}.detail-business-table{overflow:auto;background:white;border:1px solid #e3e9e4;border-radius:10px}.detail-business-table table{min-width:640px;white-space:normal}.detail-business-table th,.detail-business-table td{padding:16px 18px;font-size:13px}.detail-business details{padding:16px 20px;border-bottom:1px solid #edf1ed}.detail-business summary{font-size:14px;cursor:pointer}.detail-business details p{font-size:13px;color:#7b897f;padding-top:10px}
@media(min-width:1600px){.detail-profile{grid-template-columns:minmax(0,1fr) 320px}.detail-contact-channels{grid-template-columns:1fr 1fr}.detail-contact-channels>div{display:block}.detail-contact-channels dt{width:auto;margin-bottom:3px}}
@media(max-width:1200px){.detail-header{align-items:flex-start;flex-wrap:wrap}.detail-profile{grid-template-columns:minmax(0,1fr) 250px}.detail-contact{grid-template-columns:1fr;gap:15px}.detail-contact-channels{grid-template-columns:1fr 1fr}.detail-contact-channels>div{display:block}.detail-contact-note{margin-left:0}.detail-contact-channels dt{margin-bottom:3px}}
@media(max-width:1000px){.detail-profile,.detail-progress{grid-template-columns:1fr}.detail-column-aside{grid-template-columns:repeat(2,minmax(0,1fr))}.detail-header h1{font-size:23px}.detail-contact{grid-template-columns:minmax(150px,.75fr) minmax(0,1.3fr)}.detail-company-mark{width:58px;height:58px}.detail-contact-channels{grid-template-columns:1fr}}
@media(max-width:600px){.detail-breadcrumb{margin-bottom:14px}.detail-header{padding:20px 16px;gap:20px}.detail-identity{gap:12px;align-items:flex-start}.detail-company-mark{width:44px;height:44px;border-radius:10px}.detail-company-mark svg{width:24px;height:24px}.detail-header h1{font-size:19px}.detail-header-actions{width:100%;justify-content:flex-end}.detail-tabs{padding:0 16px;gap:20px}.detail-content{padding:14px}.detail-column-aside{grid-template-columns:1fr}.detail-facts{grid-template-columns:1fr;padding:18px}.detail-contact{grid-template-columns:1fr;gap:14px}.detail-contact-channels>div{display:flex}.detail-contact-channels dt{margin-bottom:0}.detail-contact-note{margin-top:0}.detail-section-heading{padding:15px 18px}.detail-contact-grid{padding:0 18px}.detail-module-heading{align-items:flex-start;flex-direction:column}}
</style>
