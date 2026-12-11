<script setup lang="ts">
import {onMounted, ref} from 'vue';

type Incident = {id:string;kind:string;applicant_name:string;cause:string;opened_at:string;expected_version:number};
type Candidate = {id:string;name:string;role:string;business_position:string};
type Config = {reviewerId:string;reviewerName?:string;version:number;candidates:Candidate[]};
const props=defineProps<{request:(url:string,method?:string,body?:Record<string,any>)=>Promise<any>}>();
const rows=ref<Incident[]>([]), offset=ref(0), total=ref(0), busy=ref(false), error=ref('');
const config=ref<Config|null>(null), configPick=ref(''), configReason=ref(''), picked=ref<Record<string,string>>({});
const size=20;
async function load(start:number) {
  busy.value=true; error.value=''; rows.value=[]; total.value=0;
  try {
    const page=await props.request(`/api/reviews/routing-incidents?cursor=${start}&limit=${size}`);
    rows.value=page.items; total.value=page.total; offset.value=start;
    try {
      config.value=await props.request('/api/reviews/fallback-reviewer');
      configPick.value=config.value?.reviewerId ?? '';
    } catch { config.value=null; configPick.value=''; }
  } catch(e) {error.value=e instanceof Error?e.message:'异常列表加载失败';}
  finally {busy.value=false;}
}
async function saveConfig(){
  if(!config.value)return;
  busy.value=true;error.value='';
  try{
    config.value=await props.request('/api/reviews/fallback-reviewer','PUT',
      {reviewerId:configPick.value,version:config.value.version,reason:configReason.value});
    configReason.value='';
    await load(offset.value);
  }catch(e){error.value=e instanceof Error?e.message:'后备审核人保存失败';}
  finally{busy.value=false;}
}
async function assign(row:Incident){
  const reviewerId=picked.value[row.id];
  if(!reviewerId)return;
  busy.value=true;error.value='';
  try{
    await props.request(`/api/reviews/${row.id}/reviewer`,'POST',{reviewerId,expectedVersion:row.expected_version});
    await load(offset.value);
  }catch(e){error.value=e instanceof Error?e.message:'指派失败';}
  finally{busy.value=false;}
}
onMounted(()=>load(0));
</script>
<template>
  <section class="data-panel" aria-label="待分派申请" :aria-busy="busy">
    <div class="panel-toolbar"><h2>待处理的配置异常</h2><button :disabled="busy" @click="load(offset)">刷新</button></div>
    <form class="fallback-config" @submit.prevent="saveConfig">
      <h3>公司后备审核人</h3>
      <p class="muted">无直属上级时优先路由到该人员；申请本人不能自审。</p>
      <select v-model="configPick" aria-label="选择后备审核人" :disabled="busy||!config">
        <option value="">未配置（不自动兜底）</option>
        <option v-for="c in config?.candidates || []" :key="c.id" :value="c.id">{{ c.name }}（{{ c.role }}）</option>
      </select>
      <input v-model.trim="configReason" maxlength="500" placeholder="配置原因（必填）" aria-label="配置原因" :disabled="busy">
      <button :disabled="busy||!configReason.trim()">保存后备配置</button>
      <small v-if="config" class="cell-note">当前版本 v{{config.version}}<template v-if="config.reviewerName"> · {{config.reviewerName}}</template></small>
    </form>
    <p v-if="error" class="alert error" role="alert">{{error}}</p>
    <p v-else-if="busy" role="status">正在加载…</p>
    <p v-else-if="!rows.length" class="empty-state">暂无配置异常</p>
    <div v-else class="table-scroll"><table><thead><tr><th>申请编号 / 类型</th><th>申请员工</th><th>待分派原因</th><th>出现时间</th><th>配置处理</th></tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id"><td>{{row.id}}<small class="cell-note">{{row.kind}}</small></td><td>{{row.applicant_name}}</td><td>{{row.cause}}</td><td>{{new Date(row.opened_at).toLocaleString('zh-CN')}}</td>
        <td><span v-if="row.kind.startsWith('CUSTOMER_')">由有权创始人维护客户服务团队</span>
          <span v-else-if="row.kind==='MEMBERSHIP'||row.kind==='OFFLINE_DELIVERY'">核对专门审核人资格</span>
          <template v-else>
            <select v-model="picked[row.id]" aria-label="选择该申请的审核人" :disabled="busy">
              <option value="">选择后备审核人</option>
              <option v-for="c in config?.candidates || []" :key="c.id" :value="c.id">{{ c.name }}</option>
            </select>
            <button :disabled="busy||!picked[row.id]" @click="assign(row)">指派</button>
            <RouterLink :to="{path:'/employees',query:{search:row.applicant_name}}">核对员工直属关系</RouterLink>
          </template></td></tr></tbody></table></div>
    <footer v-if="!error" class="pagination"><span>共 {{total}} 条</span><div>
      <button :disabled="busy||!offset" @click="load(Math.max(0,offset-size))">上一页</button>
      <button :disabled="busy||offset+size>=total" @click="load(offset+size)">下一页</button></div></footer>
  </section>
</template>
<style scoped>
.fallback-config{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin:12px 0 18px;padding:14px;border:1px solid #e1e8e0;border-radius:12px;background:#f8fbf8}
.fallback-config h3{margin:0;font-size:15px}.fallback-config .muted{margin:0;flex-basis:100%;color:#62756c;font-size:12px}
.fallback-config select,.fallback-config input{min-height:40px;max-width:260px}
</style>
