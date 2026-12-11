<script setup lang="ts">
import {computed,ref} from 'vue';
import {ArrowRight} from '@element-plus/icons-vue';
type Row=Record<string,any>;
const props=defineProps<{rows:Row[];search:string;department:string}>(),emit=defineEmits<{select:[Row]}>();
const expanded=ref<Record<string,boolean>>({}),focusId=ref('');
const roles:Record<string,string>={FOUNDER:'创始人',DIRECTOR:'部门负责人',LEADER:'团队长',ADMIN:'管理员',EMPLOYEE:'员工'};
const positions:Record<string,string>={GENERAL_MANAGER:'总经理',DEPUTY_GENERAL_MANAGER:'分管副总'};
const state:Record<string,string>={ACTIVE:'已启用',DISABLED:'已停用',PENDING:'待确认'};
const graph=computed(()=>{
 const byId=new Map(props.rows.map(r=>[r.id,r])),parent=new Map<string,string>(),issues=new Map<string,string>();
 for(const r of props.rows){if(r.manager_id&&byId.has(r.manager_id))parent.set(r.id,r.manager_id);else if(r.manager_id)issues.set(r.id,'上级不在当前目录');}
 for(const r of props.rows){const seen=new Set<string>();let id=r.id;while(parent.has(id)){if(seen.has(id)){for(const node of seen)issues.set(node,'汇报关系异常');parent.delete(id);break;}seen.add(id);id=parent.get(id)!;}}
 const children=new Map<string,Row[]>();for(const r of props.rows){const key=parent.get(r.id)||'';children.set(key,[...(children.get(key)||[]),r]);}
 const hits=new Set<string>(),wanted=new Set<string>(),term=props.search.trim().toLocaleLowerCase();
 for(const r of props.rows)if((!props.department||r.department_id===props.department)&&(!term||[r.name,r.account,r.phone].some(v=>String(v??'').toLocaleLowerCase().includes(term)))){hits.add(r.id);let id=r.id;while(id&&!wanted.has(id)){wanted.add(id);id=parent.get(id)||'';}}
 return {byId,parent,children,issues,hits,wanted,filter:!!(term||props.department)};
});
const visible=computed(()=>{
 const g=graph.value,result:{row:Row;depth:number;count:number;open:boolean;context:boolean;issue?:string}[]=[];
 const stack=(g.children.get('')||[]).slice().reverse().map(row=>({row,depth:0}));
 while(stack.length){const {row,depth}=stack.pop()!;if(!g.wanted.has(row.id))continue;const children=(g.children.get(row.id)||[]).filter(r=>g.wanted.has(r.id));const open=children.length>0&&(g.filter||(expanded.value[row.id]??depth===0));result.push({row,depth,count:(g.children.get(row.id)||[]).length,open,context:!g.hits.has(row.id),issue:g.issues.get(row.id)});if(open)for(const child of children.slice().reverse())stack.push({row:child,depth:depth+1});}
 return result;
});
function toggle(id:string,open:boolean){expanded.value={...expanded.value,[id]:!open};}
function keyboard(event:KeyboardEvent,item:typeof visible.value[number]){
 if(event.target!==event.currentTarget)return;
 const el=event.currentTarget as HTMLElement,items=Array.from(el.closest('[role=tree]')!.querySelectorAll<HTMLElement>('[role=treeitem]')),index=items.indexOf(el);
 const focus=(n:number)=>{const next=items[Math.max(0,Math.min(items.length-1,n))];focusId.value=next.dataset.id||'';next.focus();};
 if(event.key==='ArrowDown')focus(index+1);else if(event.key==='ArrowUp')focus(index-1);else if(event.key==='Home')focus(0);else if(event.key==='End')focus(items.length-1);
 else if(event.key==='ArrowRight'&&item.count)expanded.value={...expanded.value,[item.row.id]:true};else if(event.key==='ArrowLeft'){if(item.open)expanded.value={...expanded.value,[item.row.id]:false};else{const parent=graph.value.parent.get(item.row.id);const n=items.findIndex(e=>e.dataset.id===parent);if(n>=0)focus(n);}}
 else if(event.key==='Enter'||event.key===' ')emit('select',item.row);else return;event.preventDefault();
}
</script>
<template><div class="tree-toolbar"><p>按直属汇报关系排列 <span>{{graph.hits.size}} 位员工</span></p><div><button @click="expanded=Object.fromEntries(rows.map(r=>[r.id,true]))">全部展开</button><button :disabled="graph.filter" @click="expanded=Object.fromEntries(rows.map(r=>[r.id,false]))">全部收起</button></div></div>
<p v-if="!visible.length" class="tree-empty">没有匹配的员工，请调整搜索或部门条件。</p>
<div v-else role="tree" aria-label="员工汇报关系" class="employee-tree">
<div v-for="item in visible" :key="item.row.id" role="treeitem" :aria-level="item.depth+1" :aria-expanded="item.count?item.open:undefined" :aria-label="item.row.name+'，'+(positions[item.row.business_position]||roles[item.row.role]||'员工')" :tabindex="focusId===item.row.id||!visible.some(v=>v.row.id===focusId)&&visible[0]===item?0:-1" :data-id="item.row.id" :style="{'--depth':Math.min(item.depth,8)}" class="tree-row" :class="{context:item.context}" @focus="focusId=item.row.id" @keydown="keyboard($event,item)" @click="($event.currentTarget as HTMLElement).focus();emit('select',item.row)">
<button v-if="item.count" class="tree-toggle" tabindex="-1" :aria-label="(item.open?'收起':'展开')+item.row.name+'的下属'" @click.stop="toggle(item.row.id,item.open)"><ArrowRight :class="{open:item.open}"/></button><span v-else class="tree-spacer"/>
<span class="tree-avatar" :class="{leader:item.count}">{{Array.from(item.row.name||'?')[0]}}</span>
<div class="tree-identity"><strong>{{item.row.name}}</strong><span>{{positions[item.row.business_position]||roles[item.row.role]||'员工'}} <i v-if="item.context">上级路径</i></span><small v-if="item.issue" class="tree-warning">{{item.issue}}</small></div>
<div class="tree-department">{{item.row.department||'未分配部门'}}<small>{{item.row.team_name||''}}</small></div>
<span class="tree-state" :class="item.row.status">{{state[item.row.status]||item.row.status}}</span><span class="tree-count">{{item.count?item.count+' 位直属下属':'查看资料'}}</span><ArrowRight class="tree-next"/>
</div></div></template>
<style scoped>
.tree-toolbar{display:flex;justify-content:space-between;align-items:center;padding:16px 22px;gap:12px;border-bottom:1px solid #edf0eb}.tree-toolbar p{margin:0;font-size:12px;color:#78867b}.tree-toolbar p span{margin-left:12px;color:#355f4d}.tree-toolbar button{border:0;background:transparent;font-size:12px;min-height:34px;padding:5px 9px}.employee-tree{padding:8px 14px 18px}.tree-row{display:flex;align-items:center;gap:12px;min-height:78px;padding:12px 14px 12px calc(8px + var(--depth)*26px);border-bottom:1px solid #edf0ec;cursor:pointer;border-radius:8px;outline-offset:-3px}.tree-row:hover{background:#f5f8f4}.tree-row:focus-visible{outline:2px solid #448a75;background:#f0f5f1}.tree-toggle,.tree-spacer{width:26px;flex:none}.tree-toggle{padding:4px;min-height:30px;border:0;background:transparent}.tree-toggle svg{width:15px;height:15px;transition:transform .15s}.tree-toggle .open{transform:rotate(90deg)}.tree-avatar{width:40px;height:40px;border-radius:12px;background:#eef0ee;display:grid;place-items:center;color:#65756a;font-weight:600;flex:none}.tree-avatar.leader{background:#e2eee6;color:#35694d}.tree-identity{flex:1;min-width:90px;overflow-wrap:anywhere}.tree-identity strong{display:block;font-size:14px}.tree-identity span,.tree-department,.tree-count{font-size:12px;color:#7b897e}.tree-identity i{font-size:10px;font-style:normal;color:#839285;margin-left:8px}.tree-department{width:20%;overflow-wrap:anywhere}.tree-state{border-radius:5px;padding:2px 7px;font-size:11px;color:#7e7050;background:#f6f1e6;white-space:nowrap}.tree-state.ACTIVE{background:#edf4ef;color:#4e7a5f}.tree-state.DISABLED{background:#f1efed;color:#91877b}.tree-count{min-width:83px;text-align:right}.tree-next{width:15px;height:15px;color:#9aa59c}.tree-warning{font-size:11px;color:#9b603a}.tree-empty{padding:40px;color:#738075;text-align:center}
@media(max-width:760px){.tree-department,.tree-count{display:none}.employee-tree{padding:4px}.tree-row{padding-left:calc(2px + min(var(--depth),4)*12px);gap:7px;min-height:74px}.tree-avatar{width:32px;height:32px;border-radius:10px}.tree-identity{min-width:0}.tree-next{display:none}.tree-toolbar{padding:12px;flex-wrap:wrap}.tree-identity strong{font-size:13px}}
</style>
