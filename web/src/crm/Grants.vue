<script setup lang="ts">
import DetailDrawer from '../shared/DetailDrawer.vue';
import { computed, onMounted, ref, watch } from 'vue';
import PeoplePicker from './PeoplePicker.vue';
import ServiceTeam from './ServiceTeam.vue';
import { commandKey, RequestError, useCrm, type Row } from './api';
import { collections, resourceName, shanghaiInput, shanghaiInstant } from './shareScope';
import { enterprise, labels } from './contract';

const props = defineProps<{ id: string; data: Row }>();
const emit = defineEmits<{ saved: [] }>();
const { call, run, busy, error } = useCrm();
const base = '/customers/' + encodeURIComponent(props.id);
const rows = ref<Row[]>([]);
const windows=ref<Row[]>([]),starts=ref(shanghaiInput()),ends=ref(''),reason=ref(''),delegable=ref(false);
const version=ref(props.data.expectedVersion),conflict=ref(false);
let key=commandKey();
const who = ref('');
const checked = ref<string[]>([]);
const notice = ref('');

const holders = computed(() => [...new Map(rows.value.map(row => [row.recipientId, row])).values()]);
const groups = computed<Record<string, Record<string, string>>>(() => ({
  集合: {...collections,'collection:memberDebit':'允许登记会员消费'},
  基础字段: Object.fromEntries(Object.entries(labels)
    .filter(([key]) => !['title', 'content'].includes(key)
      && (props.data.customer.kind === 'ENTERPRISE'
        ? !['gender', 'birthDate'].includes(key)
        : !enterprise.includes(key)))
    .map(([key, label]) => ['field:' + key, label])),
  联系人: Object.fromEntries((props.data.customer.contacts || []).map((row: Row) => ['contact:' + row.id, row.name])),
  补充条目: Object.fromEntries(props.data.entries.map((row: Row) => ['entry:' + row.id, row.title])),
  历史跟进: Object.fromEntries(props.data.progress.map((row: Row) => ['progress:' + row.id, row.stage])),
}));

watch(who, () => {
  notice.value='';checked.value=[];reason.value='';delegable.value=false;starts.value=shanghaiInput();ends.value='';key=commandKey();
});

async function load() {
  [rows.value,windows.value]=await Promise.all([call<Row[]>(base+'/grants'),call<Row[]>(base+'/sharing')]);
}
onMounted(() => run(load));

function save() {
  void run(async () => {
    notice.value = '';
    const body={version:version.value,recipientId:who.value,resources:checked.value,startsAt:shanghaiInstant(starts.value),
      endsAt:shanghaiInstant(ends.value),reason:reason.value,delegable:delegable.value};
    if(ends.value && ends.value<=starts.value)throw new Error('结束时间必须晚于开始时间');
    try{const result=await call(base+'/sharing',body,'POST',key(body));version.value=result.version}
    catch(e){if(e instanceof RequestError && e.status===409)conflict.value=true;throw e}
    checked.value=[];reason.value='';delegable.value=false;key=commandKey();notice.value='授权已保存';
    emit('saved');
    await load();
  });
}
function refreshConflict(){void run(async()=>{
  const latest=await call(base);await load();version.value=latest.expectedVersion;conflict.value=false;
  notice.value='已取得最新版本，请核对共享范围后再提交';emit('saved');
})}
</script>

<template>
  <ServiceTeam :id="id"/>
  <h2>逐项授权</h2>
  <div class="crm-grants" aria-label="资料分享" role="region">
    <aside>
      <PeoplePicker v-model="who"/>
      <h3 v-if="holders.length">历史永久授权</h3>
      <button v-for="row in holders" :key="row.recipientId" :disabled="busy" @click="who=row.recipientId">
        {{row.recipientName}}{{row.recipientStatus==='ACTIVE'?'':'（已停用）'}}：{{rows.filter(r=>r.recipientId===row.recipientId).map(r=>resourceName(r.resource)).join('、')}}
      </button>
    </aside>
    <DetailDrawer v-if="who" title="客户资料分享" :busy="busy" @close="who=''"><p v-if="error" role="alert">{{error}}</p><p v-if="notice" role="status">{{notice}}</p><form @submit.prevent="save">
      <button type="button" :disabled="busy" @click="checked=[...new Set([...checked,'field:name','field:phone','field:email'])]">基础联络预设</button>
      <fieldset v-for="(resources, group) in groups" v-show="Object.keys(resources).length" :key="group" :disabled="busy">
        <legend>{{group}}</legend>
        <label v-for="(label, key) in resources" :key="key"><input v-model="checked" type="checkbox" :value="key">{{label}}</label>
      </fieldset>
      <label>开始时间（上海时间）<input type="datetime-local" v-model="starts" required></label>
      <label>结束时间（上海时间，留空为长期）<input type="datetime-local" v-model="ends"></label>
      <label><input type="checkbox" v-model="delegable">允许委派读取权限</label>
      <label>共享原因<textarea v-model.trim="reason" required maxlength="500"/></label>
      <button :disabled="busy||conflict||!checked.length">保存授权</button>
      <button v-if="conflict" type="button" :disabled="busy" @click="refreshConflict">加载最新版本并核对</button>
    </form></DetailDrawer>
  </div>
  <h3 v-if="windows.length">共享记录</h3>
  <ul><li v-for="w in windows" :key="w.id">{{w.recipientName}} · {{w.resources.map(resourceName).join('、')}} ·
    {{new Date(w.startsAt).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'})}} 至 {{w.endsAt?new Date(w.endsAt).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'}):'长期'}}（上海时间）</li></ul>
  <p v-if="notice&&!who" role="status">{{notice}}</p>
  <p v-if="error&&!who" role="alert">{{error}}</p>
</template>
