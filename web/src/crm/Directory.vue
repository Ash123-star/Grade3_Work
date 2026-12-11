<script setup lang="ts">
import DetailDrawer from '../shared/DetailDrawer.vue';
import AccessDirectory from './AccessDirectory.vue';
import TaskLabelBinding from './TaskLabelBinding.vue';
const mapping=ref(false),mappingId=ref('');
const discovery=ref(false);
import {ref,onMounted} from 'vue';import {useRoute,useRouter} from 'vue-router';import {useCrm,query,type Row} from './api';import {directoryAdvancedKeys,labels,options,show} from './contract';import ProfileEditor from './ProfileEditor.vue';import PeoplePicker from './PeoplePicker.vue';
const {scope,call,run,busy,error,download}=useCrm(),route=useRoute(),router=useRouter(),founder=scope.user.role==='FOUNDER',administrator=scope.user.role==='ADMIN';
const advancedKeys=directoryAdvancedKeys.filter(k=>founder||administrator||k!=='ownerId');
const keys=['search','kind',...advancedKeys];
const filters=ref<Record<string,string>>(Object.fromEntries(keys.map(k=>[k,String(route.query[k]||'')]))),applied={...filters.value},cursor=Math.max(0,Number(route.query.cursor)||0),page=ref<Row>(),editor=ref(false),format=ref('xlsx');
function navigate(offset=0,values=applied){void router.push({path:'/crm',query:{...Object.fromEntries(Object.entries(values).filter(([,v])=>v)),cursor:offset?String(offset):undefined}})}
function detail(id:string){return {path:'/crm/customers/'+encodeURIComponent(id),query:route.query}}
function load(){return run(async()=>{page.value=await call('/customers?'+query({...applied,cursor:String(cursor),limit:'20'}))})}onMounted(load);
</script>
<template><h1>{{administrator?'客户管理':founder?'客户目录':'我跟踪的客户'}}</h1>
<button v-if="!founder&&!administrator" type="button" :aria-expanded="discovery" @click="discovery=!discovery">{{discovery?'返回跟踪目录':'申请访问客户'}}</button>
<AccessDirectory v-if="discovery"/><template v-else>
<form class="crm-directory-filters" @submit.prevent="navigate(0,filters)">
  <div class="crm-directory-search">
    <label>关键词<input v-model.trim="filters.search" type="search" maxlength="100"></label>
    <label>客户类型<select v-model="filters.kind"><option value="">全部</option><option v-for="(s,v) in options.kind" :value="v">{{s}}</option></select></label>
    <button class="crm-button-primary">查询</button>
  </div>
    <div class="crm-grid">
      <label v-for="k in ['tier','source','lifecycleStage','status']" :key="k">{{labels[k]}}<select v-model="filters[k]"><option value="">全部</option><option v-for="(s,v) in options[k]" :value="v">{{s}}</option></select></label>
      <label>标签<input v-model.trim="filters.tag"></label>
      <label>未跟进天数<input type="number" min="1" max="9999" :value="filters.silentDays" @input="filters.silentDays=($event.target as HTMLInputElement).value"></label>
      <label>排序<select v-model="filters.sort"><option value="">默认</option><option value="updatedAt">最近更新</option><option value="lastFollowUpAt">最近跟进</option></select></label>
      <PeoplePicker v-if="(founder||administrator)&&filters.ownerId!==undefined" v-model="filters.ownerId"/>
    </div>
</form>
<div class="crm-actions crm-directory-actions"><button v-if="founder" @click="editor=true">新建客户</button><label>导出格式<select v-model="format"><option value="xlsx">Excel</option><option value="csv">CSV</option></select></label><button :disabled="busy" @click="run(()=>download('/customers/export?'+query({...applied,format}),'客户资料.'+format))">导出当前筛选</button></div>
<ProfileEditor v-if="editor&&founder" @close="editor=false" @saved="r=>router.push(detail(r.id))"/>
<template v-if="founder&&page?.items.length"><button type="button" :aria-expanded="mapping" @click="mapping=!mapping">管理任务标签绑定</button>
<DetailDrawer v-if="mapping" title="管理任务标签绑定" @close="mapping=false"><label>当前结果中的客户<select v-model="mappingId"><option value="">选择客户</option><option v-for="r in page.items" :key="r.id" :value="r.id">{{r.name}} · {{r.id}}</option></select></label>
<template v-for="r in page.items" :key="r.id"><TaskLabelBinding v-if="r.id===mappingId" :customer="r"/></template></DetailDrawer></template>
<p role="alert" v-if="error">{{error}} <button @click="load">重试</button></p><p v-if="busy" role="status">正在读取…</p>
<template v-if="page"><p>共 {{page.total}} 位客户</p><ul class="crm-list"><li v-for="r in page.items" :key="r.id"><RouterLink class="crm-person" :to="detail(r.id)"><strong>{{r.name||'客户 #'+r.id}}</strong><span v-if="r.kind">{{show('kind',r.kind)}}</span><span v-if="r.tier">{{show('tier',r.tier)}}</span><span>{{r.ownerName}}</span></RouterLink></li></ul><p v-if="!page.items.length">暂无可查看的客户，或当前筛选无匹配结果。</p><nav class="crm-actions"><button v-if="cursor" @click="navigate(Math.max(0,cursor-20))">上一页</button><button v-if="page.nextCursor" @click="navigate(Number(page.nextCursor))">下一页</button></nav></template></template></template>
