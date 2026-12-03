<script setup lang="ts">
import {ref,onMounted} from 'vue';import {useCrm,type Row} from './api';
const p=defineProps<{modelValue?:string;initialName?:string}>();const emit=defineEmits<{'update:modelValue':[id:string]}>();
const {call,run,busy,error}=useCrm(),text=ref(''),people=ref<Row[]>([]),next=ref(''),chosen=ref(p.initialName||'');
async function load(cursor='0'){await run(async()=>{const r=await call('/organization/people?'+new URLSearchParams({cursor,limit:'30',search:text.value}));people.value=cursor==='0'?r.items:[...people.value,...r.items];next.value=r.nextCursor!=null&&Number(r.nextCursor)>Number(cursor)&&Number(r.nextCursor)<r.total?String(r.nextCursor):''})}onMounted(()=>load());
function select(id:string){chosen.value=people.value.find(r=>r.id===id)?.name||'';emit('update:modelValue',id)}
</script>
<template><div><label>搜索人员<input v-model="text" @keydown.enter.prevent="load()"></label><button type="button" :disabled="busy" @click="load()">查找人员</button>
<label>选择人员<select :value="modelValue||''" @change="select(($event.target as HTMLSelectElement).value)"><option value="">未选择</option><option v-if="modelValue&&!people.some(r=>r.id===modelValue)" :value="modelValue">{{chosen||'已选人员'}}</option><option v-for="p in people" :key="p.id" :value="p.id" :disabled="!!p.status&&p.status!=='ACTIVE'">{{[p.name,p.departmentName||p.department_name,p.position||p.jobTitle].filter(Boolean).join(' · ')}}</option></select></label><button v-if="next" type="button" :disabled="busy" @click="load(next)">更多人员</button><p role="alert" v-if="error">{{error}}</p></div></template>
