<script setup lang="ts">
import {onMounted, ref} from 'vue';

type Incident = {id:string;kind:string;applicant_name:string;cause:string;opened_at:string};
const props=defineProps<{request:(url:string)=>Promise<{items:Incident[];total:number}>}>();
const rows=ref<Incident[]>([]), offset=ref(0), total=ref(0), busy=ref(false), error=ref('');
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
        <td><span v-if="['CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE'].includes(row.kind)">由有权创始人维护客户服务团队</span>
          <span v-else-if="row.kind==='MEMBERSHIP'||row.kind==='OFFLINE_DELIVERY'">核对专门审核人资格</span>
          <RouterLink v-else :to="{path:'/employees',query:{search:row.applicant_name}}">核对员工直属关系</RouterLink></td></tr></tbody></table></div>
    <footer v-if="!error" class="pagination"><span>共 {{total}} 条</span><div>
      <button :disabled="busy||!offset" @click="load(Math.max(0,offset-size))">上一页</button>
      <button :disabled="busy||offset+size>=total" @click="load(offset+size)">下一页</button></div></footer>
  </section>
</template>
