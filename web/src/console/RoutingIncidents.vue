<script setup lang="ts">
import {onMounted, ref} from 'vue';

type Incident = {id:string;kind:string;applicant_id:string;applicant_name:string;cause:string;opened_at:string};
const props=defineProps<{request:(url:string,method?:string,body?:Record<string,unknown>)=>Promise<any>}>();
const rows=ref<Incident[]>([]), offset=ref(0), total=ref(0), busy=ref(false), error=ref('');
const fallback=ref<{applicant:string;name:string;reviewerId:string;version:number;reason:string}|null>(null);
const managers=ref<{id:string;name:string;role:string;business_position?:string}[]>([]);
async function editFallback(row:Incident){
  busy.value=true;error.value='';
  try{
    const current=await props.request(`/api/admin/employees/${encodeURIComponent(row.applicant_id)}/review-fallback`);
    const people=await props.request('/api/admin/managers');
    managers.value=people.filter((person:{role:string;business_position?:string})=>['FOUNDER','DIRECTOR','LEADER'].includes(person.role)||['GENERAL_MANAGER','DEPUTY_GENERAL_MANAGER'].includes(person.business_position??''));
    fallback.value={applicant:row.applicant_id,name:row.applicant_name,reviewerId:current.reviewerId??'',version:current.version,reason:''};
  }catch(e){error.value=e instanceof Error?e.message:'配置读取失败'}finally{busy.value=false}
}
async function saveFallback(){
  if(!fallback.value||busy.value)return;
  busy.value=true;error.value='';
  try{
    const form=fallback.value;
    await props.request(`/api/admin/employees/${encodeURIComponent(form.applicant)}/review-fallback`,'PUT',
      {reviewerId:form.reviewerId,version:form.version,reason:form.reason});
    fallback.value=null;await load(offset.value);
  }catch(e){error.value=e instanceof Error?e.message:'配置保存失败'}finally{busy.value=false}
}
const size=20;
async function load(start:number) {
  busy.value=true; error.value=''; rows.value=[]; total.value=0;
  try {
    const page=await props.request(`/api/reviews/routing-incidents?cursor=${start}&limit=${size}`);
    rows.value=page.items; total.value=page.total; offset.value=start;
  } catch(e) {error.value=e instanceof Error?e.message:'异常列表加载失败';}
  finally {busy.value=false;}
}
onMounted(()=>load(0));
</script>
<template>
  <section class="data-panel" aria-label="待分派申请" :aria-busy="busy">
    <div class="panel-toolbar"><h2>待处理的配置异常</h2><button :disabled="busy" @click="load(offset)">刷新</button></div>
    <p v-if="error" class="alert error" role="alert">{{error}}</p>
    <p v-else-if="busy" role="status">正在加载…</p>
    <p v-else-if="!rows.length" class="empty-state">暂无配置异常</p>
    <div v-else class="table-scroll"><table><thead><tr><th>申请编号 / 类型</th><th>申请员工</th><th>待分派原因</th><th>出现时间</th><th>配置处理</th></tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id"><td>{{row.id}}<small class="cell-note">{{row.kind}}</small></td><td>{{row.applicant_name}}</td><td>{{row.cause}}</td><td>{{new Date(row.opened_at).toLocaleString('zh-CN')}}</td>
        <td><span v-if="row.kind.startsWith('CUSTOMER_')">由有权创始人维护客户服务团队</span>
          <span v-else-if="row.kind==='MEMBERSHIP'||row.kind==='OFFLINE_DELIVERY'">核对专门审核人资格</span>
          <template v-else><RouterLink :to="{path:'/',query:{search:row.applicant_name}}">核对员工直属关系</RouterLink>
            <button :disabled="busy" @click="editFallback(row)">配置后备审核人</button></template></td></tr></tbody></table></div>
    <form v-if="fallback" aria-label="配置后备审核人" @submit.prevent="saveFallback">
      <fieldset :disabled="busy"><legend>{{fallback.name}} · 后备审核负责人</legend>
        <p>仅在直属审核人不可用时启用；不改变客户审核链及专门审核规则。</p>
        <label>后备审核人<select v-model="fallback.reviewerId" aria-label="后备审核人"><option value="">不配置后备</option>
          <option v-for="person in managers.filter(p=>p.id!==fallback!.applicant)" :key="person.id" :value="person.id">{{person.name}}</option></select></label>
        <label>配置原因<textarea v-model="fallback.reason" required maxlength="500"/></label>
        <button type="submit">保存并恢复待分派申请</button><button type="button" @click="fallback=null">取消</button>
      </fieldset>
    </form>
    <footer v-if="!error" class="pagination"><span>共 {{total}} 条</span><div>
      <button :disabled="busy||!offset" @click="load(Math.max(0,offset-size))">上一页</button>
      <button :disabled="busy||offset+size>=total" @click="load(offset+size)">下一页</button></div></footer>
  </section>
</template>
