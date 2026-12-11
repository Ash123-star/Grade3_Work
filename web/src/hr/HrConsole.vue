<script setup lang="ts">
import DetailDrawer from '../shared/DetailDrawer.vue';
import {nextTick,ref,onMounted,onBeforeUnmount} from 'vue';
import {Refresh} from '@element-plus/icons-vue';
import ContractDraftEditor from './ContractDraftEditor.vue';
import OrganizationPeoplePicker from '../shared/OrganizationPeoplePicker.vue';
type Row=Record<string,any>;
const props=defineProps<{token:string;employeeId?:string}>(),emit=defineEmits<{denied:[message:string];access:[value:Row|undefined]}>();
const error=ref(''), message=ref(''), busy=ref(false),formOpen=ref(false);
const capability=ref<Row|null>(null), people=ref<Row[]>([]), contracts=ref<Row[]>([]), total=ref(0), cursor=ref(0);
const staffSearch=ref(''), contractSearch=ref('');
const uploadKey=ref(0);
type Draft={employee_id:string;version:number;status:string;template_version:string;fields:Record<string,string>;[key:string]:any};
const draft=ref<Draft|null>(null);
const latestDraft=ref<Draft|null>(null);
const draftStatusLabel:Record<string,string>={DRAFT:'草稿',PENDING_SIGNATURE:'待签',SIGNED:'已签署',TERMINATED:'已终止'};
class HrRequestError extends Error { constructor(readonly status:number,message:string){super(message)} }
const reminders=ref<Row[]>([]), selected=ref<Row|null>(null), history=ref<Row[]>([]);
const detailHeading=ref<HTMLElement|null>(null), formHeading=ref<HTMLElement|null>(null);
const form=ref<Row>({employeeId:'',title:'',startsOn:'',endsOn:'',attachmentId:'',version:0}), editing=ref('');
let operation: AbortController | undefined;
let detailTrigger: HTMLElement | undefined;
let editTrigger: HTMLElement | undefined;
let mounted = true;
function closeDraft(){draft.value=null;latestDraft.value=null;}
function clearPrivate(){capability.value=null;people.value=[];contracts.value=[];reminders.value=[];selected.value=null;closeDraft();history.value=[];detailTrigger=undefined;cursor.value=0;total.value=0;reset();}
async function request<T>(path:string, init:RequestInit, decode:(response:Response)=>Promise<T>):Promise<T>{
  const signal=operation!.signal;
  const headers=new Headers(init.headers);
  headers.set('Authorization','Bearer '+props.token);
  const response=await fetch('/api'+path,{...init,headers,signal,cache:'no-store'});
  signal.throwIfAborted();
  if(!response.ok){
    const data=await response.json().catch(()=>null);
    signal.throwIfAborted();
    if(response.status===401){clearPrivate();emit('denied','登录已失效，请重新登录')}
    if(response.status===403){clearPrivate();emit('access',undefined)}
    throw new HrRequestError(response.status,data?.message ?? (response.status===403 ? '人事权限已撤销或不足' : '企业服务返回异常，请稍后重试'));
  }
  const data=await decode(response);
  signal.throwIfAborted();
  return data;
}
function api(path:string,method='GET',body?:unknown){
  return request(path,{method,headers:body?{'Content-Type':'application/json'}:undefined,body:body?JSON.stringify(body):undefined},r=>r.json());
}
async function act(fn:()=>Promise<void>){
  if(busy.value)return;
  const current=operation=new AbortController();
  busy.value=true;error.value='';message.value='';
  try{await fn();}catch(e){if(mounted&&!current.signal.aborted)error.value=e instanceof Error?e.message:'请求失败';}
  finally{if(operation===current){operation=undefined;busy.value=false;}}
}
async function load(next=cursor.value){
  const access=await api('/hr/me');
  if(access.admin!==true||access.manage!==true){clearPrivate();emit('access',undefined);throw new Error('仅管理账号可以访问员工档案');}
  const staff:Row[]=[];
  for(let offset=0;;offset+=100){const batch=await api('/hr/employees?cursor='+offset+'&limit=100');staff.push(...batch);if(batch.length<100)break;}
  const notifications=await api('/hr/reminders');
  const list=await api('/hr/contracts?cursor='+next+'&limit=20'+(props.employeeId?'&employeeId='+encodeURIComponent(props.employeeId):''));
  capability.value=access;emit('access',access);people.value=props.employeeId?staff.filter(p=>p.id===props.employeeId):staff;reminders.value=notifications;contracts.value=list.items;total.value=list.total;cursor.value=next;
}
function daysLabel(end:string){
  const day=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai'}).format(new Date());
  const days=(Date.parse(end.slice(0,10))-Date.parse(day))/86400000;
  return days<0?'已到期':days===0?'今日到期':days<=7?'7天内':days<=30?'30天内':'';
}
function scan(){void act(async()=>{const r=await api('/hr/reminders/run','POST');await load();message.value=`扫描完成，新增 ${r.queued} 条提醒`})}
function draftPath(employee:string){return '/hr/employees/'+encodeURIComponent(employee)+'/contract-draft';}
function openDraft(employee:string){void act(async()=>{draft.value=await api(draftPath(employee));});}
async function readDraft(path:string){
  try{return await api(path);}
  catch(e){if(e instanceof HrRequestError && e.status===404)closeDraft();throw e;}
}
function saveDraft(payload:Record<string,any>,version:number){void act(async()=>{
  if(!draft.value)return;
  const path=draftPath(draft.value.employee_id);
  const body:Record<string,any>={version,fields:payload.fields};
  const currentTitle=draft.value.title??'';
  if(payload.title!==undefined && payload.title!==currentTitle)body.title=payload.title;
  const currentStart=String(draft.value.starts_on??'').slice(0,10);
  const currentEnd=String(draft.value.ends_on??'').slice(0,10);
  if(payload.startsOn && payload.startsOn!==currentStart)body.startsOn=payload.startsOn;
  if(payload.endsOn && payload.endsOn!==currentEnd)body.endsOn=payload.endsOn;
  try{draft.value=await api(path,'PUT',body);}
  catch(e){
    if(e instanceof HrRequestError && e.status===404)closeDraft();
    if(!(e instanceof HrRequestError) || e.status!==409)throw e;
    latestDraft.value=await readDraft(path);
    throw new Error('草稿已被更新。你的输入已保留，请核对服务器版本。');
  }
  message.value='草稿已保存，尚未签署';
});}
function submitDraft(version:number){void act(async()=>{
  if(!draft.value)return;
  draft.value=await api(draftPath(draft.value.employee_id)+'/submit','POST',{version});
  await load();message.value='合同已转待签，同版 Word/PDF 已生成并锁定';
});}
async function uploadContractFile(file:File){
  const body=new FormData();body.append('file',file);
  return await request('/attachments',{method:'POST',body},r=>r.json());
}
function signDraft(payload:Record<string,any>,version:number){void act(async()=>{
  if(!draft.value)return;
  const body:Record<string,any>={version,signedOn:payload.signedOn};
  if(payload.file instanceof File)body.attachmentId=(await uploadContractFile(payload.file)).id;
  draft.value=await api(draftPath(draft.value.employee_id)+'/sign','POST',body);
  await load();message.value='合同已确认签署并归档';
});}
function terminateDraft(version:number,reason:string,effectiveOn:string){void act(async()=>{
  if(!draft.value)return;
  draft.value=await api(draftPath(draft.value.employee_id)+'/terminate','POST',{version,reason,effectiveOn});
  await load();message.value='合同已终止，到期提醒已停止';
});}
function downloadAttachment(id:string,filename:string){void act(async()=>{
  const blob=await request('/attachments/'+id,{},r=>r.blob());
  const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;a.download=filename;a.click();
  setTimeout(()=>URL.revokeObjectURL(url),1000);
});}
function reset(){formOpen.value=false;editTrigger=undefined;uploadKey.value++;editing.value='';form.value={employeeId:props.employeeId??'',title:'',startsOn:'',endsOn:'',attachmentId:'',version:0};}
async function cancelEdit(){
  const trigger=editTrigger;
  reset();
  await nextTick();
  if(trigger?.isConnected)trigger.focus();
}
function reveal(heading:HTMLElement|null){
  heading?.focus({preventScroll:true});
  heading?.scrollIntoView({block:'start'});
}
async function upload(event:Event){const file=(event.target as HTMLInputElement).files?.[0];if(!file)return;await act(async()=>{form.value.attachmentId='';const b=new FormData();b.append('file',file);const data=await request('/attachments',{method:'POST',body:b},r=>r.json());form.value.attachmentId=data.id;message.value='附件已上传，请保存合同完成归档';});}
async function save(){await act(async()=>{await api('/hr/contracts'+(editing.value?'/'+editing.value:''),editing.value?'PUT':'POST',form.value);reset();await load();message.value='合同已归档';});}
async function view(id:string,event:MouseEvent){
  const trigger=event.currentTarget as HTMLElement;
  await act(async()=>{
    selected.value=null;history.value=[];detailTrigger=undefined;
    const contract=await api('/hr/contracts/'+id);
    const revisions=await api('/hr/contracts/'+id+'/history');
    selected.value=contract;history.value=revisions;detailTrigger=trigger;
    await nextTick();
    if(mounted)reveal(detailHeading.value);
  });
}
async function closeDetail(){
  const trigger=detailTrigger;
  selected.value=null;history.value=[];detailTrigger=undefined;
  await nextTick();
  if(trigger?.isConnected)trigger.focus();
}
async function edit(row:Row,event:MouseEvent){
  const trigger=event.currentTarget as HTMLElement;
  await act(async()=>{
    const d=await api('/hr/contracts/'+row.id);
    editing.value=d.id;editTrigger=trigger;formOpen.value=true;
    form.value={employeeId:d.employee_id,title:d.title,startsOn:String(d.starts_on).slice(0,10),endsOn:String(d.ends_on).slice(0,10),attachmentId:d.attachment_id,version:d.version};
    await nextTick();
    if(mounted)reveal(formHeading.value);
  });
}
async function download(row:Row){await act(async()=>{const blob=await request('/attachments/'+row.attachment_id,{},r=>r.blob());const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;a.download='合同附件';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);});}
async function duties(person:Row){await act(async()=>{await api('/hr/employees/'+person.id+'/duties','PUT',{duties:person.duties,version:person.duties_version});await load();message.value='职责已保存';});}
async function page(delta:number){await act(()=>load(Math.max(0,cursor.value+delta)));}
onMounted(()=>act(load));
onBeforeUnmount(()=>{mounted=false;operation?.abort();});
</script>
<template><main class="hr-shell" :aria-busy="busy"><header class="hr-header"><h1>员工档案与合同</h1><div class="hr-actions"><button aria-label="刷新" title="刷新" :disabled="busy" @click="act(load)"><Refresh aria-hidden="true"/></button></div></header>
<p v-if="error&&!draft&&!selected&&!formOpen" role="alert">{{error}}</p><p v-if="message&&!draft" role="status">{{message}}</p>
<template v-if="capability">
<section v-if="!employeeId" class="hr-panel"><div class="hr-panel-head"><h2>我的合同提醒（{{reminders.length}}）</h2><button v-if="capability.admin" :disabled="busy" @click="scan">立即检查到期提醒</button></div><p v-if="!reminders.length" class="hr-muted">暂无到期提醒</p><div v-else class="hr-reminder-list"><p v-for="n in reminders" :key="n.id" class="hr-reminder-row"><button :disabled="busy" @click="view(n.object_id,$event)">{{n.title}} · 到期日 <time>{{String(n.ends_on).slice(0,10)}}</time> <span class="hr-pill">{{daysLabel(String(n.ends_on))}}</span></button></p></div></section>
<section class="hr-panel">
  <div class="hr-panel-head"><h2>员工档案</h2><input v-model.trim="staffSearch" class="hr-filter" type="search" aria-label="筛选员工档案" placeholder="按姓名或部门快速筛选…"></div>
  <p v-if="!people.length" class="hr-muted">暂无员工</p>
  <div v-else class="hr-card-grid">
  <article v-for="p in people.filter(item => !staffSearch || `${item.name ?? ''}${item.department_name ?? ''}`.toLowerCase().includes(staffSearch.toLowerCase()))" :key="p.id">
    <div class="hr-card-top"><h3>{{ p.name }}</h3><span class="hr-pill" :class="{ muted: p.status !== 'ACTIVE' }">{{ p.status === 'ACTIVE' ? '在职' : '未启用' }}</span></div>
    <p class="hr-meta">部门：{{ p.department_name || '未分配' }} · 岗位：{{ ({NONE:'未设置',GENERAL_MANAGER:'总经理',DEPUTY_GENERAL_MANAGER:'副总经理'} as Record<string,string>)[p.business_position] ?? p.business_position }}</p>
    <label>工作职责<textarea v-model="p.duties" :readonly="!capability.manage || busy" maxlength="4000"/></label>
    <button v-if="capability.manage" :disabled="busy" @click="duties(p)">保存职责</button>
    <p v-if="p.contract_draft_version" class="hr-meta">合同：{{ draftStatusLabel[p.contract_draft_status] || p.contract_draft_status }}</p>
    <button v-if="p.contract_draft_version && draft?.employee_id!==p.id" :disabled="busy||!!draft" @click="openDraft(p.id)">{{ p.contract_draft_status && p.contract_draft_status!=='DRAFT' ? '查看合同' : '填写合同草稿' }}</button>
    <DetailDrawer v-if="draft?.employee_id===p.id && draft" :title="p.name+' · 合同管理'" :busy="busy" @close="closeDraft"><p v-if="error" role="alert">{{error}}</p><p v-if="message" role="status">{{message}}</p><ContractDraftEditor :key="`${p.id}:${draft.version}`"
      :draft="draft" :latest="latestDraft" :busy="busy" @save="saveDraft" @submit="submitDraft" @sign="signDraft"
      @terminate="terminateDraft" @download="downloadAttachment" @close="closeDraft" @compared="latestDraft=null;error=''"/></DetailDrawer>
  </article>
  </div>
</section>
<button v-if="capability.manage" @click="reset();editTrigger=$event.currentTarget as HTMLElement;formOpen=true">归档合同</button>
<dialog v-if="capability.manage&&formOpen" :ref="el=>{const d=el as HTMLDialogElement|null;if(d&&!d.open)d.showModal()}" aria-labelledby="contract-editor" @cancel.prevent="!busy&&cancelEdit()" class="contract-drawer">
  <div class="hr-panel-head"><h2 id="contract-editor" ref="formHeading" tabindex="-1">{{ editing ? '修订合同' : '归档合同' }}</h2></div><p v-if="error" role="alert">{{error}}</p>
  <form @submit.prevent="save">
    <fieldset :disabled="busy">
      <OrganizationPeoplePicker v-model="form.employeeId" label="合同归属员工" :people="people" allow-inactive/>
      <label>合同名称<input v-model="form.title" maxlength="200" required></label>
      <div class="hr-date-row">
      <label>开始日期<input v-model="form.startsOn" type="date" required></label>
      <label>到期日期<input v-model="form.endsOn" type="date" :min="form.startsOn" required></label>
      </div>
      <label v-if="!editing">合同专用附件<input :key="uploadKey" type="file" @change="upload"></label>
      <p v-if="form.attachmentId" class="hr-ready">附件已就绪</p>
      <button :disabled="!form.attachmentId || !form.employeeId">保存合同</button>
      <button type="button" @click="cancelEdit">取消</button>
    </fieldset>
  </form>
</dialog>
<DetailDrawer v-if="selected" :title="'合同记录'" @close="closeDetail"><p v-if="error" role="alert">{{error}}</p><section class="hr-panel hr-detail-panel"><div class="hr-panel-head"><h2 ref="detailHeading" tabindex="-1">合同详情：{{selected.title}}</h2><span class="hr-pill">v{{selected.version}}</span></div><p class="hr-meta">{{selected.starts_on}} 至 {{selected.ends_on}}</p><button :disabled="busy" @click="download(selected)">下载此合同</button><h3>修订记录</h3><p v-for="v in history" :key="v.version" class="hr-history-row">版本 {{v.version}} · {{v.snapshot.title}} · {{v.snapshot.starts_on}} 至 {{v.snapshot.ends_on}}</p><button :disabled="busy" @click="closeDetail">关闭详情</button></section></DetailDrawer>
<section class="hr-panel"><div class="hr-panel-head"><h2>已归档合同（{{total}}）</h2><input v-model.trim="contractSearch" class="hr-filter" type="search" aria-label="筛选已归档合同" placeholder="按合同名称或员工筛选…"></div><p v-if="!contracts.length" class="hr-muted">暂无合同</p><div v-else class="hr-card-grid"><article v-for="c in contracts.filter(item => !contractSearch || `${item.title ?? ''}${item.employee_name ?? ''}`.toLowerCase().includes(contractSearch.toLowerCase()))" :key="c.id"><h3><span>{{c.title}}</span> <span class="hr-pill" :class="{ muted: c.status === 'TERMINATED' }">{{ c.status === 'TERMINATED' ? '已终止' : '已签署' }}</span></h3><p class="hr-meta">{{c.employee_name}} · {{String(c.starts_on).slice(0,10)}} 至 {{String(c.ends_on).slice(0,10)}}</p><div class="hr-card-actions"><button :disabled="busy" @click="view(c.id,$event)">查看详情</button><button :disabled="busy" @click="download(c)">下载合同</button><button v-if="capability.manage && c.status !== 'TERMINATED'" :disabled="busy" @click="edit(c,$event)">修订</button></div></article></div><div class="hr-pager"><button :disabled="busy||cursor===0" @click="page(-20)">上一页</button><button :disabled="busy||cursor+20>=total" @click="page(20)">下一页</button></div></section>
</template></main></template>
<style scoped>
.contract-drawer{margin:0 0 0 auto;width:min(480px,100%);height:100dvh;max-height:100dvh;border:0;padding:24px}.contract-drawer::backdrop{background:#12282266}
@keyframes hrFadeUp{from{opacity:0;transform:translateY(6px)}to{opacity:1;transform:translateY(0)}}
.hr-shell{max-width:1180px;margin:auto;padding:28px 24px 48px;color:#263b37;overflow-wrap:anywhere}
.hr-header,.hr-actions,.hr-category,.hr-brand,.hr-panel-head,.hr-card-top,.hr-card-actions,.hr-pager{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.hr-header{justify-content:space-between;background:#fffefa;border:1px solid #e1e8e0;border-radius:16px;padding:18px 22px;box-shadow:0 4px 18px #263b3708;position:sticky;top:12px;z-index:4;backdrop-filter:blur(10px)}
.hr-mark{display:grid;place-items:center;width:44px;height:44px;border-radius:13px;background:#28775f;color:#fff9ed;font-size:24px;font-weight:800;flex-shrink:0}
.hr-header h1{margin:2px 0 0;font-size:23px;letter-spacing:-.4px;line-height:1.3}.hr-category{font-size:11px;letter-spacing:1.4px;font-weight:700;color:#6f8a7e}.hr-category svg,.hr-actions svg{width:17px;height:17px}
.hr-actions button{display:inline-grid;place-items:center;width:44px;height:44px;padding:0;margin:0}
.hr-nav-pill{display:inline-flex;align-items:center;min-height:44px;padding:0 14px;border:1px solid #dce4df;border-radius:10px;background:#f8fbf8;color:#25654c;font-size:13px;font-weight:600;text-decoration:none;transition:background .18s,border-color .18s,transform .12s}
.hr-nav-pill:hover{background:#e5f0e8;border-color:#b8d2c2}
.hr-panel,.hr-auth-card{margin-top:20px;padding:24px;background:#fff;border:1px solid #e1e8e0;border-radius:16px;box-shadow:0 4px 20px #263b3706;animation:hrFadeUp .24s cubic-bezier(.22,1,.36,1)}
.hr-auth-card{max-width:480px;margin:40px auto 0;background:#fffef9;padding:32px 28px}
.hr-eyebrow{margin:0 0 8px;font-size:11px;letter-spacing:2px;font-weight:700;color:#6f8a7e}
.hr-muted{color:#718078;font-size:13px;margin:4px 0 10px}.hr-meta{color:#62756c;font-size:13px;margin:6px 0 12px}
.hr-panel-head{justify-content:space-between;margin-bottom:14px}.hr-panel-head h2{margin:0;font-size:18px;letter-spacing:-.2px}
.hr-count{font-size:12px;font-weight:600;color:#25654c;background:#e5f0e8;border-radius:8px;padding:3px 10px}
.hr-pill{font-size:11px;font-weight:600;border-radius:7px;padding:4px 9px;background:#eaf4ed;color:#39734e;white-space:nowrap}
.hr-pill.muted{background:#f6f0e5;color:#987844}
.hr-filter{max-width:280px;min-height:42px;font-size:13px;background:#fbfcfa}
.hr-card-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(100%,320px),1fr));gap:14px}
.hr-shell h2[tabindex]{scroll-margin-top:96px}.hr-shell time{white-space:nowrap}
.hr-shell article{padding:18px;background:#fffefa;border:1px solid #e4ebe3;border-radius:14px;margin:0;transition:border-color .18s,box-shadow .18s,transform .18s}
.hr-shell article:hover{border-color:#bfd4c6;box-shadow:0 6px 18px #263b370a;transform:translateY(-1px)}
.hr-shell article h3{margin:0;font-size:16px;color:#223733}
.hr-card-top{justify-content:space-between}.hr-card-actions{gap:8px;margin-top:8px}.hr-card-actions button{margin:0}
.hr-reminder-list{display:flex;flex-wrap:wrap;gap:8px}.hr-reminder-row{margin:0}.hr-reminder-row button{margin:0;background:#f4f8f4;border-color:#d4e2d8;color:#255b46}
.hr-detail-panel{background:#fffef9;border-color:#cfe0d4}.hr-history-row{padding:10px 12px;border-radius:10px;background:#f4f7ef;font-size:13px;margin:8px 0}
.hr-ready{display:inline-block;padding:4px 10px;border-radius:8px;background:#e8f3eb;color:#2f6b48;font-size:12px;font-weight:600}
.hr-date-row{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,180px),1fr));gap:12px}
.hr-shell form{max-width:560px}.hr-shell fieldset{border:0;margin:0;padding:0;min-width:0}.hr-shell label{display:flex;flex-direction:column;gap:6px;margin:12px 0;font-size:13px;font-weight:600}
.hr-shell input,.hr-shell select,.hr-shell textarea{box-sizing:border-box;min-height:44px;width:100%;min-width:0;padding:10px 12px;border:1px solid #d5dfd9;border-radius:10px;background:#fff;color:inherit;font:inherit;font-weight:400;transition:border-color .18s,box-shadow .18s}
.hr-shell input:focus,.hr-shell select:focus,.hr-shell textarea:focus{border-color:#448a75;box-shadow:0 0 0 3px #73b59f28;outline:none}
.hr-shell button{min-height:44px;border:1px solid #dce4df;border-radius:10px;background:#fff;color:#344c44;margin:0 8px 8px 0;padding:8px 16px;cursor:pointer;font-weight:500;transition:background .18s cubic-bezier(.22,1,.36,1),border-color .18s,box-shadow .18s,transform .12s}
.hr-shell button:hover:not(:disabled){background:#edf5ef;border-color:#bfd4c6}
.hr-shell button:active:not(:disabled){transform:scale(.985)}
.hr-shell button:disabled{opacity:.5;cursor:not-allowed}.hr-shell button[type=submit],.hr-shell form button:not([type]){background:#28775f;border-color:#28775f;color:#fff;font-weight:600;box-shadow:0 2px 8px #28775f22}
.hr-shell button[type=submit]:hover:not(:disabled),.hr-shell form button:not([type]):hover:not(:disabled){background:#1e614c;box-shadow:0 6px 16px #28775f2e}
.hr-shell [role=alert]{color:#a14b37;background:#fff0ec;border:1px solid #f5d6cc}.hr-shell [role=status]{color:#3d7450;background:#e8f3eb;border:1px solid #cce2d0}.hr-shell [role=alert],.hr-shell [role=status]{padding:13px 16px;border-radius:10px;font-size:13px;margin-top:16px;animation:hrFadeUp .2s cubic-bezier(.22,1,.36,1)}
.hr-shell textarea{min-height:76px;resize:vertical}.hr-shell :focus-visible{outline:3px solid #448a75;outline-offset:2px}
.hr-pager{margin-top:16px;justify-content:flex-end}.hr-pager button{margin:0}
@media(max-width:600px){.hr-shell{padding:14px 12px 32px}.hr-header{position:static;padding:14px 16px}.hr-header h1{font-size:20px}.hr-panel{padding:16px}.hr-filter{max-width:100%}.hr-shell article{padding:14px}}
@media(prefers-reduced-motion:reduce){*{animation:none!important;transition:none!important}}
</style>
<style>
html,body{margin:0;font-family:"Microsoft YaHei","PingFang SC",system-ui,sans-serif;background:#f7f9f7;color:#263b37}
</style>
