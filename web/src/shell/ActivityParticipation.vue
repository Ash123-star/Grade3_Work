<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import { commandKey, request, RequestError, type Row } from '../crm/api';

const props = defineProps<{ activity: Row; token: string }>();
const emit = defineEmits<{ denied: [string]; close: []; stale: [] }>();
const groups = { customers: '参加客户', employees: '负责与协作员工', unlinked: '待关联记录' };
type Group = keyof typeof groups;
type Page = { items: Row[]; total: number; nextCursor?: string };
const group = ref<Group>('customers'), search = ref(''), filter = ref(''), reason = ref('');
const page = ref<Page>(), cursor = ref(0), selected = ref<Record<string, number>>({});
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
      page.value = undefined; selected.value = {}; reason.value = '';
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
onMounted(() => run(() => load(0)));
onBeforeUnmount(() => lifetime.abort());
</script>
<template>
  <section aria-label="活动参与历史">
    <header><h2>{{ activity.title }}</h2><button type="button" @click="emit('close')">关闭名单</button></header>
    <p>{{ activity.businessDate }}<template v-if="activity.location"> · {{ activity.location }}</template></p>
    <fieldset :disabled="busy">
      <legend>参与历史</legend>
      <button v-for="(label, id) in groups" v-show="id !== 'unlinked' || activity.status === 'ACTIVE'"
        :key="id" type="button" :aria-pressed="group === id" @click="switchGroup(id)">{{ label }}</button>
      <form @submit.prevent="query"><label>名单关键词<input v-model.trim="search" maxlength="128"></label><button>查找</button></form>
      <p v-if="error" role="alert">{{ error }}</p><p v-if="receipt" role="status">{{ receipt }}</p>
      <template v-if="page">
        <p v-if="!page.total">暂无记录</p>
        <ul v-else><li v-for="r in page.items" :key="r.id">
          <label v-if="group === 'unlinked'"><input type="checkbox" :checked="r.id in selected"
            :disabled="!(r.id in selected) && count >= 50" @change="toggle(r)">{{ r.title }} · {{ r.name }} · {{ r.businessDate }}</label>
          <template v-else>{{ r.name }} · {{ r.recordCount }} 条记录
            <template v-if="group === 'employees'">{{ r.responsible ? ' 负责' : '' }}{{ r.collaborator ? ' 协作' : '' }}</template>
          </template>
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
</template>
<style scoped>
header,form{display:flex;align-items:center;gap:12px;flex-wrap:wrap}header{justify-content:space-between}
fieldset{min-width:0}form{margin-block:12px}ul{padding-inline-start:20px}li{margin-block:8px;overflow-wrap:anywhere}
button[aria-pressed="true"]{font-weight:bold;text-decoration:underline}
</style>
