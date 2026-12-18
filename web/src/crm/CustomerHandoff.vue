<script setup lang="ts">
import {computed,onMounted,ref,watch} from 'vue';
import {Right,Back,Check} from '@element-plus/icons-vue';
import DetailDrawer from '../shared/DetailDrawer.vue';
import {listPath,useOperations,type HandoffOptions,type Owner,type Customer,type Page} from './operations';
const props=defineProps<{token:string;team:Owner[]}>();
const emit=defineEmits<{denied:[string];reset:[string]}>();
const denied=(m:string)=>emit('denied',m);
const {data,error,loading,load,saving,submit}=useOperations<HandoffOptions>(props.token,denied);
const {data:list,error:listError,load:read,loading:pending}=useOperations<Page>(props.token,denied);
const step=ref(1),source=ref(props.team[0]?.id??''),recipient=ref(''),reason=ref(''),confirming=ref(false);
const search=ref(''),page=ref(1),limit=25;
const chosen=ref(new Map<string,Customer>());
const from=computed(()=>props.team.find(p=>p.id===source.value));
const people=computed(()=>data.value?.people.filter(p=>p.id!==source.value)??[]);
const to=computed(()=>people.value.find(p=>p.id===recipient.value));
const visible=computed(()=>list.value?.items??[]);
const checked=computed(()=>visible.value.length>0&&visible.value.every(c=>chosen.value.has(c.id)));
const missing=computed(()=>visible.value.filter(c=>!chosen.value.has(c.id)).length);
const canProceed=computed(()=>from.value&&to.value&&chosen.value.size>0&&chosen.value.size<=500);
function init(){void load('/handoff')}
onMounted(init);
watch(source,()=>{
  chosen.value.clear();recipient.value='';search.value=reason.value='';page.value=1;
});
function reload(){void read(listPath('OWNER',search.value,page.value,source.value,false,limit))}
watch([step,page,search],([s,,term],prev,cleanup)=>{
  if(s!==2)return;
  if(term!==prev[2]){
    const timer=setTimeout(reload,250);
    cleanup(()=>clearTimeout(timer));
  }else reload();
});
function choose(rows:Customer[],add:boolean){
  for(const c of rows){
    if(!add)chosen.value.delete(c.id);
    else if(!chosen.value.has(c.id)&&chosen.value.size<500)chosen.value.set(c.id,c);
  }
}
function transfer(){
  if(!canProceed.value||!reason.value.trim()||!confirming.value)return;
  const customers=Array.from(chosen.value.values(),c=>({id:c.id,version:c.version}));
  const body={source:source.value,recipient:recipient.value,customers,reason:reason.value.trim()};
  void submit('/handoff',body,()=>emit('reset',`已将 ${customers.length} 位客户交接给 ${to.value?.name}`),
    ()=>emit('reset','客户或归属已有变化，请重新选择并核对。'));
}
</script>
<template>
<section>
  <h2>客户交接</h2><small>变更未归档客户的跟进负责人</small>
  <p v-if="loading" role="status">正在读取交接记录…</p>
  <p v-if="!data&&error" role="alert">{{error}} <button @click="init">重试</button></p>
  <div v-if="data" class="handoff stack">
    <ol><li v-for="(label,i) in ['选择原员工','选择客户','核对交接']" :key="label" :aria-current="step===i+1?'step':undefined"><b>{{i+1}}</b>{{label}}</li></ol>
    <section class="panel">
      <template v-if="step===1">
        <label>原员工
          <select v-model="source" :disabled="!team.length">
            <option v-for="p in team" :key="p.id" :value="p.id">{{p.name}} · {{p.status==='ACTIVE'?(p.title||'在职'):'已停用'}} · {{p.id.slice(-6)}}</option>
          </select>
        </label>
        <div v-if="from" class="summary">
          <div>可交接客户<strong>{{from.total}}</strong></div>
          <div>近期到期<strong>{{from.due}}</strong></div>
          <div>已逾期<strong>{{from.late}}</strong></div>
        </div>
        <p v-else class="empty">暂无可交接的客户</p>
        <p v-if="from&&!people.length" role="alert">暂无符合条件的接收人</p>
      </template>
      <template v-else-if="step===2">
        <div class="line"><h3>{{from?.name}} · 已选 {{chosen.size}} / 500 位</h3>
          <button :disabled="!chosen.size" @click="chosen.clear()">清空已选</button>
        </div>
        <label>接收人<select v-model="recipient">
          <option disabled value="">请选择接收人</option>
          <option v-for="p in people" :key="p.id" :value="p.id">{{p.name}} · {{p.title||'在职'}} · {{p.id.slice(-6)}}</option>
        </select></label>
        <div class="line">
          <label class="pick"><input type="checkbox" :checked="checked" :indeterminate="missing>0&&missing<visible.length" :disabled="!visible.length||chosen.size+missing>500" @change="choose(visible,!checked)">全选本页</label>
          <input v-model="search" type="search" aria-label="搜索客户" placeholder="搜索客户" maxlength="100" @input="page=1">
        </div>
        <p v-if="listError" role="alert">{{listError}} <button @click="reload">重试</button></p>
        <p v-else-if="pending" role="status">正在加载客户…</p>
        <p v-else-if="!visible.length" class="empty">没有匹配的客户</p>
        <label v-for="c in visible" :key="c.id" class="pick row">
          <input type="checkbox" :checked="chosen.has(c.id)" :disabled="chosen.size>=500&&!chosen.has(c.id)" @change="choose([c],!chosen.has(c.id))">
          {{c.name}} <small>{{c.owners}} · {{c.due?'跟进 '+c.due:'未安排跟进'}}</small>
        </label>
        <div v-if="list&&(list.total>limit||page>1)" class="line pager">
          <button :disabled="page===1" @click="page--">上一页</button>
          第 {{page}} 页 · 共 {{list.total}} 位
          <button :disabled="page*limit>=list.total" @click="page++">下一页</button>
        </div>
      </template>
      <template v-else>
        <h3>{{from?.name}} → {{to?.name}} · {{chosen.size}} 位客户</h3>
        <div class="review"><div v-for="c in chosen.values()" :key="c.id" class="line row"><b>{{c.name}}</b><small>现负责人：{{c.owners}}</small></div></div>
        <label>交接原因<textarea v-model="reason" rows="3" maxlength="200" required></textarea></label>
        <small>保留其他共同负责人、独立授权及原有跟进记录。</small>
      </template>
      <footer>
        <button v-if="step>1" @click="step--"><Back/>上一步</button>
        <button v-if="step<3" class="primary" :disabled="step===1?(!from||!people.length):(!canProceed||pending||!!listError)" @click="step++"><Right/>下一步</button>
        <button v-else class="primary" :disabled="!canProceed||!reason.trim()" @click="confirming=true"><Check/>确认交接</button>
      </footer>
    </section>
    <section v-if="step===1&&data.history.length" class="panel">
      <h2>最近交接</h2>
      <div v-for="(item,i) in data.history" :key="i" class="row">
        <div class="line"><b>{{item.source}} → {{item.recipient}} · {{item.amount}} 位</b><small>{{item.time}}</small></div>
        <small>{{item.reason}}</small>
      </div>
    </section>
    <DetailDrawer v-if="confirming" title="确认交接" :busy="saving" @close="confirming=false;error=''">
      <h2>将 {{from?.name}} 的 {{chosen.size}} 位客户交接给 {{to?.name}}？</h2>
      <p>交接原因：{{reason}}</p>
      <p v-if="error" role="alert">{{error}}</p>
      <template #footer>
        <button :disabled="saving" @click="confirming=false;error=''">返回核对</button>
        <button class="primary" :disabled="saving" @click="transfer">{{saving?'正在交接…':'提交交接'}}</button>
      </template>
    </DetailDrawer>
  </div>
</section>
</template>
<style scoped>
.handoff{max-width:920px;margin:30px auto}
ol,li,footer,.pick{display:flex;align-items:center;gap:10px}
ol{padding:0;margin:0;list-style:none;color:#587168}
li:not(:last-child){flex:1}li:not(:last-child):after{content:'';height:1px;flex:1;background:#dfe7e2}
li b{border-radius:50%;border:1px solid #dfe7e2;width:32px;line-height:30px;text-align:center;background:white}
li[aria-current]{font-weight:700;color:var(--brand-emerald)}li[aria-current] b{color:white;background:var(--brand-emerald)}
label:first-child{margin-top:0}.summary{display:grid;grid-template-columns:repeat(3,1fr);padding:20px;background:#f4f8f6;color:#526a60;border-radius:10px;font-size:12px}
.summary strong{display:block;font-size:25px;color:#142d26}
footer{border-top:1px solid #dfebe4;padding-top:18px;margin-top:22px;justify-content:flex-end;flex-wrap:wrap}
input[type=search]{max-width:220px}.pick input{width:18px;height:18px;min-height:18px;flex:none;margin:0;accent-color:#197456}
.row{margin:0;padding:12px 0;border-bottom:1px solid #e1ebe6}.row small{margin-left:auto}
.review{max-height:360px;overflow:auto}
@media(max-width:560px){ol{font-size:12px;justify-content:space-between}li,li:not(:last-child){flex:unset;flex-direction:column;gap:4px}li:after{display:none}.summary{padding:12px;gap:8px}.row{flex-wrap:wrap}}
</style>
