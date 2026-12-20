<script setup lang="ts">
import { Button } from '../shell/ui/button';
import { Input } from '../shell/ui/input';
import { Checkbox } from '../shell/ui/checkbox';
import { Textarea } from '../shell/ui/textarea';
import { NativeSelect } from '../shell/ui/native-select';
import { downloadBlob } from './employee-documents';
import WorkDialog from '../shell/ui/WorkDialog.vue';

import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import {
  UploadCloud as UploadFilled,
  RefreshCw as Refresh,
  Eye as View,
  EyeOff as Hide,
} from 'lucide-vue-next';
import { request, RequestError, commandKey, type Row } from '../shared/api';
import { requestKey } from '../shared/requestKey';
import { ageFromIdCard, nameError, phoneError } from '../console/employee-input';
const props = defineProps<{ token: string; departments: Row[]; teams: Row[]; managers: Row[] }>();
const emit = defineEmits<{ close: []; committed: [number]; denied: [string] }>();
const base = '/admin/console/contracts/intake',
  life = new AbortController(),
  key = commandKey();
const input = ref<InstanceType<typeof Input>>(),
  batch = ref<Row>(),
  error = ref('');
const pending = ref(false),
  busy = ref(false),
  items = ref<Row[]>([]),
  current = ref(0),
  visible = ref(false);
const recent = ref<Row[]>([]),
  edited = ref(false);
const item = computed(() => items.value[current.value]),
  f = computed<Row>(() => item.value?.fields || {});
const selected = computed(() => items.value.filter((r) => r.selected));
const teams = computed(() => props.teams.filter((t) => t.department_id === f.value.departmentId));
const managers = computed(() =>
  props.managers.filter(
    (m) =>
      m.department_id === f.value.departmentId &&
      (['LEADER', 'DIRECTOR', 'FOUNDER'].includes(m.role) ||
        (m.business_position && m.business_position !== 'NONE')),
  ),
);
const labels: Record<string, string> = {
  QUEUED: '等待',
  PARSING: '解析中…',
  VALID: '已完成',
  FAILED: '解析失败',
  IGNORED: '已忽略',
};
const fieldByCode: Record<string, string> = {
  SIGNED_DATE_NOT_FOUND: 'signedOn',
  SIGNED_DATE_AUTO_ONLY: 'signedOn',
  SIGNED_DATE_INVALID: 'signedOn',
  INVALID_SALARY: 'monthlySalary',
  PHONE_MATCHED: 'phone',
  ID_CARD_MATCHED: 'idCardNumber',
  ACCOUNT_TAKEN: 'account',
  SAME_NAME_ONLY: 'name',
  EMPLOYEE_INACTIVE: 'employeeId',
  PROOF_ROLE_MISMATCH: 'proofType',
};
const messageByCode: Record<string, string> = {
  SIGNED_DATE_NOT_FOUND: '合同封面未识别到签署日期，请核对原件或重新上传清晰的合同封面',
  SIGNED_DATE_AUTO_ONLY: '合同签署日期以封面识别结果为准，无需手动填写',
  SIGNED_DATE_INVALID: '合同签署日期格式无效，请核对封面日期',
  INVALID_SALARY: '月薪须为 0 至 999999999.99 元，最多保留两位小数',
  PHONE_MATCHED: '手机号已匹配现有员工，请选择关联已有员工，不能重复新建',
  ID_CARD_MATCHED: '身份证号已匹配现有员工，请选择关联已有员工，不能重复新建',
  ACCOUNT_TAKEN: '登录账号已被使用，请更换账号',
  SAME_NAME_ONLY: '存在同名员工，请确认不是同一人后再新建',
  DUPLICATE_ORIGINAL: '该合同已归档或为待签草稿，不能重复导入；如需更新请发起合同修订',
  EMPLOYEE_INACTIVE: '匹配员工已停用，请先核实员工状态，不能关联或重复新建',
  PROOF_ROLE_MISMATCH: '签署材料类型与员工角色不匹配',
};
function intakeMessage(e: RequestError) {
  return e.message || messageByCode[e.code] || '操作失败，请重试';
}
const processed = computed(
  () => batch.value?.files.filter((r: Row) => !['QUEUED', 'PARSING'].includes(r.status)).length || 0,
);
const rejects = computed<Row[]>(() => [
  ...(batch.value?.ignoredItems || []),
  ...(batch.value?.failedItems || []),
]);
const password = () => requestKey().slice(0, 16) + 'A!2b';
let timer: number;
function focus(i: number) {
  current.value = i;
  visible.value = false;
  error.value = '';
}
function fail(e: unknown) {
  if (life.signal.aborted) return;
  if (e instanceof RequestError) {
    if (e.status === 401) {
      emit('denied', e.message);
      return;
    }
    if ([403, 404].includes(e.status)) {
      items.value = [];
      batch.value = undefined;
      pending.value = false;
      recent.value = [];
    }
    const message = intakeMessage(e);
    const i = items.value.findIndex((r) => r.itemId === e.details.itemId);
    if (i >= 0) {
      focus(i);
      if (e.code === 'SAME_NAME_ONLY') item.value.nameConflict = true;
      const field = fieldByCode[e.code];
      item.value.errors = {
        ...(e.details.fieldErrors || {}),
        ...(field ? { [field]: message } : {}),
      };
    }
    error.value = message;
    return;
  }
  error.value = e instanceof Error ? e.message : '请求失败，请重试';
}
async function loadRecent() {
  try {
    recent.value = await request<Row[]>(base, props.token, life.signal);
  } catch (e) {
    if (!batch.value && !busy.value) fail(e);
  }
}
async function poll(id: string = batch.value?.batchId) {
  if (!id || life.signal.aborted) return;
  error.value = '';
  try {
    const next = await request(`${base}/${id}`, props.token, life.signal);
    if (next.status === 'COMMITTED') {
      pending.value = false;
      batch.value = undefined;
      error.value = '该批次已录入';
      void loadRecent();
      return;
    }
    batch.value = next;
    if (['QUEUED', 'PARSING'].includes(next.status)) {
      pending.value = true;
      timer = window.setTimeout(poll, 1500);
      return;
    }
    pending.value = false;
    items.value = next.validItems.map((r: Row) => ({
      ...r,
      selected: false,
      errors: {},
      writeDuties: false,
      fields: {
        proofType: 'EMPLOYMENT_CONTRACT',
        account: 'emp_' + r.itemId.slice(0, 8),
        password: password(),
        managerId: '',
        gender: '',
        ...r.fields,
      },
    }));
  } catch (e) {
    fail(e);
  }
}
async function resume(id: string) {
  if (busy.value || batch.value) return;
  busy.value = true;
  try {
    await poll(id);
  } finally {
    busy.value = false;
  }
}
async function progress() {
  const stream = new AbortController();
  const abort = () => stream.abort();
  const timeout = window.setTimeout(abort, 65000);
  life.signal.addEventListener('abort', abort, { once: true });
  try {
    const res = await fetch(`/api${base}/${batch.value!.batchId}/events`, {
      headers: { Authorization: `Bearer ${props.token}`, Accept: 'text/event-stream' },
      cache: 'no-store',
      signal: stream.signal,
    });
    if (!res.ok || !res.body) return;
    const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
    let buffer = '';
    for (;;) {
      const part = await reader.read();
      if (part.done) break;
      buffer += part.value;
      const lines = buffer.split(/\r?\n/);
      buffer = lines.pop() || '';
      for (const line of lines)
        if (line.startsWith('data:')) {
          const event = JSON.parse(line.slice(5));
          const file = batch.value?.files.find((r: Row) => r.itemId === event.itemId);
          if (file) file.status = event.status;
        }
    }
  } catch {
    /* A dropped event stream resumes via the authoritative batch report. */
  } finally {
    clearTimeout(timeout);
    life.signal.removeEventListener('abort', abort);
    abort();
    await poll();
  }
}
async function upload(list?: FileList | null) {
  if (!list?.length || busy.value || pending.value) return;
  const files = Array.from(list);
  if (input.value) input.value.$el.value = '';
  if (
    files.length > 20 ||
    files.some((file) => file.size > 10485760) ||
    files.reduce((s, file) => s + file.size, 0) > 52428800
  ) {
    error.value = '最多 20 份，单份不超过 10 MiB，合计不超过 50 MiB';
    return;
  }
  const body = new FormData();
  for (const file of files) {
    if (!/\.(png|jpe?g|webp|docx|pdf)$/i.test(file.name)) {
      error.value = '仅支持 PNG、JPEG、WebP、PDF 和 DOCX';
      return;
    }
    body.append('files[]', file);
  }
  error.value = '';
  busy.value = true;
  try {
    batch.value = await request(base, props.token, life.signal, body);
    pending.value = true;
    void progress();
  } catch (e) {
    fail(e);
  } finally {
    busy.value = false;
  }
}
async function downloadSource(r: Row) {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    const file = await request<Blob>(
      `${base}/${encodeURIComponent(batch.value!.batchId)}/items/${encodeURIComponent(r.itemId)}/original`,
      props.token,
      life.signal,
      undefined,
      'GET',
      undefined,
      true,
    );
    life.signal.throwIfAborted();
    downloadBlob(file, r.filename);
  } catch (e) {
    fail(e);
  } finally {
    busy.value = false;
  }
}
function supplement(r: Row) {
  const old = items.value.findIndex((x) => x.itemId === r.itemId);
  if (old !== -1) {
    focus(old);
    return;
  }
  items.value.push({
    ...r,
    manual: true,
    matchAction: 'CREATE_NEW',
    errors: {},
    warnings: [],
    selected: false,
    fields: {
      ...r.fields,
      account: 'emp_' + r.itemId.slice(0, 8),
      password: password(),
      proofType: 'EMPLOYMENT_CONTRACT',
    },
  });
  focus(items.value.length - 1);
}
function prepare(r: Row) {
  const { itemId, version, matchAction, fields: x } = r;
  const {
    account,
    password,
    phone,
    name,
    departmentId,
    teamId,
    managerId,
    gender,
    idCardNumber,
    contractTitle,
    startsOn,
    endsOn,
    signedOn,
    monthlySalary,
  } = x;
  if (r.manual && (!x.manualReason?.trim() || !x.identityConfirmed))
    throw Error('请对照原件核实身份并填写人工核对原因');
  const create = matchAction === 'CREATE_NEW';
  if (create && (x.sameNameOnly || r.nameConflict) && !x.identityConfirmed)
    throw Error('请核实员工是否为不同人员');
  if (x.proofType === 'FOUNDER_APPOINTMENT' && !x.identityConfirmed) throw Error('请核实创始人身份');
  if (!signedOn)
    throw Error('合同封面未识别到签署日期，请核对原件或重新上传清晰的合同封面');
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(new Date());
  if (!x.signedConfirmed || signedOn > today || signedOn > endsOn)
    throw Error('请核对封面签署日期并确认签署件');
  if (!contractTitle?.trim() || !startsOn || !endsOn || endsOn < startsOn)
    throw Error('请核对合同名称和起止日期');
  if (r.writeDuties && !x.duties?.trim()) throw Error('请填写工作职责');
  const salary = String(monthlySalary ?? '').trim();
  if (salary && !/^\d{1,9}(\.\d{1,2})?$/.test(salary))
    throw Error('月薪须为 0 至 999999999.99 元，最多保留两位小数');
  if (create) {
    if (!name || nameError(name) || phoneError(phone || '') || !gender || ageFromIdCard(idCardNumber) == null)
      throw Error('请核对姓名、手机号、性别和身份证号');
    if (!departmentId || !teamId || !managerId || !account || password.length < 12)
      throw Error('请补全组织与账号信息');
  }
  return {
    itemId,
    version,
    matchAction,
    contractTitle,
    startsOn,
    endsOn,
    signedConfirmed: true,
    proofType: x.proofType || 'EMPLOYMENT_CONTRACT',
    identityConfirmed: !!x.identityConfirmed,
    ...(salary ? { monthlySalary: salary } : {}),
    ...(r.manual ? { manualReason: x.manualReason.trim() } : {}),
    ...(create
      ? {
          employee: {
            account,
            password,
            phone,
            name,
            departmentId,
            teamId,
            managerId,
            gender,
            idCardNumber,
            businessPosition: 'NONE',
          },
        }
      : { employeeId: r.matchedEmployeeId, employeeVersion: x.employeeVersion }),
    ...(r.writeDuties ? { duties: x.duties, dutiesVersion: create ? 0 : x.dutiesVersion } : {}),
  };
}
async function commit() {
  if (busy.value || !selected.value.length) return;
  busy.value = true;
  error.value = '';
  try {
    const body = {
      items: selected.value.map((r) => {
        r.errors = {};
        try {
          return prepare(r);
        } catch (e) {
          focus(items.value.indexOf(r));
          throw e;
        }
      }),
    };
    await request(
      `${base}/${batch.value!.batchId}/commit`,
      props.token,
      life.signal,
      body,
      'POST',
      key(body),
    );
    emit('committed', body.items.length);
  } catch (e) {
    fail(e);
  } finally {
    busy.value = false;
  }
}
function close() {
  if (busy.value) return;
  if (edited.value && !window.confirm('关闭后不保留未提交的修改和勾选，确认关闭？')) return;
  emit('close');
}
onMounted(() => {
  void loadRecent();
});
onBeforeUnmount(() => {
  life.abort();
  clearTimeout(timer);
});
</script>
<template>
  <WorkDialog title="录入合同" wide :busy="busy" @close="close"
    ><div class="studio">
      <header class="toolbar">
        <Button
          variant="outline"
          v-if="items.length"
          class="primary"
          :disabled="!selected.length || busy"
          @click="commit"
          >确认录入（{{ selected.length }}）</Button
        >
      </header>
      <p v-if="error" class="alert error" role="alert">
        {{ error }} <Button variant="outline" v-if="pending" @click="poll()">重试</Button>
      </p>
      <section v-if="!batch" class="stage">
        <Input
          ref="input"
          type="file"
          hidden
          multiple
          accept=".png,.jpg,.jpeg,.webp,.pdf,.docx"
          @change="upload(input?.$el.files)"
        />
        <Button
          variant="outline"
          class="dropzone"
          :disabled="busy"
          @dragover.prevent
          @drop.prevent="upload($event.dataTransfer?.files)"
          @click="input?.$el.click()"
        >
          <UploadFilled /><b>{{ busy ? '正在上传…' : '选择或拖入合同' }}</b>
          <small>PNG / JPEG / WebP / PDF / DOCX · 每张图片独立识别，不拼接</small>
          <small>最多 20 份 · 单份 ≤ 10 MiB · 合计 ≤ 50 MiB</small>
        </Button>
        <section v-if="recent.length" class="recent">
          <h3>未完成批次</h3>
          <Button
            variant="outline"
            v-for="r in recent"
            :key="r.batchId"
            :disabled="busy"
            @click="resume(r.batchId)"
          >
            <span
              >{{ r.firstFilename
              }}<small
                >{{ new Date(r.createdAt).toLocaleString('zh-CN') }} · 共 {{ r.totalFiles }} 份</small
              ></span
            >
            <b>{{
              r.status === 'REVIEW_READY'
                ? `继续审核 · ${r.validCount} 份`
                : `查看进度 · ${r.processedFiles}/${r.totalFiles}`
            }}</b>
          </Button>
        </section>
      </section>
      <section v-else-if="pending" class="stage" aria-live="polite">
        <div class="line">
          <h2>正在解析信息…</h2>
          {{ processed }} / {{ batch.files.length }}
        </div>
        <div class="meter"><i :style="{ width: (processed * 100) / batch.files.length + '%' }" /></div>
        <div v-for="r in batch.files" :key="r.itemId" class="record line">
          {{ r.filename }}<b>{{ labels[r.status] }}</b>
        </div>
      </section>
      <div v-else class="review" :class="{ empty: !items.length }" @input="edited = true">
        <aside>
          <h2 v-if="!items.length">未解析出有效信息</h2>
          <h2 v-else>待审核 · {{ items.length }} 份</h2>
          <div v-for="(r, i) in items" :key="r.itemId" class="queue" :class="{ active: i === current }">
            <Checkbox v-model="r.selected" :disabled="busy" :aria-label="'勾选 ' + r.filename" />
            <Button variant="outline" @click="focus(i)" :disabled="busy"
              >{{ r.seqNo }}. {{ r.filename }}<small>{{ r.fields.name || '姓名待补充' }}</small></Button
            >
          </div>
          <details v-if="rejects.length">
            <summary>已忽略 {{ batch.ignoredCount }} 份 · 失败 {{ batch.failedCount }} 份</summary>
            <p v-for="r in rejects" :key="r.itemId">
              {{ r.filename }}：{{ r.rejectReason
              }}<Button variant="outline" @click="downloadSource(r)">下载原件</Button
              ><Button v-if="r.fields?.signedOn" variant="outline" @click="supplement(r)"
                >人工补录</Button
              >
            </p>
          </details>
          <template v-if="item">
            <h3>原文摘录</h3>
            <p class="excerpt">{{ item.ocrExcerpt }}</p>
            <details>
              <summary>字段依据</summary>
              <p v-for="(quote, k) in item.evidences" :key="k">{{ quote }}</p>
            </details>
          </template>
          <Button
            variant="outline"
            v-else
            @click="
              batch = undefined;
              error = '';
            "
            >重新上传</Button
          >
        </aside>
        <fieldset v-if="item" :key="item.itemId" :disabled="busy">
          <h2>{{ item.filename }}</h2>
          <Button variant="outline" @click="downloadSource(item)">下载原件核对</Button
          ><template v-if="item.manual"
            ><label>人工核对原因（必填）<Textarea v-model.trim="f.manualReason" maxlength="300" /></label
            ><label><Checkbox v-model="f.identityConfirmed" /> 已对照签署件核实身份（必填）</label></template
          >
          <p v-if="item.warnings.length" class="warning">{{ item.warnings.join('；') }}</p>
          <p v-for="(message, k) in item.errors" :key="k" class="field-error">{{ message }}</p>
          <label v-if="item.matchedEmployeeId"
            >员工归属<NativeSelect
              v-model="item.matchAction"
              @change="
                item.errors = {};
                error = '';
              "
              ><option value="ATTACH_EXISTING">
                关联 {{ f.matchedName || '匹配员工' }}{{ f.matchedAccount ? '（' + f.matchedAccount + '）' : '' }}
              </option>
              <option value="CREATE_NEW">新建员工</option></NativeSelect
            ></label
          >
          <label
            v-if="
              item.matchAction === 'CREATE_NEW' &&
              (f.sameNameOnly || item.nameConflict) &&
              f.proofType !== 'FOUNDER_APPOINTMENT'
            "
            ><Checkbox v-model="f.identityConfirmed" />已确认不是匹配到的已有员工（必填）</label
          >
          <div v-if="item.matchAction === 'CREATE_NEW'" class="fields">
            <label
              >姓名（必填）<Input v-model.trim="f.name" :aria-invalid="!!f.name && !!nameError(f.name)"
            /></label>
            <label
              >手机号（必填）<Input
                v-model.trim="f.phone"
                type="tel"
                :aria-invalid="!!item.errors.phone || (!!f.phone && !!phoneError(f.phone))"
            /></label>
            <label
              >身份证号（必填）<Input
                v-model.trim="f.idCardNumber"
                autocomplete="off"
                :aria-invalid="
                  !!item.errors.idCardNumber || (!!f.idCardNumber && ageFromIdCard(f.idCardNumber) == null)
                "
            /></label>
            <label
              >性别 · {{ ageFromIdCard(f.idCardNumber) ?? '待核对' }} 岁<NativeSelect v-model="f.gender"
                ><option disabled value="">请选择</option>
                <option>男</option>
                <option>女</option></NativeSelect
              ></label
            >
            <label
              >部门（必填）<NativeSelect
                v-model="f.departmentId"
                @change="
                  f.teamId = '';
                  f.managerId = '';
                "
                ><option value="">请选择</option>
                <option v-for="d in departments" :key="d.id" :value="d.id">{{ d.name }}</option></NativeSelect
              ></label
            >
            <label
              >所属组（必填）<NativeSelect v-model="f.teamId"
                ><option value="">请选择</option>
                <option v-for="t in teams" :key="t.id" :value="t.id">{{ t.name }}</option></NativeSelect
              ></label
            >
            <label
              >直属上级（必填）<NativeSelect v-model="f.managerId"
                ><option value="">请选择</option>
                <option v-for="m in managers" :key="m.id" :value="m.id">{{ m.name }}</option></NativeSelect
              ></label
            >
            <label
              >登录账号（必填）<Input
                v-model.trim="f.account"
                autocomplete="off"
                :aria-invalid="!!item.errors.account"
            /></label>
            <div>
              <label
                >初始密码（必填）<Input
                  :type="visible ? 'text' : 'password'"
                  v-model="f.password"
                  autocomplete="new-password"
              /></label>
              <Button
                variant="outline"
                aria-label="显示或隐藏密码"
                title="显示或隐藏密码"
                @click="visible = !visible"
                ><Hide v-if="visible" /><View v-else
              /></Button>
              <Button
                variant="outline"
                @click="
                  f.password = password();
                  visible = true;
                  edited = true;
                "
                ><Refresh />重新生成</Button
              >
            </div>
          </div>
          <label
            >签署材料（必填）<NativeSelect v-model="f.proofType"
              ><option value="EMPLOYMENT_CONTRACT">劳动合同</option>
              <option value="FOUNDER_APPOINTMENT">创始人任职证明</option></NativeSelect
            ></label
          ><label v-if="f.proofType === 'FOUNDER_APPOINTMENT'"
            ><Checkbox v-model="f.identityConfirmed" /> 已核实创始人身份（必填）</label
          ><label
            >签署日期（封面识别）<Input
              :model-value="f.signedOn || ''"
              class="readonly-input"
              readonly
              tabindex="-1"
              :aria-invalid="!!item.errors.signedOn || !f.signedOn"
              placeholder="封面未识别"
          /></label>
          <p v-if="!f.signedOn" class="field-error">
            合同封面未识别到签署日期，请核对原件或重新上传清晰的合同封面
          </p>
          <label
            >月薪（元，选填）<Input
              v-model.trim="f.monthlySalary"
              inputmode="decimal"
              maxlength="12"
              :aria-invalid="!!item.errors.monthlySalary"
          /></label>
          <label><Checkbox v-model="f.signedConfirmed" /> 已核对原件与签署信息（必填）</label
          ><label>合同名称（必填）<Input v-model.trim="f.contractTitle" maxlength="200" /></label>
          <div class="fields">
            <label>开始日期（必填）<Input type="date" v-model="f.startsOn" /></label
            ><label>到期日期（必填）<Input type="date" :min="f.startsOn" v-model="f.endsOn" /></label>
          </div>
          <label>工作职责（同步时必填）<Textarea v-model="f.duties" rows="3" maxlength="4000" /></label>
          <label><Checkbox v-model="item.writeDuties" /> 同步更新员工职责</label>
        </fieldset>
      </div>
    </div></WorkDialog
  >
</template>
<style scoped>
.studio {
  width: 100%;
  border-radius: var(--radius-card);
}
.toolbar {
  position: sticky;
  top: 0;
  z-index: 1;
}
.stage,
.empty {
  max-width: 800px;
  margin: auto;
  padding: 56px 22px;
}
.recent {
  margin-top: 24px;
}
.recent button {
  width: 100%;
  height: auto;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  text-align: left;
  border: none;
  border-top: 1px solid var(--border, #ddd);
  border-radius: 0;
  white-space: normal;
}
.recent span {
  overflow-wrap: anywhere;
  min-width: 0;
}
.recent small {
  display: block;
  color: var(--text-secondary);
  margin-top: 4px;
}
.recent b {
  flex: none;
  color: var(--primary);
}
.review:not(.empty) {
  display: grid;
  grid-template-columns: 350px minmax(0, 1fr);
}
.review aside,
fieldset {
  min-width: 0;
  border: none;
  padding: 24px;
  margin: 0;
}
.review aside {
  background: var(--surface-subtle);
}
fieldset {
  background: white;
}
.queue {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  margin: 6px 0;
  border-radius: 8px;
}
.queue.active {
  background: var(--status-success-bg);
}
.queue button {
  background: none;
  border: none;
  text-align: left;
  display: block;
  flex: 1;
  min-width: 0;
}
.fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: 16px;
}
.fields label {
  margin: 8px 0;
  min-width: 0;
}
details {
  margin: 18px 0;
  color: var(--text-secondary);
}
summary {
  cursor: pointer;
  font-weight: 600;
}
.excerpt {
  white-space: pre-wrap;
  max-height: 40vh;
  overflow: auto;
  line-height: 1.9;
}
@media (max-width: 850px) {
  .review:not(.empty) {
    display: block;
  }
  .studio {
    max-height: 100dvh;
  }
  .stage,
  .review aside,
  fieldset {
    padding: 16px;
  }
}
@media (max-width: 560px) {
  .fields {
    display: block;
  }
}
</style>
