<script setup lang="ts">
import {computed,onMounted,ref} from 'vue';
import {useRoute} from 'vue-router';
import {useCrm,commandKey,RequestError,type Row} from './api';
import {directoryKeys,labels,show,options} from './contract';
import Grants from './Grants.vue';
import Reviews from './Reviews.vue';
import ProfileEditor from './ProfileEditor.vue';
import Membership from './Membership.vue';

const p=defineProps<{id:string}>(),route=useRoute(),{scope,call,run,busy,error,download}=useCrm();
const base='/customers/'+encodeURIComponent(p.id),founder=scope.user.role==='FOUNDER',business=founder||scope.user.role==='ADMIN';
const tabs:Record<string,string>={profile:'档案与联系人',entries:'补充条目',...(founder?{grants:'逐项授权'}:{}),progress:'跟进记录',...(business?{membership:'会员与权益',orders:'商城订单',deliveries:'线下交付'}:{}),reviews:'修改申请'};
const tab=String(route.query.tab||'profile'),data=ref<Row>(),editing=ref(false),entry=ref<Row>(),reason=ref(''),notice=ref('');
const stage=ref(''),note=ref(''),method=ref('OTHER'),next=ref(''),uploads=ref<{file:File;id?:string}[]>([]),uploaded=ref(0);
const rows=ref<Row[]>([]),offset=ref(0),total=ref(0),active=computed(()=>data.value?.customer.status!=='ARCHIVED');
const contacts=computed<Row[]>(()=>[...(data.value?.customer.contacts??[])].sort((a,b)=>Number(b.isPrimary===true)-Number(a.isPrimary===true)));
const profileGroups=computed(()=>{
 const customer=data.value?.customer??{},enterprise=customer.kind==='ENTERPRISE';
 const groups=[
  {title:enterprise?'企业资料':'个人资料',fields:enterprise?['industry','companyScale','creditCode','website','address','companyProfile']:['gender','birthDate','address']},
  {title:enterprise?'企业联系渠道':'客户联系渠道',fields:['phone','email','wechat']},
  {title:'合作信息',fields:['source','externalId','tags','note']},
  {title:'我方跟进信息',fields:['ownerName','lastFollowUpAt']},
 ];
 return groups.map(group=>({...group,fields:group.fields.filter(field=>Object.prototype.hasOwnProperty.call(customer,field))})).filter(group=>group.fields.length);
});
const longFields=new Set(['companyProfile','note','address','tags']);
function profileLabel(field:string){return data.value?.customer.kind==='ENTERPRISE'&&['phone','email'].includes(field)?'企业'+labels[field]:labels[field]}
const directoryQuery=Object.fromEntries(directoryKeys.filter(k=>typeof route.query[k]==='string').map(k=>[k,route.query[k]]));
const contactLabels={role:'职务',phone:'电话',email:'邮箱',wechat:'微信号',note:'备注'};
let key=commandKey();
async function load(){try{data.value=await call(base)}catch(e){data.value=undefined;rows.value=[];throw e}}
async function page(n:number){rows.value=[];const r=await call((tab==='orders'?'/commerce/orders':'/offline-deliveries')+'?'+new URLSearchParams({customerId:p.id,limit:'20',cursor:String(n)}));rows.value=r.items;offset.value=n;total.value=r.total}
onMounted(()=>run(async()=>{if(!Object.prototype.hasOwnProperty.call(tabs,tab))throw new Error('此分区不存在或未授权');await load();if(['orders','deliveries'].includes(tab))await page(0)}));
function saved(){editing.value=false;notice.value=founder?'已保存':'申请已提交，正式资料尚未改变';void run(load)}
function saveEntry(){void run(async()=>{
 const e=entry.value!, changes={title:e.title,content:e.content};
 const body=founder?{...changes,version:e.version||0}:{changes,reason:reason.value,changeType:e.id?'ENTRY_UPDATE':'ENTRY_CREATE',expectedVersion:e.id?e.version:data.value!.expectedVersion,...(e.id?{entryId:e.id}:{})};
 await call(base+(founder?'/entries'+(e.id?'/'+encodeURIComponent(e.id):''):'/change-requests'),body,founder&&e.id?'PUT':'POST',key(body));key=commandKey();entry.value=undefined;reason.value='';notice.value=founder?'条目已保存':'条目申请已提交';await load();
})}
function selectFiles(list:FileList|null){if(!list)return;const files=Array.from(list);if(files.length+uploads.value.length>5||files.some(f=>f.size>10*1024*1024)){error.value='最多 5 个附件，每个不超过 10 MiB';return}uploads.value.push(...files.map(file=>({file})))}
function progress(){void run(async()=>{uploaded.value=0;for(const u of uploads.value){if(!u.id){const form=new FormData();form.append('file',u.file);u.id=(await call('/attachments',form)).id}uploaded.value++}
 const body={stage:stage.value,note:note.value,followUpType:method.value,nextFollowUpAt:next.value?new Date(next.value).toISOString():null,attachmentIds:uploads.value.map(u=>u.id)};
 await call(base+'/progress',body,'POST',key(body));key=commandKey();uploads.value=[];stage.value='';note.value='';next.value='';notice.value='跟进已记录';await load()})}
function attachment(f:Row){void run(async()=>{try{await download('/attachments/'+encodeURIComponent(f.id),f.filename)}catch(e){if(e instanceof RequestError&&e.status===404)await load();throw e}})}
</script>
<template><div class="crm-detail"><RouterLink class="detail-back" :to="{path:'/crm',query:directoryQuery}">‹ 返回客户目录</RouterLink><p v-if="error" role="alert">{{error}}</p><p v-if="notice" role="status">{{notice}}</p>
<template v-if="data"><header class="detail-header"><div><h1>{{data.customer.name||'客户 #'+id}}</h1><div class="detail-badges"><span v-for="k in ['kind','tier','lifecycleStage','status'].filter(k=>data!.customer[k])" :key="k">{{show(k,data.customer[k])}}</span></div></div><button v-if="tab==='profile'&&(founder||(active&&data.editableFields?.length))" class="crm-button-primary" @click="editing=true">{{founder?'编辑资料':'提交信息修改申请'}}</button></header>
<nav class="crm-actions workspace-nav detail-tabs" aria-label="客户业务分区"><RouterLink v-for="(label,k) in tabs" :key="k" :aria-current="k===tab?'page':undefined" :to="{path:route.path,query:{...directoryQuery,tab:k}}">{{label}}</RouterLink></nav>
<section v-if="tab==='profile'" class="detail-profile">
<section v-if="data.customer.kind!=='INDIVIDUAL'&&Array.isArray(data.customer.contacts)" class="detail-contacts"><div class="detail-section-heading"><h2>企业联系人</h2><span>客户方对接人员</span></div><p v-if="!data.customer.contacts.length" class="detail-empty">暂无可见联系人</p>
<div class="detail-contact-grid"><article v-for="contact in contacts" :key="contact.id" class="detail-contact" :class="{'is-primary':contact.isPrimary}"><div class="detail-contact-heading"><h3>{{contact.name}}</h3><span v-if="contact.isPrimary" class="detail-tag">主联系人</span><span v-if="contact.decisionRole" class="detail-tag">{{show('decisionRole',contact.decisionRole)}}</span></div>
<dl class="detail-facts"><template v-for="(label,field) in contactLabels" :key="field"><div v-if="contact[field]" :class="{'detail-wide':field==='note'}"><dt>{{label}}</dt><dd>{{contact[field]}}</dd></div></template></dl></article></div></section>
<div class="detail-panels"><section v-for="group in profileGroups" :key="group.title" class="detail-panel"><h2>{{group.title}}</h2><dl class="detail-facts"><div v-for="field in group.fields" :key="field" :class="{'detail-wide':longFields.has(field)}"><dt>{{profileLabel(field)}}</dt><dd v-if="field==='tags'&&Array.isArray(data.customer[field])" class="detail-tags"><span v-for="tag in data.customer[field]" :key="tag" class="detail-tag">{{tag}}</span><span v-if="!data.customer[field].length">未填写</span></dd><dd v-else>{{show(field,data.customer[field])}}</dd></div></dl></section></div>
<ProfileEditor v-if="editing" :profile="data.customer" :version="data.expectedVersion" :editable="founder?undefined:data.editableFields" @saved="saved" @close="editing=false"/></section>
<section v-else-if="tab==='entries'"><h2>补充条目</h2><p v-if="!data.entries.length">暂无可见条目</p><article v-for="e in data.entries" :key="e.id"><h3>{{e.title}}</h3><p>{{e.content}}</p><button v-if="active" @click="entry={...e};reason=''">{{founder?'编辑条目':'申请修改条目'}}</button></article><button v-if="active" @click="entry={title:'',content:''};reason=''">{{founder?'新增条目':'提议新增补充条目'}}</button>
<form v-if="entry" @submit.prevent="saveEntry"><label>标题<input v-model.trim="entry.title" required maxlength="100"></label><label>内容<textarea v-model.trim="entry.content" required maxlength="4000"/></label><label v-if="!founder">修改理由<textarea required v-model.trim="reason"/></label><button :disabled="busy">{{founder?'保存条目':'提交审核'}}</button><button type="button" @click="entry=undefined">取消</button></form></section>
<Grants v-else-if="tab==='grants'&&founder" :id="id" :data="data" @saved="run(load)"/>
<section v-else-if="tab==='progress'"><h2>跟进备注</h2><form v-if="active" @submit.prevent="progress"><div class="crm-grid"><label>跟进方式<select v-model="method"><option v-for="(s,v) in options.followUpType" :value="v">{{s}}</option></select></label><label>阶段<input v-model.trim="stage" required maxlength="100" list="stages"><datalist id="stages"><option>初次联系</option><option>需求确认</option><option>服务回访</option></datalist></label><label>下次跟进时间<input type="datetime-local" v-model="next"></label></div><label>跟进内容<textarea v-model.trim="note" maxlength="1000"/></label><label @dragover.prevent @drop.prevent="selectFiles($event.dataTransfer?.files??null)">跟进附件<input type="file" multiple :disabled="busy" @change="selectFiles(($event.target as HTMLInputElement).files);($event.target as HTMLInputElement).value=''"></label><ul><li v-for="(u,i) in uploads">{{u.file.name}} {{u.id?'已上传':''}} <button type="button" :disabled="busy" @click="uploads.splice(i,1)">移除</button></li></ul><p>提交后不可修改或删除，不改变正式档案。</p><button :disabled="busy">{{busy?'正在保存 '+uploaded+'/'+uploads.length:'保存跟进'}}</button></form>
<article v-for="r in data.progress" :key="r.id"><h3>{{r.stage}} · {{show('followUpType',r.followUpType)}}</h3><time>{{show('createdAt',r.createdAt)}}</time><p>{{r.note}}</p><p v-if="r.nextFollowUpAt">下次跟进：{{show('nextFollowUpAt',r.nextFollowUpAt)}}</p><button v-for="f in r.attachments" @click="attachment(f)">{{f.filename}}</button></article></section>
<Membership v-else-if="tab==='membership'" :base="base" :data="data" @saved="run(load)"/>
<template v-else-if="tab==='orders'||tab==='deliveries'"><h2>{{tabs[tab]}}</h2><p v-if="!busy&&!rows.length">暂无记录</p>
<table v-if="tab==='orders'&&rows.length"><thead><tr><th>订单号</th><th>状态</th><th>原始订单金额（非实收）</th><th>下单时间</th><th>导入批次 / 行号</th></tr></thead><tbody><tr v-for="r in rows" :key="r.externalOrderId"><td>{{r.externalOrderId}}</td><td>{{show('orderStatus',r.status)}}</td><td>{{r.amount}} {{r.currency}}</td><td>{{show('orderedAt',r.orderedAt)}}</td><td>{{r.importId}} / {{r.sourceRow}}</td></tr></tbody></table>
<template v-if="tab==='deliveries'"><details v-for="r in rows" :key="r.id"><summary>{{r.title}} · {{r.businessDate}}</summary><p>{{r.ownerName}} · {{(r.participantDetails||[]).map((v:Row)=>v.name).join('、')}} · {{show('activityStatus',r.activityStatus)}} / {{show('deliveryStatus',r.deliveryStatus)}}</p></details></template>
<button v-if="offset" @click="run(()=>page(offset-20))">上一页</button><button v-if="offset+20<total" @click="run(()=>page(offset+20))">下一页</button></template>
<Reviews v-else-if="tab==='reviews'" :customer="id"/></template></div></template>
<style scoped>
.crm-detail{max-width:1180px;margin-inline:auto;min-width:0}
.detail-back{display:inline-block;margin-bottom:18px;font-size:14px;text-decoration:none}
.detail-header{display:flex;justify-content:space-between;align-items:center;gap:24px;margin-bottom:22px}
.detail-header h1{font-size:28px;line-height:1.4;margin:0 0 12px;overflow-wrap:anywhere}
.detail-header button{flex-shrink:0}
.detail-badges,.detail-tags,.detail-contact-heading{display:flex;flex-wrap:wrap;align-items:center;gap:8px}
.detail-badges span,.detail-tag{display:inline-flex;background:#edf3ef;color:#416457;padding:3px 9px;border-radius:6px;font-size:12px;font-weight:500;line-height:1.6}
.detail-tabs{flex-wrap:nowrap;overflow-x:auto;gap:8px;margin-bottom:24px;padding:0 0 12px}
.detail-tabs a{white-space:nowrap;text-decoration:none;font-size:14px;min-height:44px;display:flex;align-items:center}
.detail-profile{display:grid;gap:24px}
.detail-section-heading{display:flex;align-items:baseline;flex-wrap:wrap;gap:12px;margin-bottom:14px}
.detail-section-heading h2,.detail-panel h2{font-size:17px;margin:0}
.detail-section-heading>span{color:#76847c;font-size:13px}
.detail-contact-grid,.detail-panels{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:18px;align-items:start}
.detail-contact,.detail-panel{min-width:0;background:#fff;border:1px solid #dfe6df;border-radius:14px;padding:22px}
.detail-contact.is-primary{border-top:3px solid #28775f;padding-top:20px}
.detail-contact-heading h3{font-size:19px;line-height:1.5;margin:0 4px 0 0}
.detail-contact-heading{margin-bottom:18px}
.detail-panel h2{padding-bottom:14px;border-bottom:1px solid #edf0eb;margin-bottom:18px}
.detail-facts{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:18px 24px;margin:0}
.detail-facts>div{min-width:0}
.detail-facts dt{font-size:12px;color:#75827a;margin-bottom:6px}
.detail-facts dd{margin:0;font-size:14px;font-weight:400;color:#293d35;line-height:1.8;overflow-wrap:anywhere;white-space:pre-wrap}
.detail-facts .detail-wide{grid-column:1/-1}
.detail-empty{margin:0;padding:24px;background:#fff;border:1px dashed #dfe6df;border-radius:14px;color:#75827a;font-size:14px}
@media(max-width:1000px){.detail-contact-grid,.detail-panels{grid-template-columns:1fr}.detail-header h1{font-size:24px}}
@media(max-width:600px){.detail-header{align-items:flex-start;flex-direction:column;gap:14px}.detail-contact,.detail-panel{padding:18px}.detail-contact.is-primary{padding-top:16px}.detail-facts{grid-template-columns:1fr}.detail-tabs{max-width:100%}}
</style>
