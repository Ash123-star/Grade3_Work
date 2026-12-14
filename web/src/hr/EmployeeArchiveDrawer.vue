<script setup lang="ts">
import {computed,onBeforeUnmount,onMounted,ref} from 'vue';
import {Close,Download,Edit,Printer} from '@element-plus/icons-vue';
import {request,RequestError,type Row} from '../crm/api';
import {profileDocument,contractDocument,wordBlob,downloadBlob,printDocument} from './employee-documents';
import DocumentPreviewer from './DocumentPreviewer.vue';
import DetailDrawer from '../shared/DetailDrawer.vue';
import HrConsole from './HrConsole.vue';
const props=defineProps<{token:string;employeeId:string}>();
const emit=defineEmits<{close:[];edit:[row:Row];denied:[message:string]}>();
const dialog=ref<HTMLDialogElement>(),viewer=ref<InstanceType<typeof DocumentPreviewer>>();
const data=ref<Row>(),person=computed(()=>data.value?.employee),duties=ref(''),selected=ref('basic');
const file=computed<Row|undefined>(()=>data.value?.files.find((f:Row)=>f.id===selected.value));
const draft=ref<Row>(),management=ref(false),error=ref(''),busy=ref(false);
const life=new AbortController(),id=encodeURIComponent(props.employeeId);
const states:Record<string,string>={ACTIVE:'已启用',DISABLED:'已停用',PENDING:'待确认',EMPLOYEE:'员工',ADMIN:'管理员',FOUNDER:'创始人',DIRECTOR:'部门负责人',LEADER:'团队长',NONE:'普通岗位',GENERAL_MANAGER:'总经理',DEPUTY_GENERAL_MANAGER:'分管副总'};
let cleanup:(()=>void)|undefined;
const doc=computed(()=>{
  if(file.value?.source==='DRAFT'&&draft.value)return contractDocument(draft.value);
  if(file.value?.source!=='BASIC'||!data.value)return;
  const p=person.value;
  return {...profileDocument({...p,department:{name:p.department},team:{name:p.team_name}},{...p,duties:data.value.duties}),title:'员工基本信息表'};
});
async function run(action:()=>Promise<void>){
  if(busy.value)return;
  busy.value=true;error.value='';
  try{await action()}catch(e){
    if(e instanceof RequestError&&e.status===401)emit('denied',e.message);
    if(e instanceof RequestError&&[403,404].includes(e.status))data.value=undefined;
    error.value=e instanceof Error?e.message:'读取失败';
  }finally{busy.value=false}
}
async function load(){
  const result=await request(`/admin/console/employees/${id}/archive`,props.token,life.signal);
  data.value=result;duties.value=result.duties;selected.value='basic';draft.value=undefined;
}
function save(){
  void run(async()=>{
    await request(`/hr/employees/${id}/duties`,props.token,life.signal,{duties:duties.value,version:data.value?.dutiesVersion},'PUT');
    await load();
  });
}
async function choose(){
  draft.value=undefined;
  if(file.value?.source==='DRAFT')draft.value=await request(`/hr/employees/${id}/contract-draft`,props.token,life.signal);
}
function exportFile(print=false){
  void run(async()=>{
    if(file.value?.source!=='BASIC'&&file.value?.source!=='DRAFT'){await viewer.value?.download();return}
    if(file.value.source==='BASIC'){
      const unsaved=duties.value!==data.value?.duties;
      const result=await request(`/admin/console/employees/${id}/archive`,props.token,life.signal);
      if(unsaved&&result.dutiesVersion!==data.value?.dutiesVersion)throw Error('职责已更新，请先核对未保存的修改');
      data.value=result;
      if(!unsaved)duties.value=result.duties;
    }else await choose();
    if(!doc.value)return;
    if(print){cleanup?.();cleanup=printDocument(doc.value);return}
    const blob=await wordBlob(doc.value);life.signal.throwIfAborted();
    downloadBlob(blob,person.value.name+'-'+doc.value.title+'.docx');
  });
}
onMounted(()=>{dialog.value?.showModal();void run(load)});
onBeforeUnmount(()=>{life.abort();cleanup?.();dialog.value?.close()});
</script>
<template>
  <dialog ref="dialog" class="workspace archive" aria-label="员工档案" @cancel.prevent="emit('close')">
    <header class="toolbar">
      <div><h2>{{person?.name||'员工档案'}}</h2><small v-if="person">{{[person.department,person.account].filter(Boolean).join(' · ')}}</small></div>
      <button v-if="person" aria-label="编辑资料" title="编辑资料" :disabled="busy" @click="emit('edit',{...person,has_id_card:person.hasIdCard})"><Edit/><span>编辑资料</span></button>
      <button v-if="file" aria-label="下载当前文件" title="下载当前文件" :disabled="busy" @click="exportFile()"><Download/><span>下载当前文件</span></button>
      <button aria-label="关闭档案" title="关闭" @click="emit('close')"><Close/></button>
    </header>
    <p v-if="error" class="alert error" role="alert">{{error}}</p>
    <p v-if="busy" role="status">正在处理…</p>
    <div v-if="person&&data" class="columns">
      <aside>
        <h2>基本信息</h2>
        <dl>
          <dt>手机号</dt><dd>{{person.phone}}</dd>
          <dt>性别</dt><dd>{{person.gender||'未录入'}}</dd>
          <dt>年龄</dt><dd>{{person.age??'未录入'}}</dd>
          <dt>身份证号</dt><dd>{{person.maskedIdCard||'未录入'}}</dd>
          <dt>账号状态</dt><dd>{{states[person.status]}}</dd>
        </dl>
        <h2>组织关系</h2>
        <dl>
          <dt>部门</dt><dd>{{person.department||'未分配'}}</dd>
          <dt>组</dt><dd>{{person.team_name||'未分配'}}</dd>
          <dt>直属上级</dt><dd>{{person.manager_name||'未指定'}}</dd>
          <dt>系统角色</dt><dd>{{states[person.role]||person.role}}</dd>
          <dt>业务职位</dt><dd>{{states[person.business_position]||'普通岗位'}}</dd>
        </dl>
        <label>工作职责<textarea rows="5" v-model="duties" :disabled="busy"/></label>
        <button class="primary" :disabled="busy||!duties.trim()||duties===data.duties" @click="save">保存职责</button>
      </aside>
      <section>
        <div class="line"><h2>档案文件</h2><button @click="management=true" :disabled="busy">编辑与归档</button></div>
        <label>当前文件<select v-model="selected" :disabled="busy" @change="run(choose)">
          <option v-for="f in data.files" :key="f.id" :value="f.id">{{f.source==='DRAFT'?'未签草稿 · ':''}}{{f.title}}{{f.startsOn?' · '+f.startsOn:''}}</option>
        </select></label>
        <small v-if="!data.files.some((f:Row)=>['ARCHIVE','INTAKE'].includes(f.source))">暂无归档合同</small>
        <article v-if="doc" class="sheet">
          <div class="line"><h2>{{doc.title}}</h2><button title="打印" aria-label="打印" :disabled="busy" @click="exportFile(true)"><Printer/></button></div>
          <small>{{doc.subtitle}}</small>
          <section v-for="s in doc.sections" :key="s.label"><h3>{{s.label}}</h3><p>{{s.text}}</p></section>
        </article>
        <template v-else-if="file?.attachmentId&&file.source!=='DRAFT'">
          <p>{{file.filename}} · {{file.startsOn}} 至 {{file.endsOn}}</p>
          <DocumentPreviewer ref="viewer" :key="file.id" :file="file" :token="token" @denied="emit('denied',$event)" @revoked="emit('close')"/>
        </template>
      </section>
    </div>
    <DetailDrawer v-if="management" title="编辑与归档" @close="management=false;run(load)">
      <HrConsole :token="token" :employee-id="employeeId" @denied="emit('denied',$event)" @access="v=>{if(!v)emit('close')}"/>
    </DetailDrawer>
  </dialog>
</template>
<style scoped>
.archive{margin:0 0 0 auto;width:940px;height:100dvh;max-height:100dvh;animation:slide 240ms var(--ease-spring);scroll-padding-top:88px}
.archive .toolbar{position:sticky;top:0;z-index:1;flex-wrap:nowrap}
.toolbar>div{min-width:0}.toolbar h2,.toolbar small{display:block;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.toolbar button{flex:none}
@keyframes slide{from{transform:translateX(28px);opacity:0}}
.columns{display:grid;grid-template-columns:300px minmax(0,1fr)}
aside,.columns>section{padding:22px;min-width:0}
aside,.sheet{background:white}.sheet{margin-top:16px;padding:28px;box-shadow:var(--shadow-card)}
.sheet h3{font-size:13px;color:var(--text-secondary);margin-top:16px}.sheet p{white-space:pre-wrap}
dl{display:grid;grid-template-columns:74px minmax(0,1fr);gap:10px;font-size:13px;margin-bottom:24px}
dt{color:var(--text-secondary)}dd{margin:0}
@media(max-width:740px){.columns{display:block}aside,.columns>section,.sheet{padding:16px}}
@media(max-width:560px){.archive .toolbar{gap:6px;padding:12px}.toolbar button{padding:10px}.toolbar button span{display:none}}
</style>
