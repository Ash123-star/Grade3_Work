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
const selectedOrder=ref<Row>(),selectedOrderId=ref('');
const profileFields=computed(()=>Object.entries(data.value?.customer??{}).filter(([field])=>labels[field]&&field!=='contacts'));
const directoryQuery=Object.fromEntries(directoryKeys.filter(k=>typeof route.query[k]==='string').map(k=>[k,route.query[k]]));
const contactLabels={role:'职务',phone:'电话',email:'邮箱',wechat:'微信号',note:'备注'};
let key=commandKey();
async function load(){data.value=undefined;data.value=await call(base)}
async function page(n:number){rows.value=[];selectedOrder.value=undefined;selectedOrderId.value='';const r=await call((tab==='orders'?'/commerce/orders':'/offline-deliveries')+'?'+new URLSearchParams({customerId:p.id,limit:'20',cursor:String(n)}));rows.value=r.items;offset.value=n;total.value=r.total}
function openOrder(externalOrderId:string){void run(async()=>{
 if(selectedOrder.value&&selectedOrderId.value===externalOrderId){selectedOrder.value=undefined;selectedOrderId.value='';return}
 selectedOrder.value=undefined;selectedOrderId.value=externalOrderId;
 const {items}=await call<{items:Row[]}>('/commerce/orders?'+new URLSearchParams({customerId:p.id,externalOrderId,limit:'1'}));
 selectedOrder.value=items.find(r=>r.externalOrderId===externalOrderId);
 if(!selectedOrder.value)throw new Error('此客户暂无该订单或已取消关联');
})}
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
<template><RouterLink :to="{path:'/crm',query:directoryQuery}">返回目录</RouterLink><p v-if="error" role="alert">{{error}}</p><p v-if="notice" role="status">{{notice}}</p>
<template v-if="data"><header><h1>{{data.customer.name||'客户 #'+id}}</h1><div class="crm-actions"><span v-for="k in ['kind','tier','lifecycleStage','lastFollowUpAt'].filter(k=>data!.customer[k])" :key="k">{{show(k,data.customer[k])}}</span></div></header>
<nav class="crm-actions workspace-nav"><RouterLink v-for="(label,k) in tabs" :key="k" :aria-current="k===tab?'page':undefined" :to="{path:route.path,query:{...directoryQuery,tab:k}}">{{label}}</RouterLink></nav>
<section v-if="tab==='profile'"><dl class="crm-facts"><template v-for="[field,value] in profileFields" :key="field"><div><dt>{{labels[field]}}</dt><dd>{{show(field,value)}}</dd></div></template></dl>
<section v-if="data.customer.kind!=='INDIVIDUAL'&&Array.isArray(data.customer.contacts)"><h2>企业联系人</h2><p v-if="!data.customer.contacts.length">暂无可见联系人</p>
<article v-for="contact in data.customer.contacts" :key="contact.id" class="crm-contact"><h3>{{contact.name}} <span v-if="contact.isPrimary" class="crm-status">主联系人</span><span v-if="contact.decisionRole" class="crm-status">{{show('decisionRole',contact.decisionRole)}}</span></h3>
<dl class="crm-facts"><template v-for="(label,field) in contactLabels" :key="field"><div v-if="contact[field]"><dt>{{label}}</dt><dd>{{contact[field]}}</dd></div></template></dl></article></section>
<button v-if="founder||(active&&data.editableFields?.length)" @click="editing=true">{{founder?'编辑资料':'提交信息修改申请'}}</button>
<ProfileEditor v-if="editing" :profile="data.customer" :version="data.expectedVersion" :editable="founder?undefined:data.editableFields" @saved="saved" @close="editing=false"/></section>
<section v-else-if="tab==='entries'"><h2>补充条目</h2><p v-if="!data.entries.length">暂无可见条目</p><article v-for="e in data.entries" :key="e.id"><h3>{{e.title}}</h3><p>{{e.content}}</p><button v-if="active" @click="entry={...e};reason=''">{{founder?'编辑条目':'申请修改条目'}}</button></article><button v-if="active" @click="entry={title:'',content:''};reason=''">{{founder?'新增条目':'提议新增补充条目'}}</button>
<form v-if="entry" @submit.prevent="saveEntry"><label>标题<input v-model.trim="entry.title" required maxlength="100"></label><label>内容<textarea v-model.trim="entry.content" required maxlength="4000"/></label><label v-if="!founder">修改理由<textarea required v-model.trim="reason"/></label><button :disabled="busy">{{founder?'保存条目':'提交审核'}}</button><button type="button" @click="entry=undefined">取消</button></form></section>
<Grants v-else-if="tab==='grants'&&founder" :id="id" :data="data" @saved="run(load)"/>
<section v-else-if="tab==='progress'"><h2>跟进备注</h2><form v-if="active" @submit.prevent="progress"><div class="crm-grid"><label>跟进方式<select v-model="method"><option v-for="(s,v) in options.followUpType" :value="v">{{s}}</option></select></label><label>阶段<input v-model.trim="stage" required maxlength="100" list="stages"><datalist id="stages"><option>初次联系</option><option>需求确认</option><option>服务回访</option></datalist></label><label>下次跟进时间<input type="datetime-local" v-model="next"></label></div><label>跟进内容<textarea v-model.trim="note" maxlength="1000"/></label><label @dragover.prevent @drop.prevent="selectFiles($event.dataTransfer?.files??null)">跟进附件<input type="file" multiple :disabled="busy" @change="selectFiles(($event.target as HTMLInputElement).files);($event.target as HTMLInputElement).value=''"></label><ul><li v-for="(u,i) in uploads">{{u.file.name}} {{u.id?'已上传':''}} <button type="button" :disabled="busy" @click="uploads.splice(i,1)">移除</button></li></ul><p>提交后不可修改或删除，不改变正式档案。</p><button :disabled="busy">{{busy?'正在保存 '+uploaded+'/'+uploads.length:'保存跟进'}}</button></form>
<article v-for="r in data.progress" :key="r.id"><h3>{{r.stage}} · {{show('followUpType',r.followUpType)}}</h3><time>{{r.createdAt}}</time><p>{{r.note}}</p><p v-if="r.nextFollowUpAt">下次跟进：{{r.nextFollowUpAt}}</p><button v-for="f in r.attachments" @click="attachment(f)">{{f.filename}}</button></article></section>
<Membership v-else-if="tab==='membership'" :base="base" :data="data" @saved="run(load)"/>
<template v-else-if="tab==='orders'||tab==='deliveries'"><h2>{{tabs[tab]}}</h2><p v-if="!busy&&!rows.length">暂无记录</p>
<template v-if="tab==='orders'"><article v-for="r in rows" :key="r.externalOrderId"><button :disabled="busy" :aria-expanded="selectedOrderId===r.externalOrderId&&!!selectedOrder" @click="openOrder(r.externalOrderId)">{{r.externalOrderId}} · {{r.status}}</button>
<p v-if="selectedOrderId===r.externalOrderId&&selectedOrder">原始订单金额 {{selectedOrder.amount}} {{selectedOrder.currency}} · {{selectedOrder.orderedAt}} · 导入批次 {{selectedOrder.importId}} · 第 {{selectedOrder.sourceRow}} 行</p></article></template>
<template v-else><details v-for="r in rows" :key="r.id"><summary>{{r.title}} · {{r.businessDate}}</summary><p>{{r.ownerName}} · {{(r.participantDetails||[]).map((v:Row)=>v.name).join('、')}} · {{r.activityStatus}} / {{r.deliveryStatus}}</p></details></template>
<button v-if="offset" @click="run(()=>page(offset-20))">上一页</button><button v-if="offset+20<total" @click="run(()=>page(offset+20))">下一页</button></template>
<Reviews v-else-if="tab==='reviews'" :customer="id"/></template></template>
