<script setup lang="ts">
import {computed,ref} from 'vue';
type Person=Record<string,any>;
const props=defineProps<{modelValue:string;people:Person[];label:string;clearLabel?:string;allowInactive?:boolean;searchLabel?:string;selectedName?:string}>();
const emit=defineEmits<{'update:modelValue':[id:string];search:[text:string]}>();
const search=ref('');
const organization=(p:Person)=>({
  department:String(p.departmentName||p.department_name||p.department||'未分配部门'),
  team:String(p.teamName||p.team_name||p.team||'未分配团队'),
});
const selected=computed(()=>props.people.find(p=>p.id===props.modelValue));
const groups=computed(()=>{
  const result=new Map<string,{name:string;teams:Map<string,{name:string;people:Person[]}>}>();
  const query=search.value.trim().toLocaleLowerCase();
  for(const person of props.people){
    const org=organization(person);
    if(query&&!`${person.name} ${org.department} ${org.team}`.toLocaleLowerCase().includes(query))continue;
    const departmentKey=String(person.departmentId||person.department_id||org.department);
    const teamKey=String(person.teamId||person.team_id||org.team);
    if(!result.has(departmentKey))result.set(departmentKey,{name:org.department,teams:new Map()});
    const department=result.get(departmentKey)!;
    if(!department.teams.has(teamKey))department.teams.set(teamKey,{name:org.team,people:[]});
    department.teams.get(teamKey)!.people.push(person);
  }
  return result;
});
</script>
<template>
  <fieldset class="organization-picker">
    <legend>{{label}}</legend>
    <p aria-live="polite">已选：{{selected?.name||(modelValue?(selectedName||'已选人员'):'未选择')}}</p>
    <label>搜索姓名、部门或团队<input v-model="search" type="search" :aria-label="searchLabel||'搜索'+label" @input="emit('search',search)" @keydown.enter.prevent></label>
    <button v-if="clearLabel" type="button" @click="emit('update:modelValue','')">{{clearLabel}}</button>
    <p class="picker-hint">按部门和团队展开选择</p>
    <div class="organization-tree" role="group" :aria-label="label+'组织树'">
      <details v-for="[departmentId,department] in groups" :key="departmentId" :open="!!search.trim()">
        <summary>{{department.name}}</summary>
        <details v-for="[teamId,team] in department.teams" :key="teamId" :open="!!search.trim()">
          <summary>{{team.name}}</summary>
          <button v-for="person in team.people" :key="person.id" type="button" :aria-label="person.name"
            :aria-pressed="person.id===modelValue" :disabled="!allowInactive&&!!person.status&&person.status!=='ACTIVE'"
            @click="emit('update:modelValue',person.id)">{{person.name}}<span v-if="person.id===modelValue"> · 已选</span></button>
        </details>
      </details>
      <p v-if="!groups.size">暂无匹配员工</p>
    </div>
  </fieldset>
</template>
<style scoped>
.organization-picker{min-width:0;padding:12px;border:1px solid #d6c6a4;border-radius:12px}
.organization-tree{max-height:340px;overflow:auto;margin-top:8px}
.organization-tree details{padding:5px 0 5px 14px}
.organization-tree summary{cursor:pointer;padding:8px;overflow-wrap:anywhere}
.organization-tree button{display:block;margin:5px 0 5px 24px;min-height:40px}
.organization-tree button[aria-pressed=true]{outline:2px solid #896b20;background:#fff1b8}
.organization-picker input{max-width:100%;box-sizing:border-box}.picker-hint{font-size:13px}
</style>
