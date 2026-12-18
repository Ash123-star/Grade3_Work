<script setup lang="ts">
import {computed,onMounted,ref,watch} from 'vue';import {useCrm,commandKey,RequestError,type Row} from './api';import {labels,options,enterprise} from './contract';import PeoplePicker from './PeoplePicker.vue';
const p=defineProps<{profile?:Row;editable?:string[];version?:number;refresh?:()=>Promise<Row|undefined>}>(),emit=defineEmits<{close:[];saved:[row:Row]}>();
const {call,run,error,busy}=useCrm(),key=commandKey(),review=!!p.editable,reason=ref(''),duplicate=ref(false),matches=ref<Row[]>([]),dirty=ref(false);
const dialog=ref<HTMLDialogElement>(),editor=ref<HTMLFormElement>();
onMounted(()=>dialog.value?.showModal());
function formValues(profile:Row={}):Row{return {tier:'NORMAL',...JSON.parse(JSON.stringify(profile)),owners:profile.owners??(profile.ownerId?[{id:profile.ownerId,name:profile.ownerName}]:[]),kind:profile.kind||'INDIVIDUAL',contacts:JSON.parse(JSON.stringify(profile.contacts||[])),tags:(profile.tags||[]).join('、')}}
function ownerNames(form:Row){return form.owners.map((o:Row)=>o.name).join('、')||'未指定'}
const baseline=ref(formValues(p.profile)),form=ref(formValues(p.profile));
const conflict=ref(false),comparison=ref<string[]>([]),version=ref(p.version??p.profile?.version);
const fieldErrors=ref<Record<string,string>>({});
watch(form,()=>{duplicate.value=false;matches.value=[]},{deep:true,flush:'sync'});
const fields=computed(()=>review?p.editable||[]:Object.keys(labels).filter(k=>!['ownerName','lastFollowUpAt','title','content'].includes(k)&&(p.profile||k!=='status')&&(form.value.kind==='ENTERPRISE'?!['gender','birthDate'].includes(k):!enterprise.includes(k))));
const groups=[
 ['基础身份与联系',['kind','name','gender','birthDate','phone','email','wechat','address']],
 ['商业属性',['source','tier','lifecycleStage','tags','externalId','status','note']],
 ['企业资料',['creditCode','industry','companyScale','website','companyProfile','contacts']],
 ['我方跟进负责人',['ownerId']],
] as const;
const visibleGroups=computed(()=>groups.map(([title,keys])=>({title,keys:keys.filter(k=>fields.value.includes(k))})).filter(g=>g.keys.length));
const limits:Record<string,number>={name:200,phone:32,email:200,wechat:64,address:255,creditCode:18,industry:64,website:255,companyProfile:1000,externalId:200,note:2000};
const contactLimits:Record<string,number>={name:100,role:100,phone:32,email:200,wechat:64,note:500};
const phone=/^(?:(?:\+?86[- ]?)?1[3-9]\d{9}|0\d{2,3}[- ]?\d{7,8}(?:-\d{1,6})?|\+[1-9][0-9 -]{6,30})$/;
const email=/^[^@\s]+@[^@\s]+\.[^@\s]+$/;
function tags(value:unknown){return String(value||'').split(/[,，、]/).map(s=>s.trim()).filter(Boolean)}
function fieldError(input:HTMLInputElement|HTMLTextAreaElement){
 const value=input.value.trim(),field=input.dataset.field;
 if(input.required&&!value)return '此项不能为空';
 if(!value)return '';
 if(field==='phone'&&!phone.test(value))return '请输入有效的电话';
 if(field==='email'&&!email.test(value))return '请输入有效的邮箱';
 if(field==='creditCode'&&!/^[0-9A-Z]{18}$/.test(value))return '信用代码须为 18 位大写字母或数字';
 if(field==='website'){
  try{if(!['http:','https:'].includes(new URL(value).protocol)||!/^https?:\/\//.test(value))return '请输入完整的 HTTP 或 HTTPS 地址'}
  catch{return '请输入完整的 HTTP 或 HTTPS 地址'}
 }
 if(field==='tags'){
  const values=tags(value);
  if(values.length>20||values.some(tag=>[...tag].length>30)||new Set(values).size!==values.length)return '最多 20 个不重复标签，每个不超过 30 字';
 }
 return '';
}
function validateField(input:unknown){
 if(!(input instanceof HTMLInputElement||input instanceof HTMLTextAreaElement))return;
 const message=fieldError(input);
 input.setCustomValidity(message);
 if(input.id)fieldErrors.value[input.id]=message;
}
function validate(){
 const controls=editor.value?.querySelectorAll<HTMLInputElement|HTMLTextAreaElement>('input,textarea');
 if(!controls)return false;
 for(const input of controls)validateField(input);
 const invalid=editor.value?.querySelector<HTMLInputElement|HTMLTextAreaElement|HTMLSelectElement>(':invalid:not(form):not(fieldset)');
 if(!invalid)return true;
 invalid.scrollIntoView({block:'center',behavior:'smooth'});
 invalid.focus({preventScroll:true});invalid.reportValidity();return false;
}
function primary(index:number|string){
 const selected=Number(index);
 if(form.value.contacts[selected].isPrimary)form.value.contacts.forEach((contact:Row,i:number)=>{if(i!==selected)contact.isPrimary=false});
}
function close(){if(!dirty.value||window.confirm('放弃未保存的修改？'))emit('close')}
async function compareLatest(){
 const draft=form.value,original=baseline.value;
 const latest=await p.refresh?.();
 if(!latest)return;
 const fresh=formValues(latest.customer);
 const changed=fields.value.filter(k=>(!review||latest.editableFields?.includes(k))&&JSON.stringify(draft[k])!==JSON.stringify(original[k]));
 const ids=(v:Row)=>JSON.stringify(v.owners.map((o:Row)=>o.id));
 if(!review&&ids(draft)!==ids(original)){changed.push('owners')}
 form.value={...fresh,...Object.fromEntries(changed.map(k=>[k,draft[k]]))};
 baseline.value=fresh;version.value=latest.expectedVersion;comparison.value=changed;
}
function displayValue(value:unknown){return typeof value==='object'?JSON.stringify(value):String(value??'未填写')}
function save(confirmed=false){if(conflict.value||!validate())return;void run(async()=>{const body:Row={};for(const k of fields.value){let v=form.value[k];if(k==='tags')v=tags(v);if(typeof v==='string')v=v.trim();if(v!==undefined&&(!review||JSON.stringify(v??'')!==JSON.stringify(p.profile?.[k]??(k==='tags'?[]:''))))body[k]=v}
 if(!review){body.ownerIds=form.value.owners.map((o:Row)=>o.id);body.ownerId=body.ownerIds[0]??null}
 if(review&&!Object.keys(body).length)throw new Error('没有实际修改');
 const path='/customers'+(p.profile?'/'+encodeURIComponent(p.profile.id):'');
 const payload=review?{expectedVersion:version.value,changeType:'PROFILE',reason:reason.value.trim(),changes:body}:p.profile?{...body,version:version.value}:{...body,...(confirmed?{confirmDuplicate:true}:{})};
 try{emit('saved',await call(path+(review?'/change-requests':''),payload,p.profile&&!review?'PUT':'POST',key(payload)))}
 catch(e){
  if(e instanceof RequestError&&['VERSION_CONFLICT','CONFLICT'].includes(e.code)&&p.refresh){conflict.value=true;comparison.value=[];await compareLatest();return}
  if(!(e instanceof RequestError)||e.code!=='CUSTOMER_POSSIBLE_DUPLICATE')throw e;
  duplicate.value=true;
  const terms=[...new Set([body.name,body.phone,body.email,body.creditCode].filter(Boolean))];
  const pages=await Promise.allSettled(terms.map(v=>call('/customers?search='+encodeURIComponent(v))));
  if(duplicate.value)matches.value=[...new Map(pages.flatMap(r=>r.status==='fulfilled'?r.value.items:[]).map((r:Row)=>[r.id,r])).values()];
 }
})}
</script>
<template><dialog ref="dialog" class="crm-editor" aria-labelledby="crm-profile-editor-title" @cancel.prevent="close">
<form ref="editor" novalidate @submit.prevent="save()" @input="dirty=true;validateField($event.target)" @change="dirty=true;validateField($event.target)">
<h2 id="crm-profile-editor-title">{{review?'提交信息修改申请':profile?'编辑客户':'新建客户'}}</h2>
<fieldset v-for="group in visibleGroups" :key="group.title"><legend>{{group.title}}</legend>
<div class="crm-grid"><template v-for="k in group.keys" :key="k"><PeoplePicker v-if="k==='ownerId'" v-model:owners="form.owners" @update:owners="dirty=true"/><fieldset v-else-if="k==='contacts'" class="crm-editor-contacts"><legend>企业联系人</legend><div v-for="(c,i) in form.contacts" :key="c.id||i" class="crm-grid crm-contact">
<label v-for="(s,f) in {name:'姓名',role:'职务',phone:'电话',email:'邮箱',wechat:'微信',note:'备注'}" :key="f">{{s}}<input v-model="c[f]" :data-field="f" :maxlength="contactLimits[f]" :inputmode="f==='phone'?'tel':f==='email'?'email':undefined" :required="f==='name'"></label><label>决策角色<select v-model="c.decisionRole"><option value="">未指定</option><option v-for="(s,v) in options.decisionRole" :key="v" :value="v">{{s}}</option></select></label><label><input type="checkbox" v-model="c.isPrimary" @change="primary(i)">主联系人</label><button type="button" @click="form.contacts.splice(i,1);dirty=true">移除联系人</button></div><button type="button" :disabled="form.contacts.length>=30" @click="form.contacts.push({name:'',isPrimary:false});dirty=true">新增联系人</button></fieldset>
<label v-else>{{labels[k]}}<select v-if="options[k]" v-model="form[k]" :disabled="k==='kind'&&!!profile"><option v-if="k!=='kind'&&k!=='tier'" value="">未选择</option><option v-for="(s,v) in options[k]" :key="v" :value="v">{{s}}</option></select><textarea v-else-if="['note','companyProfile'].includes(k)" v-model="form[k]" :data-field="k" :maxlength="limits[k]"/><input v-else :id="`profile-${k}`" :aria-label="labels[k]" v-model="form[k]" :data-field="k" :required="k==='name'" :maxlength="limits[k]" :aria-invalid="!!fieldErrors[`profile-${k}`]" :aria-describedby="fieldErrors[`profile-${k}`]?`profile-${k}-error`:undefined" :min="k==='birthDate'?'1900-01-01':undefined" :max="k==='birthDate'?'2100-12-31':undefined" :type="k==='birthDate'?'date':'text'" :inputmode="k==='phone'?'tel':k==='email'?'email':k==='website'?'url':undefined"><span v-if="fieldErrors[`profile-${k}`]" :id="`profile-${k}-error`" class="field-error" role="alert">{{fieldErrors[`profile-${k}`]}}</span></label></template></div></fieldset>
<label v-if="review">修改理由<textarea v-model.trim="reason" required/></label><p role="alert" v-if="error">{{error}}</p>
<section v-if="duplicate" class="duplicate-notice" aria-labelledby="duplicate-title">
<h3 id="duplicate-title" role="alert">可能已有同一客户</h3>
<div class="crm-actions"><RouterLink v-for="m in matches" :key="m.id" :to="'/crm/customers/'+encodeURIComponent(m.id)">{{m.name}} · 查看已有客户</RouterLink><button type="button" @click="duplicate=false">取消</button><button type="button" :disabled="busy" @click="save(true)">确认仍新建</button></div>
</section>
<section v-if="conflict" class="duplicate-notice" aria-label="版本核对">
<h3 role="alert">客户资料已由其他人更新</h3>
<dl v-for="k in comparison" :key="k"><dt>{{k==='owners'?labels.ownerId:labels[k]}}</dt><dd>服务器：{{k==='owners'?ownerNames(baseline):displayValue(baseline[k])}}</dd><dd>草稿：{{k==='owners'?ownerNames(form):displayValue(form[k])}}</dd></dl>
<button type="button" :disabled="busy" @click="conflict=false">已核对，继续编辑</button>
</section>
<div class="crm-actions"><button class="crm-button-primary" :disabled="busy||conflict">{{review?'提交审核':'保存客户'}}</button><button type="button" @click="close">取消</button></div></form></dialog></template>
<style scoped>
.field-error{color:#a32121;font-size:.875rem}
input[aria-invalid="true"]{border-color:#a32121}
.duplicate-notice{border-inline-start:3px solid #a15a09;padding-inline-start:.75rem;margin-block:1rem}
</style>
