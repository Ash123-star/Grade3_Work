<script setup lang="ts">
import {nextTick,ref,onMounted,onBeforeUnmount} from 'vue';
import {FolderOpened, Refresh, SwitchButton} from '@element-plus/icons-vue';
type Row=Record<string,any>;
const token=ref(sessionStorage.getItem('hr-token')??''), account=ref(''), password=ref(''), error=ref(''), message=ref(''), busy=ref(false);
const needsPasswordChange=ref(false), oldPassword=ref(''), newPassword=ref('');
const passwordHeading=ref<HTMLElement|null>(null), loginPasswordInput=ref<HTMLInputElement|null>(null);
const capability=ref<Row|null>(null), people=ref<Row[]>([]), contracts=ref<Row[]>([]), total=ref(0), cursor=ref(0);
const staffSearch=ref(''), contractSearch=ref('');
const uploadKey=ref(0);
const reminders=ref<Row[]>([]), selected=ref<Row|null>(null), history=ref<Row[]>([]);
const detailHeading=ref<HTMLElement|null>(null), formHeading=ref<HTMLElement|null>(null);
const form=ref<Row>({employeeId:'',title:'',startsOn:'',endsOn:'',attachmentId:'',recipients:[],version:0}), editing=ref('');
let operation: AbortController | undefined;
let detailTrigger: HTMLElement | undefined;
let editTrigger: HTMLElement | undefined;
let mounted = true;
function clearPrivate(){capability.value=null;people.value=[];contracts.value=[];reminders.value=[];selected.value=null;history.value=[];detailTrigger=undefined;cursor.value=0;total.value=0;reset();}
function clearSession(){
  token.value='';password.value='';oldPassword.value='';newPassword.value='';needsPasswordChange.value=false;
  sessionStorage.removeItem('hr-token');clearPrivate();
}
async function request<T>(path:string, init:RequestInit, decode:(response:Response)=>Promise<T>):Promise<T>{
  const signal=operation!.signal;
  const headers=new Headers(init.headers);
  if(token.value)headers.set('Authorization','Bearer '+token.value);
  const response=await fetch('/api'+path,{...init,headers,signal,cache:'no-store'});
  signal.throwIfAborted();
  if(!response.ok){
    const data=await response.json().catch(()=>null);
    signal.throwIfAborted();
    const incorrectOldPassword=path==='/auth/password'&&response.status===401&&data?.code==='INVALID_CREDENTIALS';
    if((response.status===401&&!incorrectOldPassword)||response.status===403)clearSession();
    throw new Error(data?.message ?? (response.status===403 ? '人事权限已撤销或不足' : '企业服务返回异常，请稍后重试'));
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
  if((capability.value?.manage&&!access.manage)||(capability.value?.admin&&!access.admin))clearPrivate();
  const staff:Row[]=[];
  for(let offset=0;;offset+=100){const batch=await api('/hr/employees?cursor='+offset+'&limit=100');staff.push(...batch);if(batch.length<100)break;}
  const notifications=await api('/hr/reminders');
  const list=await api('/hr/contracts?cursor='+next+'&limit=20');
  capability.value=access;people.value=staff;reminders.value=notifications;contracts.value=list.items;total.value=list.total;cursor.value=next;
}
async function enter(user:Row|undefined){
  needsPasswordChange.value=user?.must_change_password===true;
  if(!needsPasswordChange.value){await load();return;}
  await nextTick();
  if(mounted&&token.value)passwordHeading.value?.focus();
}
async function login(){await act(async()=>{
  const data=await api('/auth/login','POST',{account:account.value,password:password.value});
  password.value='';token.value=data.token;sessionStorage.setItem('hr-token',token.value);
  await enter(data.user);
});}
async function changePassword(){await act(async()=>{
  await api('/auth/password','POST',{oldPassword:oldPassword.value,newPassword:newPassword.value});
  clearSession();message.value='密码已更新，请使用新密码登录';
  await nextTick();
  if(mounted)loginPasswordInput.value?.focus();
});}
function logout(){
  const previous=token.value;
  operation?.abort();operation=undefined;busy.value=false;
  clearSession();error.value='';message.value='';
  if(previous)void fetch('/api/auth/logout',{method:'POST',headers:{Authorization:'Bearer '+previous},cache:'no-store'}).catch(()=>{});
}
function reset(){editTrigger=undefined;uploadKey.value++;editing.value='';form.value={employeeId:'',title:'',startsOn:'',endsOn:'',attachmentId:'',recipients:[],version:0};}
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
    if(mounted&&token.value)reveal(detailHeading.value);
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
    editing.value=d.id;editTrigger=trigger;
    form.value={employeeId:d.employee_id,title:d.title,startsOn:String(d.starts_on).slice(0,10),endsOn:String(d.ends_on).slice(0,10),attachmentId:d.attachment_id,recipients:d.recipients,version:d.version};
    await nextTick();
    if(mounted&&token.value)reveal(formHeading.value);
  });
}
async function download(row:Row){await act(async()=>{const blob=await request('/attachments/'+row.attachment_id,{},r=>r.blob());const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;a.download='合同附件';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);});}
async function grant(person:Row,event:Event){const level=(event.target as HTMLSelectElement).value;await act(async()=>{await api('/hr/grants/'+person.id,'PUT',{access:level,version:person.grant_version});await load();message.value='授权已更新';});}
async function duties(person:Row){await act(async()=>{await api('/hr/employees/'+person.id+'/duties','PUT',{duties:person.duties,version:person.duties_version});await load();message.value='职责已保存';});}
async function page(delta:number){await act(()=>load(Math.max(0,cursor.value+delta)));}
onMounted(()=>{if(token.value)void act(async()=>{await enter(await api('/auth/me'));});});
onBeforeUnmount(()=>{mounted=false;operation?.abort();});
</script>
<template><main class="hr-shell" :aria-busy="busy"><header class="hr-header"><div class="hr-brand"><span class="hr-mark" aria-hidden="true">P</span><div><div class="hr-category"><FolderOpened aria-hidden="true"/>人事管理 · HR CONSOLE</div><h1>员工档案与合同</h1></div></div><div v-if="token" class="hr-actions"><a v-if="capability?.admin" class="hr-nav-pill" href="/">管理员后台</a><a v-if="capability?.admin" class="hr-nav-pill" href="/commerce">商城经营</a><button v-if="capability" aria-label="刷新" title="刷新" :disabled="busy" @click="act(load)"><Refresh aria-hidden="true"/></button><button aria-label="退出" title="退出" @click="logout"><SwitchButton aria-hidden="true"/></button></div></header>
<p v-if="error" role="alert">{{error}}</p><p v-if="message" role="status">{{message}}</p>
<section v-if="!token" class="hr-auth-card"><p class="hr-eyebrow">HR ACCESS</p><h2>登录人事工作台</h2><p class="hr-muted">仅获授权的管理员及人事人员可访问员工档案与劳动合同。</p><form @submit.prevent="login"><label>账号<input v-model="account" autocomplete="username" placeholder="请输入账号" required></label><label>密码<input ref="loginPasswordInput" v-model="password" type="password" autocomplete="current-password" placeholder="请输入密码" required></label><button :disabled="busy">{{ busy ? '正在登录…' : '登录人事入口' }}</button></form></section>
<section v-else-if="needsPasswordChange" class="hr-auth-card">
  <p class="hr-eyebrow">SECURITY</p>
  <h2 ref="passwordHeading" tabindex="-1">设置新的登录密码</h2>
  <p class="hr-muted">首次登录需修改初始密码，修改后请使用新密码重新登录。</p>
  <form @submit.prevent="changePassword">
    <fieldset :disabled="busy">
      <label>初始密码<input v-model="oldPassword" type="password" autocomplete="current-password" required></label>
      <label>新密码<input v-model="newPassword" type="password" autocomplete="new-password" minlength="12" required></label>
      <button>更新密码</button>
    </fieldset>
  </form>
</section>
<template v-else-if="capability">
<section class="hr-panel"><div class="hr-panel-head"><h2>我的合同提醒</h2><span class="hr-count">{{reminders.length}}</span></div><p v-if="!reminders.length" class="hr-muted">暂无到期提醒</p><div v-else class="hr-reminder-list"><p v-for="n in reminders" :key="n.id" class="hr-reminder-row"><button :disabled="busy" @click="view(n.object_id,$event)">{{n.title}} · 到期日 <time>{{String(n.ends_on).slice(0,10)}}</time></button></p></div></section>
<section class="hr-panel">
  <div class="hr-panel-head"><div><h2>员工档案</h2><p class="hr-muted">统一维护部门岗位职责与合同访问授权。</p></div><input v-model.trim="staffSearch" class="hr-filter" type="search" aria-label="筛选员工档案" placeholder="按姓名或部门快速筛选…"></div>
  <p v-if="!people.length" class="hr-muted">暂无员工</p>
  <div v-else class="hr-card-grid">
  <article v-for="p in people.filter(item => !staffSearch || `${item.name ?? ''}${item.department_name ?? ''}`.toLowerCase().includes(staffSearch.toLowerCase()))" :key="p.id">
    <div class="hr-card-top"><h3>{{ p.name }}</h3><span class="hr-pill" :class="{ muted: p.status !== 'ACTIVE' }">{{ p.status === 'ACTIVE' ? '在职' : '未启用' }}</span></div>
    <p class="hr-meta">部门：{{ p.department_name || '未分配' }} · 岗位：{{ ({NONE:'未设置',GENERAL_MANAGER:'总经理',DEPUTY_GENERAL_MANAGER:'副总经理'} as Record<string,string>)[p.business_position] ?? p.business_position }}</p>
    <label>工作职责<textarea v-model="p.duties" :readonly="!capability.manage || busy" maxlength="4000"/></label>
    <button v-if="capability.manage" :disabled="busy" @click="duties(p)">保存职责</button>
    <template v-if="capability.admin">
      <p v-if="p.is_admin" class="hr-meta">合同权限：{{ p.status === 'ACTIVE' ? '管理员（角色授权）' : '管理员（账号未启用）' }}</p>
      <label v-else>合同权限
        <select :value="p.access" :disabled="busy" @change="grant(p,$event)">
          <option value="NONE">无授权</option>
          <option value="READ">只读</option>
          <option value="MANAGE">管理</option>
        </select>
      </label>
    </template>
  </article>
  </div>
</section>
<section v-if="capability.manage" class="hr-panel">
  <div class="hr-panel-head"><h2 ref="formHeading" tabindex="-1">{{ editing ? '修订合同' : '归档合同' }}</h2><span class="hr-pill">{{ editing ? '修订模式' : '新建归档' }}</span></div>
  <form @submit.prevent="save">
    <fieldset :disabled="busy">
      <label>员工<select v-model="form.employeeId" aria-label="员工" required>
        <option value="">请选择</option>
        <option v-for="p in people" :key="p.id" :value="p.id">{{ p.name }}</option>
      </select></label>
      <label>合同名称<input v-model="form.title" maxlength="200" required></label>
      <div class="hr-date-row">
      <label>开始日期<input v-model="form.startsOn" type="date" required></label>
      <label>到期日期<input v-model="form.endsOn" type="date" :min="form.startsOn" required></label>
      </div>
      <label v-if="!editing">合同专用附件<input :key="uploadKey" type="file" @change="upload"></label>
      <p v-if="form.attachmentId" class="hr-ready">附件已就绪</p>
      <label>提醒接收人（可多选）<select v-model="form.recipients" multiple required>
        <option v-for="p in people.filter(p => p.status === 'ACTIVE' && (p.access !== 'NONE' || p.is_admin))"
          :key="p.id" :value="p.id">{{ p.name }}</option>
      </select></label>
      <p class="hr-muted">接收人必须拥有合同访问权限，服务器会再次检查。</p>
      <button :disabled="!form.attachmentId">保存合同</button>
      <button type="button" @click="cancelEdit">取消</button>
    </fieldset>
  </form>
</section>
<section v-if="selected" class="hr-panel hr-detail-panel"><div class="hr-panel-head"><h2 ref="detailHeading" tabindex="-1">合同详情：{{selected.title}}</h2><span class="hr-pill">v{{selected.version}}</span></div><p class="hr-meta">{{selected.starts_on}} 至 {{selected.ends_on}}</p><button :disabled="busy" @click="download(selected)">下载此合同</button><h3>修订记录</h3><p v-for="v in history" :key="v.version" class="hr-history-row">版本 {{v.version}} · {{v.snapshot.title}} · {{v.snapshot.starts_on}} 至 {{v.snapshot.ends_on}}</p><button :disabled="busy" @click="closeDetail">关闭详情</button></section>
<section class="hr-panel"><div class="hr-panel-head"><h2>已归档合同（{{total}}）</h2><input v-model.trim="contractSearch" class="hr-filter" type="search" aria-label="筛选已归档合同" placeholder="按合同名称或员工筛选…"></div><p v-if="!contracts.length" class="hr-muted">暂无合同</p><div v-else class="hr-card-grid"><article v-for="c in contracts.filter(item => !contractSearch || `${item.title ?? ''}${item.employee_name ?? ''}`.toLowerCase().includes(contractSearch.toLowerCase()))" :key="c.id"><h3>{{c.title}}</h3><p class="hr-meta">{{c.employee_name}} · {{String(c.starts_on).slice(0,10)}} 至 {{String(c.ends_on).slice(0,10)}}</p><div class="hr-card-actions"><button :disabled="busy" @click="view(c.id,$event)">查看详情</button><button :disabled="busy" @click="download(c)">下载合同</button><button v-if="capability.manage" :disabled="busy" @click="edit(c,$event)">修订</button></div></article></div><div class="hr-pager"><button :disabled="busy||cursor===0" @click="page(-20)">上一页</button><button :disabled="busy||cursor+20>=total" @click="page(20)">下一页</button></div></section>
</template></main></template>
<style scoped>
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
