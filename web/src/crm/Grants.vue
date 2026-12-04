<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import PeoplePicker from './PeoplePicker.vue';
import { useCrm, type Row } from './api';
import { enterprise, labels } from './contract';

const props = defineProps<{ id: string; data: Row }>();
const emit = defineEmits<{ saved: [] }>();
const { call, run, busy, error } = useCrm();
const base = '/customers/' + encodeURIComponent(props.id) + '/grants';
const rows = ref<Row[]>([]);
const who = ref('');
const checked = ref<string[]>([]);
const notice = ref('');

const holders = computed(() => [...new Map(rows.value.map(row => [row.recipientId, row])).values()]);
const groups = computed<Record<string, Record<string, string>>>(() => ({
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

function syncSelection() {
  checked.value = rows.value.filter(row => row.recipientId === who.value).map(row => row.resource);
}
watch(who, () => {
  notice.value = '';
  syncSelection();
});

async function load() {
  rows.value = await call<Row[]>(base);
  syncSelection();
}
onMounted(() => run(load));

function save(clear = false) {
  void run(async () => {
    notice.value = '';
    await call(base + '/' + encodeURIComponent(who.value), {
      version: props.data.expectedVersion,
      resources: clear ? [] : checked.value,
    }, 'PUT');
    notice.value = clear ? '授权已撤销' : '授权已保存';
    emit('saved');
    await load();
  });
}
</script>

<template>
  <h2>逐项授权</h2>
  <div class="crm-grants">
    <aside>
      <PeoplePicker v-model="who"/>
      <h3>已分享给</h3>
      <button v-for="row in holders" :key="row.recipientId" :disabled="busy" @click="who=row.recipientId">
        {{row.recipientName}}{{row.recipientStatus==='ACTIVE'?'':'（已停用）'}}
      </button>
    </aside>
    <div v-if="who">
      <button :disabled="busy" @click="checked=[...new Set([...checked,'field:name','field:phone','field:email'])]">基础联络预设</button>
      <fieldset v-for="(resources, group) in groups" v-show="Object.keys(resources).length" :key="group" :disabled="busy">
        <legend>{{group}}</legend>
        <label v-for="(label, key) in resources" :key="key"><input v-model="checked" type="checkbox" :value="key">{{label}}</label>
      </fieldset>
      <button :disabled="busy" @click="save()">保存授权</button>
      <button :disabled="busy" @click="save(true)">撤销全部授权</button>
    </div>
  </div>
  <p v-if="notice" role="status">{{notice}}</p>
  <p v-if="error" role="alert">{{error}}</p>
</template>
