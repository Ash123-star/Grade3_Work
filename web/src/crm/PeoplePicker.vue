<script setup lang="ts">
import {ref,watch,onBeforeUnmount} from 'vue';import {useCrm,type Row} from './api';
import OrganizationPeoplePicker from '../shared/OrganizationPeoplePicker.vue';
const p=defineProps<{modelValue?:string;initialName?:string}>();const emit=defineEmits<{'update:modelValue':[id:string]}>();
const {call,busy,error}=useCrm(),text=ref(''),people=ref<Row[]>([]),next=ref(''),chosen=ref(p.initialName||'');
let generation=0;
watch(()=>p.initialName,name=>{chosen.value=name||''});
async function load(cursor='0',ticket=++generation){busy.value=true;error.value='';
 try{const r=await call('/organization/people?'+new URLSearchParams({cursor,limit:'30',search:text.value}));if(ticket!==generation)return;
 people.value=cursor==='0'?r.items:[...people.value,...r.items];next.value=r.nextCursor!=null&&Number(r.nextCursor)>Number(cursor)&&Number(r.nextCursor)<r.total?String(r.nextCursor):''}
 catch(e){if(ticket===generation)error.value=e instanceof Error?e.message:'读取人员失败'}finally{if(ticket===generation)busy.value=false}}
watch(text,(_,__,cleanup)=>{const ticket=++generation;next.value='';people.value=[];const timer=setTimeout(()=>void load('0',ticket),180);cleanup(()=>clearTimeout(timer))},{immediate:true});onBeforeUnmount(()=>generation++);
function select(id:string){chosen.value=people.value.find(r=>r.id===id)?.name||'';emit('update:modelValue',id)}
</script>
<template><div>
<OrganizationPeoplePicker :model-value="modelValue||''" :people="people" :selected-name="chosen" label="选择人员" search-label="搜索人员" clear-label="清除人员选择" @search="text=$event" @update:model-value="select"/>
<button v-if="next" type="button" :disabled="busy" @click="load(next)">更多人员</button><p v-if="busy" role="status">正在读取人员…</p><p role="alert" v-if="error">{{error}}</p></div></template>
