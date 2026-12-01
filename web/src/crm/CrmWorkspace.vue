<script setup lang="ts">
import {ref,onMounted,onBeforeUnmount} from 'vue';
import {request,tokenKey,type Identity} from './api';
import CrmPages from './CrmPages.vue';
const user=ref<Identity>(),token=ref(''),account=ref(''),password=ref(''),replacement=ref(''),error=ref(''),busy=ref(false);
const task=new AbortController();onBeforeUnmount(()=>task.abort());
function clear(message=''){user.value=undefined;token.value='';password.value='';replacement.value='';sessionStorage.removeItem(tokenKey);error.value=message}
function accept(t:string,u:Identity){if(!u||u.status!=='ACTIVE'||typeof u.must_change_password!=='boolean'||!u.role){clear('账号未启用或身份无效');return}token.value=t;user.value=u;sessionStorage.setItem(tokenKey,t)}
async function perform(action:()=>Promise<void>){if(busy.value)return;busy.value=true;error.value='';try{await action()}catch(e){clear(e instanceof Error?e.message:'无法连接服务')}finally{busy.value=false;password.value='';replacement.value=''}}
onMounted(()=>{document.title='客户工作台 · 潘多拉';const t=sessionStorage.getItem(tokenKey);if(t)void perform(async()=>accept(t,await request<Identity>('/auth/me',t,task.signal)))});
function signIn(){void perform(async()=>{if(user.value?.must_change_password){await request('/auth/password',token.value,task.signal,{oldPassword:password.value,newPassword:replacement.value});clear('密码已更新，请重新登录');return}const r=await request('/auth/login',null,task.signal,{account:account.value.trim(),password:password.value});accept(r.token,r.user)})}
function logout(){const t=token.value;clear();void request('/auth/logout',t,task.signal,{}).catch(()=>{})}
</script>
<template><div class="crm"><header class="crm-header"><div class="crm-container crm-header-inner"><RouterLink to="/crm" class="crm-brand"><span class="crm-mark">P</span>潘多拉 · 客户工作台</RouterLink><div v-if="user" class="crm-account">{{user.name}}<button @click="logout">退出登录</button></div></div></header>
<main class="crm-container crm-main"><form v-if="!user||user.must_change_password" class="crm-panel crm-login crm-login-form" @submit.prevent="signIn">
<h1>{{user?'修改初始密码':'登录客户工作台'}}</h1><label v-if="!user">账号<input v-model="account" autocomplete="username" required></label>
<label>{{user?'原密码':'密码'}}<input v-model="password" type="password" autocomplete="current-password" required></label><label v-if="user">新密码<input v-model="replacement" type="password" autocomplete="new-password" minlength="12" required></label>
<p v-if="error" role="alert">{{error}}</p><button class="crm-button crm-button-primary" :disabled="busy">{{user?'修改并重新登录':'登录'}}</button><a href="/">返回管理员后台入口</a></form>
<CrmPages v-else :key="token" :user="user" :token="token" @denied="clear"/></main></div></template>
