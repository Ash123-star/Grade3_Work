<script setup lang="ts">
import DetailDrawer from '../shared/DetailDrawer.vue';
import { onMounted, ref } from 'vue';
import { commandKey, query, useCrm, type Row } from './api';
import { labels } from './contract';
import { collections, shanghaiInstant } from './shareScope';

const {call,run,busy,error}=useCrm();
const page=ref<Row>(),search=ref(''),applied=ref(''),cursor=ref(0),selected=ref<Row>();
const scopes=ref<string[]>([]),end=ref(''),reason=ref(''),notice=ref('');
const options={...Object.fromEntries(Object.entries(labels).filter(([k])=>!['title','content'].includes(k)).map(([k,v])=>['field:'+k,v])),...collections};
let key=commandKey();
function list(offset=0,term=applied.value){
  void run(async()=>{
    const result=await call('/customers/discovery?'+query({search:term,cursor:String(offset),limit:'20'}));
    page.value=result;applied.value=term;cursor.value=offset;selected.value=undefined;
  });
}
function select(row:Row){
  selected.value=row;scopes.value=[];end.value='';reason.value='';notice.value='';key=commandKey();
}
function submit(){
  void run(async()=>{
    const id=selected.value!.id,body={resources:scopes.value,endsAt:shanghaiInstant(end.value),reason:reason.value};
    const receipt=await call('/customers/'+encodeURIComponent(id)+'/access-requests',body,'POST',key({id,body}));
    notice.value=receipt.reviewerConfigured?'读取申请已提交':'读取申请已提交，等待配置审核人';selected.value=undefined;
  });
}
onMounted(()=>list());
</script>
<template><section aria-label="申请访问客户"><h2>申请访问客户</h2>
  <form @submit.prevent="list(0,search)"><label>查找客户名称<input v-model.trim="search" maxlength="100" type="search"></label><button :disabled="busy">搜索名称</button></form>
  <p role="alert" v-if="error&&!selected">{{error}}</p><p role="status" v-if="notice">{{notice}}</p>
  <template v-if="page"><ul class="crm-list"><li v-for="r in page.items" :key="r.id"><button :disabled="busy" @click="select(r)">{{r.name}} · {{r.id}}</button></li></ul>
    <p v-if="!page.items.length">未找到客户</p><nav><button v-if="cursor" :disabled="busy" @click="list(Math.max(0,cursor-20))">上一页</button><button v-if="page.nextCursor" :disabled="busy" @click="list(Number(page.nextCursor))">下一页</button></nav></template>
<DetailDrawer v-if="selected" :title="selected.name+' · 申请只读资料'" :busy="busy" @close="selected=undefined"><p v-if="error" role="alert">{{error}}</p><form @submit.prevent="submit">
    <fieldset :disabled="busy"><legend>读取范围</legend><label v-for="(label,k) in options" :key="k"><input type="checkbox" v-model="scopes" :value="k">{{label}}</label></fieldset>
    <label>结束时间（上海时间，留空为长期）<input type="datetime-local" v-model="end"></label>
    <label>申请原因<textarea v-model.trim="reason" required maxlength="500"/></label>
    <button :disabled="busy||!scopes.length">提交读取申请</button><button type="button" :disabled="busy" @click="selected=undefined">取消</button>
  </form></DetailDrawer>
</section></template>
