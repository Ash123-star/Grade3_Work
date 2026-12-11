<script setup lang="ts">
import {computed,defineAsyncComponent,onBeforeUnmount,onMounted,ref,watch} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {request,RequestError,type Identity,type Row} from '../crm/api';
import AccountMenu from './AccountMenu.vue';
import {Calendar,ShoppingBag,Checked,User,OfficeBuilding,Location} from '@element-plus/icons-vue';
import {initializeSession,tokenKey,destination} from '../shared/auth';
const Admin=defineAsyncComponent(()=>import('../console/AdminConsole.vue'));
const Crm=defineAsyncComponent(()=>import('../crm/CrmPages.vue'));
const Hr=defineAsyncComponent(()=>import('../hr/HrConsole.vue'));
const Commerce=defineAsyncComponent(()=>import('../commerce/CommerceView.vue'));
const EmployeeFiles=defineAsyncComponent(()=>import('../hr/EmployeeFiles.vue'));
const Activities=defineAsyncComponent(()=>import('./Activities.vue'));
const route=useRoute(),router=useRouter(),token=ref(initializeSession()),user=ref<Identity>(),hr=ref<Row>(),hrError=ref('');
const account=ref(''),password=ref(''),replacement=ref(''),message=ref(''),ready=ref(false),busy=ref(false);
const ctrl=new AbortController();onBeforeUnmount(()=>ctrl.abort());
const admin=computed(()=>user.value?.role==='ADMIN'),path=computed(()=>route.path.replace(/\/$/,'')||'/');
const sections:Record<string,string>={'/employees':'employees','/items':'priorities','/audit':'history','/reviews':'reviews'};
const adminLinks=[['/items','公司重要事项'],['/commerce','商城经营'],['/reviews','申请与审核'],['/employees','员工管理'],['/crm','客户管理'],['/activities','线下活动管理']];
const icons:Record<string,any>={'/items':Calendar,'/commerce':ShoppingBag,'/reviews':Checked,'/employees':User,'/crm':OfficeBuilding,'/activities':Location,'/crm/reviews':Checked};
const links=computed(()=>admin.value?adminLinks:[['/crm','客户管理'],['/crm/reviews','客户申请与审核']]);
const authPage=computed(()=>['/login','/change-password'].includes(path.value));
function clear(){token.value='';user.value=undefined;hr.value=undefined;hrError.value='';sessionStorage.removeItem(tokenKey);password.value='';replacement.value=''}
async function guard(){
  if(!ready.value)return;
  const dest=destination(authPage.value?route.query.redirect:route.fullPath);
  if(!user.value){if(path.value!=='/login')await router.replace({path:'/login',query:{redirect:dest}});return}
  if(user.value.must_change_password){if(path.value!=='/change-password')await router.replace({path:'/change-password',query:{redirect:dest}});return}
  if(authPage.value){await router.replace(dest==='/'?(admin.value?'/items':'/crm'):dest);return}
  if(path.value==='/'){await router.replace(admin.value?'/items':'/crm');return}
  if(!admin.value&&(path.value.startsWith('/employees')&&path.value!=='/employees/contracts'||path.value==='/audit'||adminLinks.some(([url])=>url===path.value&&url!=='/crm')))await router.replace('/crm');
}
function denied(reason:string){clear();message.value=reason;void guard()}
async function identity(){
  const t=token.value,me=await request<Identity>('/auth/me',t,ctrl.signal);
  if(me.status!=='ACTIVE'||!me.role||typeof me.must_change_password!=='boolean')throw new Error('账号未启用或身份无效');
  if(!me.must_change_password){
    try{hr.value=await request('/hr/me',t,ctrl.signal);hrError.value=''}
    catch(e){if(e instanceof RequestError&&e.status===401)throw e;hr.value=undefined;hrError.value=e instanceof Error?e.message:'无法读取人事权限'}
  }
  user.value=me;
}
onMounted(async()=>{await router.isReady();try{if(token.value)await identity()}catch(e){clear();message.value=e instanceof Error?e.message:'身份校验失败'}finally{ready.value=true;await guard()}});
watch(()=>route.fullPath,guard);
async function submit(){
  if(busy.value)return;busy.value=true;message.value='';
  try{
    if(user.value?.must_change_password){await request('/auth/password',token.value,ctrl.signal,{oldPassword:password.value,newPassword:replacement.value});clear();message.value='密码已更新，请重新登录'}
    else{const result=await request('/auth/login',null,ctrl.signal,{account:account.value.trim(),password:password.value});token.value=result.token;await identity();sessionStorage.setItem(tokenKey,token.value)}
    await guard();
  }catch(e){if(!user.value||e instanceof RequestError&&e.status===401&&e.code!=='INVALID_CREDENTIALS')clear();message.value=e instanceof Error?e.message:'登录失败'}
  finally{busy.value=false;password.value='';replacement.value=''}
}
async function logout(){const t=token.value;clear();message.value='';await guard();void request('/auth/logout',t,ctrl.signal,{}).catch(()=>{})}
</script>
<template><main v-if="!ready" role="status">正在读取身份…</main>
<main v-else-if="!user||user.must_change_password" class="shell-auth"><form @submit.prevent="submit"><h1>{{user?'设置新的登录密码':'登录潘多拉工作台'}}</h1>
<label v-if="!user">账号<input v-model="account" autocomplete="username" required></label>
<label>{{user?'原密码':'登录密码'}}<input v-model="password" autocomplete="current-password" type="password" required></label>
<label v-if="user">新密码<input v-model="replacement" autocomplete="new-password" type="password" minlength="12" required></label>
<p v-if="message" role="alert">{{message}}</p><button class="primary" :disabled="busy">{{user?'修改并重新登录':'登录'}}</button><button v-if="user" type="button" @click="logout">返回登录</button></form></main>
<div v-else class="console-layout"><aside class="sidebar"><strong class="brand"><span class="brand-symbol" aria-hidden="true">P</span>潘多拉工作台</strong><p class="workspace-caption">企业协作 · 管理空间</p><nav aria-label="工作台导航">
<RouterLink v-for="[url,label] in links" :key="url" class="sidebar-link" :class="{active:path===url||url==='/crm'&&path.startsWith('/crm/customers/')||url==='/employees'&&path.startsWith('/employees/')}" :to="url"><component :is="icons[url]" aria-hidden="true"/><span>{{label}}</span></RouterLink></nav>
<div class="sidebar-bottom"><AccountMenu :key="token" :user="user" :token="token" @logout="logout" @denied="denied"/></div></aside>
<div class="console-main" :key="token">
<Admin v-if="admin&&sections[path]" :key="path" :section="sections[path]" :hr-enabled="hr?.admin===true" :user="user" :token="token" @denied="denied"/>
<section v-else-if="admin&&path==='/commerce'" class="page-content"><Commerce @access-lost="denied"/></section>
<Activities v-else-if="admin&&path==='/activities'" :token="token" @denied="denied"/>
<EmployeeFiles v-else-if="route.name==='employee-files'&&admin" :key="String(route.params.employeeId)" :token="token" :employee-id="String(route.params.employeeId)" @denied="denied"/>
<Hr v-else-if="path==='/employees/contracts'&&admin&&hr?.admin===true" :token="token" @denied="denied" @access="v=>hr=v"/>
<p v-else-if="path==='/employees/contracts'" role="alert">{{hrError||'仅管理账号可以访问员工档案'}}</p>
<main v-else-if="route.name?.toString().startsWith('crm-')" class="crm crm-main"><Crm :token="token" :user="user" @denied="denied"/></main>
<p v-else-if="!authPage" role="alert">页面不存在或未授权。</p></div></div></template>
<style scoped>.shell-auth{max-width:420px;margin:12vh auto;padding:24px}.console-main{min-width:0}.crm-main{padding:24px}</style>

<style scoped>
.sidebar{background:#f6f7f5;padding:26px 14px 14px;border-color:#e2e6e1}.brand{font-size:17px;padding:0 10px}.brand-symbol{display:grid;place-items:center;background:#286e55;color:white;width:32px;height:32px;border-radius:10px;font-size:21px}.workspace-caption{font-size:11px;color:#85918a;padding:12px 10px 18px;margin:0}.sidebar nav{gap:5px}.sidebar nav .sidebar-link{display:flex;gap:11px;align-items:center;padding:12px;font-size:13px}.sidebar nav .sidebar-link span{font-size:13px;width:auto}.sidebar-link svg{width:18px;height:18px;flex:none}.sidebar nav .sidebar-link.active{background:white;box-shadow:0 2px 7px #2346300b;color:#26694f}.sidebar-bottom{padding-top:10px}.console-main{background:#fafbf9}
@media(max-width:760px){.sidebar{position:static;width:100%;height:auto;padding:12px}.console-layout{display:block}.console-main{margin-left:0;width:100%}.workspace-caption{display:none}.sidebar nav{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));margin-top:12px;gap:4px}.sidebar nav .sidebar-link{padding:9px 6px;font-size:12px;gap:5px}.sidebar nav .sidebar-link span{display:inline;font-size:12px;white-space:normal}.sidebar-bottom{position:relative;top:auto;right:auto;border:0;padding:0;margin:8px 0 0;max-width:240px}.sidebar-bottom :deep(.account-area){display:block}.brand{font-size:16px}}
</style>
