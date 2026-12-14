<script setup lang="ts">
import {ref,watch,onBeforeUnmount} from 'vue';import {useCrm,type Row} from './api';
const p=defineProps<{modelValue?:string;initialName?:string;owners?:Row[]}>();
const emit=defineEmits<{'update:modelValue':[id:string];'update:owners':[owners:Row[]]}>();
const {call,busy,error}=useCrm(),text=ref(''),people=ref<Row[]>([]),next=ref(''),chosen=ref(p.initialName||'');
let generation=0;
watch(()=>p.initialName,name=>{chosen.value=name||''});
async function load(cursor='0',ticket=++generation){busy.value=true;error.value='';
 try{const r=await call('/organization/people?'+new URLSearchParams({cursor,limit:'30',search:text.value}));if(ticket!==generation)return;
 people.value=cursor==='0'?r.items:[...people.value,...r.items];next.value=r.nextCursor!=null&&Number(r.nextCursor)>Number(cursor)&&Number(r.nextCursor)<r.total?String(r.nextCursor):''}
 catch(e){if(ticket===generation)error.value=e instanceof Error?e.message:'读取人员失败'}finally{if(ticket===generation)busy.value=false}}
watch(text,(_,__,cleanup)=>{const ticket=++generation;next.value='';people.value=[];const timer=setTimeout(()=>void load('0',ticket),180);cleanup(()=>clearTimeout(timer))},{immediate:true});onBeforeUnmount(()=>generation++);
function select(input:HTMLSelectElement){
 const id=input.value,person=people.value.find(r=>r.id===id);
 if(p.owners){
   input.value='';
   if(person&&p.owners.length<20&&!p.owners.some(o=>o.id===id))emit('update:owners',[...p.owners,person]);
 }else{chosen.value=person?.name||'';emit('update:modelValue',id)}
}
</script>
<template><div><label>搜索人员<input v-model="text" type="search" @keydown.enter.prevent></label>
<label>选择人员<select :value="modelValue||''" :disabled="owners?.length===20" @change="select($event.target as HTMLSelectElement)">
<option value="">{{owners?`添加负责人 (${owners.length}/20)`:'未选择'}}</option>
<option v-if="modelValue&&!people.some(r=>r.id===modelValue)" :value="modelValue">{{chosen||'已选人员'}}</option>
<option v-for="person in people" :key="person.id" :value="person.id" :disabled="(!!person.status&&person.status!=='ACTIVE')||owners?.some(o=>o.id===person.id)">{{[person.name,person.departmentName||person.department_name,person.positionLabel||person.jobTitle].filter(Boolean).join(' · ')}}</option>
</select></label>
<div v-if="owners" class="crm-actions"><button v-for="o in owners" :key="o.id" type="button" :aria-label="'移除'+o.name" @click="emit('update:owners',owners.filter(v=>v.id!==o.id))">{{o.name}} ×</button></div>
<button v-if="next" type="button" :disabled="busy" @click="load(next)">更多人员</button><p role="alert" v-if="error">{{error}}</p></div></template>
