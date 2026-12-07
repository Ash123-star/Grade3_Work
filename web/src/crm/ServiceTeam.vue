<script setup lang="ts">
import { onMounted, ref } from 'vue';
import PeoplePicker from './PeoplePicker.vue';
import { commandKey, RequestError, useCrm, type Row } from './api';

const props = defineProps<{ id: string }>();
const { call, run, busy, error } = useCrm();
const path = `/customers/${encodeURIComponent(props.id)}/service-team`;
const team = ref<Row>(), conflict = ref<Row>();
const lead = ref(''), founder = ref(''), reason = ref(''), saved = ref(false);
const key = commandKey();
function adopt(row: Row) {
  team.value = row;
  lead.value = row.leadId || '';
  founder.value = row.founderId || '';
  reason.value = '';
  conflict.value = undefined;
}
onMounted(() => run(async () => adopt(await call(path))));
function save() {
  void run(async () => {
    saved.value = false;
    const body = { version: team.value!.version, leadId: lead.value, founderId: founder.value, reason: reason.value.trim() };
    try { adopt(await call(path, body, 'PUT', key(body))); saved.value = true; }
    catch (err) {
      if (err instanceof RequestError && err.code === 'VERSION_CONFLICT') conflict.value = await call(path);
      throw err;
    }
  });
}
</script>
<template>
  <h2>内部服务团队</h2>
  <p v-if="error" role="alert">{{ error }}</p>
  <fieldset v-if="team" :disabled="busy">
    <legend>客户审核分派</legend>
    <p>当前主负责人：{{ team.leadName || '未配置' }}；授权创始人：{{ team.founderName || '未配置' }}</p>
    <div class="crm-grid">
      <fieldset><legend>主负责人</legend><PeoplePicker v-model="lead" :initial-name="team.leadName"/></fieldset>
      <fieldset><legend>授权创始人</legend><PeoplePicker v-model="founder" :initial-name="team.founderName"/></fieldset>
    </div>
    <label>配置原因<input v-model="reason" maxlength="500" @input="saved=false"></label>
    <p v-if="conflict" role="alert">配置已变更：{{conflict.leadName}} / {{conflict.founderName}}。当前输入尚未提交。
      <button type="button" @click="adopt(conflict)">放弃草稿，载入当前配置</button></p>
    <button :disabled="!!conflict || !lead || !founder || !reason.trim()" @click="save">保存服务团队</button>
    <span v-if="saved" role="status">服务团队已保存</span>
  </fieldset>
</template>
