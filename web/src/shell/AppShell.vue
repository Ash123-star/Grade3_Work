<script setup lang="ts">
import {computed,defineAsyncComponent,onBeforeUnmount,onMounted,ref,watch} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {request,RequestError,type Identity,type Row} from '../crm/api';
import {initializeSession,tokenKey,destination} from '../shared/auth';
const Admin=defineAsyncComponent(()=>import('../console/AdminConsole.vue'));
const Crm=defineAsyncComponent(()=>import('../crm/CrmPages.vue'));
const Hr=defineAsyncComponent(()=>import('../hr/HrConsole.vue'));
const Commerce=defineAsyncComponent(()=>import('../commerce/CommerceView.vue'));
const Activities=defineAsyncComponent(()=>import('./Activities.vue'));
const route=useRoute(),router=useRouter(),token=ref(initializeSession()),user=ref<Identity>(),hr=ref<Row>(),hrError=ref('');
const account=ref(''),password=ref(''),replacement=ref(''),message=ref(''),ready=ref(false),busy=ref(false);
const ctrl=new AbortController();onBeforeUnmount(()=>ctrl.abort());
const admin=computed(()=>user.value?.role==='ADMIN'),path=computed(()=>route.path.replace(/\/$/,'')||'/');
const sections:Record<string,string>={'/':'employees','/items':'priorities','/audit':'history','/reviews':'reviews'};
const adminLinks=[['/','员工与账号'],['/items','公司重要事项'],['/audit','修改记录'],['/reviews','申请与审核'],['/commerce','商城经营'],['/activities','线下活动管理']];
const links=computed(()=>[...(admin.value?adminLinks:[]),['/crm','客户管理'],['/crm/reviews','客户修改审核']]);
const authPage=computed(()=>['/login','/change-password'].includes(path.value));
function clear(){token.value='';user.value=undefined;hr.value=undefined;hrError.value='';sessionStorage.removeItem(tokenKey);password.value='';replacement.value=''}
async function guard(){
  if(!ready.value)return;
  const dest=destination(authPage.value?route.query.redirect:route.fullPath);
  if(!user.value){if(path.value!=='/login')await router.replace({path:'/login',query:{redirect:dest}});return}
  if(user.value.must_change_password){if(path.value!=='/change-password')await router.replace({path:'/change-password',query:{redirect:dest}});return}
  if(authPage.value){await router.replace(dest);return}
  if(!admin.value&&adminLinks.some(([url])=>url===path.value))await router.replace('/crm');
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
<div v-else class="console-layout"><aside class="sidebar"><strong class="brand">潘多拉工作台</strong><nav aria-label="工作台导航">
<RouterLink v-for="[url,label] in links" :key="url" class="sidebar-link" :class="{active:path===url||url==='/crm'&&path.startsWith('/crm/customers/')}" :to="url">{{label}}</RouterLink></nav>
<div class="sidebar-bottom">{{user.name}} <button class="logout" @click="logout">退出登录</button></div></aside>
<div class="console-main" :key="token">
<nav v-if="admin&&hr?.admin===true&&(path==='/'||path==='/employees/contracts')" aria-label="员工管理"><RouterLink to="/">员工目录</RouterLink> · <RouterLink to="/employees/contracts">档案与合同</RouterLink></nav>
<Admin v-if="admin&&sections[path]" :key="path" :section="sections[path]" :user="user" :token="token" @denied="denied"/>
<section v-else-if="admin&&path==='/commerce'" class="page-content"><Commerce @access-lost="denied"/></section>
<Activities v-else-if="admin&&path==='/activities'" :token="token" @denied="denied"/>
<Hr v-else-if="path==='/employees/contracts'&&admin&&hr?.admin===true" :token="token" @denied="denied" @access="v=>hr=v"/>
<p v-else-if="path==='/employees/contracts'" role="alert">{{hrError||'仅管理账号可以访问员工档案'}}</p>
<main v-else-if="route.name?.toString().startsWith('crm-')" class="crm crm-main"><Crm :token="token" :user="user" @denied="denied"/></main>
<p v-else-if="!authPage" role="alert">页面不存在或未授权。</p></div></div></template>
<style scoped>.shell-auth{max-width:420px;margin:12vh auto;padding:24px}.console-main{min-width:0}.crm-main{padding:24px}</style>
