<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import DetailDrawer from '../shared/DetailDrawer.vue';
import {show} from '../crm/contract';
import { commandKey, request, RequestError, type Row } from '../crm/api';

const props = defineProps<{ activity: Row; token: string }>();
const emit = defineEmits<{ denied: [string]; close: []; stale: []; edit: [] }>();
const groups = { customers: '参加客户', employees: '负责与协作员工', unlinked: '待关联记录' };
type Group = keyof typeof groups;
type Page = { items: Row[]; total: number; nextCursor?: string };
const group = ref<Group>('customers'), search = ref(''), filter = ref(''), reason = ref('');
const page = ref<Page>(), cursor = ref(0), selected = ref<Record<string, number>>({});
const person=ref<Row>(),records=ref<Page>(),recordCursor=ref(0),detail=ref<Row>();
const busy = ref(false), error = ref(''), receipt = ref('');
const count = computed(() => Object.keys(selected.value).length);
const lifetime = new AbortController(), key = commandKey(), limit = 20;
const endpoint = `/offline-activities/${encodeURIComponent(props.activity.id)}/participation`;

async function run(action: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try { await action(); }
  catch (e) {
    if (lifetime.signal.aborted) return;
    if (e instanceof RequestError && [401, 403, 404].includes(e.status)) {
      page.value = undefined; selected.value = {}; reason.value = ''; person.value=undefined;records.value=undefined;detail.value=undefined;
      if (e.status === 401) emit('denied', e.message);
      else emit('stale');
    } else error.value = e instanceof Error ? e.message : '名单加载失败';
  } finally { busy.value = false; }
}
async function load(offset: number) {
  page.value = undefined;
  const params = new URLSearchParams({ group: group.value, search: filter.value, cursor: String(offset), limit: String(limit) });
  page.value = await request<Page>(`${endpoint}?${params}`, props.token, lifetime.signal);
  cursor.value = offset;
}
function switchGroup(next: Group) {
  group.value = next; selected.value = {}; reason.value = ''; receipt.value = '';
  search.value = filter.value = ''; void run(() => load(0));
}
function query() {
  filter.value = search.value; selected.value = {}; void run(() => load(0));
}
function toggle(row: Row) {
  if (row.id in selected.value) delete selected.value[row.id];
  else if (count.value < 50) selected.value[row.id] = row.version;
}
async function link() {
  const body = { version: props.activity.version, reason: reason.value, records: { ...selected.value } };
  try {
    const response = await request(endpoint, props.token, lifetime.signal, body, 'POST', key(body));
    receipt.value = `已关联 ${response.linked} 条记录`;
    reason.value = ''; selected.value = {}; await load(0);
  } catch (e) {
    if (!(e instanceof RequestError) || e.status !== 409) throw e;
    // Reload the parent activity version and candidates; never replay a stale selection.
    emit('stale');
  }
}
async function loadRecords(offset=0){
  records.value=undefined;detail.value=undefined;
  const params=new URLSearchParams({activityId:props.activity.id,cursor:String(offset),limit:'20',
    [group.value==='customers'?'customerId':'employeeId']:person.value!.id});
  const result=await request<Page>('/offline-deliveries?'+params,props.token,lifetime.signal);
  if(lifetime.signal.aborted)return;records.value=result;recordCursor.value=offset;
}
function openPerson(row:Row){person.value=row;records.value=undefined;detail.value=undefined;void run(()=>loadRecords());}
async function openRecord(id:string){detail.value=undefined;const result=await request('/offline-deliveries/'+encodeURIComponent(id),props.token,lifetime.signal);
  if(result.activityId!==props.activity.id)throw new Error('记录所属活动已变化，请重新读取名单');
  if(!lifetime.signal.aborted)detail.value=result;
}
onMounted(() => run(() => load(0)));
onBeforeUnmount(() => lifetime.abort());
</script>
<template>
  <section aria-label="活动参与历史">
    <header><h2>{{ activity.title }}</h2><button type="button" @click="emit('edit')">编辑活动</button><button type="button" @click="emit('close')">关闭名单</button></header>
    <p>{{ activity.businessDate }}<template v-if="activity.location"> · {{ activity.location }}</template></p>
    <fieldset :disabled="busy">
      <legend>参与历史</legend>
      <button v-for="(label, id) in groups" v-show="id !== 'unlinked' || activity.status === 'ACTIVE'"
        :key="id" type="button" :aria-pressed="group === id" @click="switchGroup(id)">{{ label }}</button>
      <form @submit.prevent="query"><label>名单关键词<input v-model.trim="search" maxlength="128"></label><button>查找</button></form>
      <p v-if="error&&!person" role="alert">{{ error }}</p><p v-if="receipt" role="status">{{ receipt }}</p>
      <template v-if="page">
        <p v-if="!page.total">暂无记录</p>
        <ul v-else><li v-for="r in page.items" :key="r.id">
          <label v-if="group === 'unlinked'"><input type="checkbox" :checked="r.id in selected"
            :disabled="!(r.id in selected) && count >= 50" @change="toggle(r)">{{ r.title }} · {{ r.name }} · {{ r.businessDate }}</label>
          <button v-else type="button" @click="openPerson(r)">{{ r.name }} · {{ r.recordCount }} 条记录
            <template v-if="group === 'employees'">{{ r.responsible ? ' 负责' : '' }}{{ r.collaborator ? ' 协作' : '' }}</template>
          </button>
        </li></ul>
        <button v-if="cursor" @click="run(() => load(Math.max(0,cursor-limit)))">上一页名单</button>
        <button v-if="page.nextCursor" @click="run(() => load(Number(page?.nextCursor)))">下一页名单</button>
        <form v-if="group === 'unlinked'" @submit.prevent="run(link)">
          <label>关联原因<input v-model.trim="reason" required maxlength="500"></label>
          <button :disabled="!count || !reason">确认关联（{{ count }}）</button>
        </form>
      </template>
    </fieldset>
  </section>
  <DetailDrawer v-if="person" :title="person.name+' · 本次活动记录'" @close="person=undefined;records=undefined;detail=undefined">
    <p v-if="error" role="alert">{{error}}</p><p v-if="busy" role="status">正在读取记录…</p>
    <template v-if="records"><p v-if="!records.total">暂无可查看的记录，名单数量不代表正文读取权限。</p>
    <ul><li v-for="r in records.items" :key="r.id"><button :disabled="busy" @click="run(()=>openRecord(r.id))">{{r.title}} · {{r.businessDate}}</button><p>{{r.customerName}} · {{r.ownerName}} · {{show('deliveryStatus',r.deliveryStatus)}}</p></li></ul>
    <button v-if="recordCursor" :disabled="busy" @click="run(()=>loadRecords(recordCursor-20))">上一页记录</button><button v-if="records.nextCursor" :disabled="busy" @click="run(()=>loadRecords(Number(records?.nextCursor)))">下一页记录</button></template>
    <button v-else-if="!busy" @click="run(()=>loadRecords(recordCursor))">重试读取记录</button>
    <DetailDrawer v-if="detail" :title="detail.title" @close="detail=undefined"><dl>
      <dt>客户</dt><dd>{{detail.customerName}}</dd><dt>业务日期</dt><dd>{{detail.businessDate}}</dd><dt>负责人</dt><dd>{{detail.ownerName}}</dd>
      <dt>协作员工</dt><dd>{{(detail.participantDetails??[]).map((p:Row)=>p.name).join('、')||'无'}}</dd>
      <dt>活动状态</dt><dd>{{show('activityStatus',detail.activityStatus)}}</dd><dt>服务状态</dt><dd>{{show('deliveryStatus',detail.deliveryStatus)}}</dd>
      <dt>活动结束时间</dt><dd>{{show('createdAt',detail.endedAt)}}</dd><dt>交付时间</dt><dd>{{show('createdAt',detail.deliveredAt)}}</dd>
    </dl><p v-if="detail.pendingReview">存在待审变更，当前展示为已生效内容。</p></DetailDrawer>
  </DetailDrawer>
</template>
<style scoped>
header,form{display:flex;align-items:center;gap:12px;flex-wrap:wrap}header{justify-content:space-between}
fieldset{min-width:0}form{margin-block:12px}ul{padding-inline-start:20px}li{margin-block:8px;overflow-wrap:anywhere}
button[aria-pressed="true"]{font-weight:bold;text-decoration:underline}
</style>
