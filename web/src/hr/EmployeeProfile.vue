<script setup lang="ts">
import { computed, ref, onMounted, onBeforeUnmount } from 'vue';
import { request, RequestError, type Row } from '../shared/api';
import RecordPane from '../shell/ui/RecordPane.vue';
import { Card } from '../shell/ui/card';
import { Button } from '../shell/ui/button';
import { Badge } from '../shell/ui/badge';
import { Textarea } from '../shell/ui/textarea';
import { Input } from '../shell/ui/input';
import WorkDialog from '../shell/ui/WorkDialog.vue';
import { Tabs, TabsList, TabsTrigger, TabsContent } from '../shell/ui/tabs';
import { FileText, PenLine, ChevronRight, Download, Printer } from 'lucide-vue-next';
import ContractReader from './ContractReader.vue';
import ContractDraftEditor from './ContractDraftEditor.vue';
import {
  profileDocument,
  contractDocument,
  wordBlob,
  downloadBlob,
  printDocument,
} from './employee-documents';
const props = defineProps<{ employeeId: string; token: string; index: number; count: number }>(),
  emit = defineEmits<{ select: [index: number]; close: []; edit: [Row]; denied: [string] }>();
const life = new AbortController(),
  id = encodeURIComponent(props.employeeId),
  draftPath = `/hr/employees/${id}/contract-draft`;
const data = ref<Row>(),
  person = computed(() => data.value?.employee),
  contracts = computed<Row[]>(
    () => data.value?.files?.filter((x: Row) => ['ARCHIVE', 'INTAKE'].includes(x.source)) || [],
  );
const duties = ref(''),
  busy = ref(false),
  error = ref(''),
  reader = ref(''),
  tab = ref('profile'),
  notice = ref('');
const salaryOpen = ref(false),
  salaryInput = ref(''),
  salaryError = ref('');
const salary = computed(() => (data.value?.salary == null ? '' : String(data.value.salary)));
const salaryDisplay = computed(() => {
  if (!salary.value) return '未录入';
  const value = Number(salary.value);
  return Number.isFinite(value)
    ? value.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    : salary.value;
});
type Draft = { employee_id: string; version: number; fields: Record<string, string> };
const draft = ref<Draft | null>(null),
  latest = ref<Draft | null>(null);
const labels: Record<string, string> = {
  ADMIN: '管理员',
  EMPLOYEE: '员工',
  FOUNDER: '创始人',
  DIRECTOR: '部门负责人',
  LEADER: '团队长',
  ACTIVE: '已启用',
  DISABLED: '已停用',
  PENDING: '待确认',
};
let cleanup: (() => void) | undefined;
const call = <T = Row,>(path: string, body?: unknown) =>
  request<T>(path, props.token, life.signal, body, body ? 'PUT' : 'GET');
async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = notice.value = '';
  try {
    await fn();
  } catch (e) {
    if (life.signal.aborted) return;
    if (e instanceof RequestError && [401, 403, 404].includes(e.status)) {
      data.value = undefined;
      draft.value = latest.value = null;
      reader.value = '';
      if (e.status !== 404) emit('denied', '档案访问权限已失效');
    }
    error.value = e instanceof Error ? e.message : '读取失败';
  } finally {
    busy.value = false;
  }
}
async function load() {
  const record = await call(`/admin/console/employees/${id}/archive`);
  if (record.employee?.id !== props.employeeId) throw Error('档案归属不匹配');
  data.value = record;
  duties.value = record.duties;
}
function save() {
  void run(async () => {
    await call(`/hr/employees/${id}/duties`, { duties: duties.value, version: data.value?.dutiesVersion });
    await load();
    notice.value = '工作职责已保存';
  });
}
function openSalary() {
  salaryInput.value = salary.value;
  salaryError.value = '';
  salaryOpen.value = true;
}
function closeSalary() {
  if (!busy.value) salaryOpen.value = false;
}
async function saveSalary() {
  if (busy.value) return;
  const raw = salaryInput.value.trim();
  if (!/^\d{1,9}(\.\d{1,2})?$/.test(raw)) {
    salaryError.value = '请输入 0 至 999999999.99 元，最多保留两位小数';
    return;
  }
  busy.value = true;
  error.value = notice.value = salaryError.value = '';
  try {
    await call(`/hr/employees/${id}/salary`, {
      monthlySalary: raw,
      version: data.value?.salaryVersion ?? 0,
    });
    await load();
    salaryOpen.value = false;
    notice.value = '月薪已更新';
  } catch (e) {
    if (e instanceof RequestError && e.status === 409) {
      salaryError.value = '薪资记录已更新，请核对最新月薪后重试';
      try {
        await load();
      } catch {
        /* 档案刷新失败时保留当前弹窗与错误提示。 */
      }
    } else if (e instanceof RequestError && [401, 403, 404].includes(e.status)) {
      data.value = undefined;
      draft.value = latest.value = null;
      reader.value = '';
      salaryOpen.value = false;
      if (e.status !== 404) emit('denied', '档案访问权限已失效');
      error.value = e.message;
    } else {
      salaryError.value = e instanceof Error ? e.message : '保存失败，请重试';
    }
  } finally {
    busy.value = false;
  }
}
function exportDoc(print: boolean, isDraft = false) {
  void run(async () => {
    const r = await call(`/admin/console/employees/${id}/archive`),
      p = r.employee;
    if (p?.id !== props.employeeId) throw Error('档案归属不匹配');
    const saved = isDraft ? await call(draftPath) : undefined;
    if (saved && saved.employee_id !== p.id) throw Error('草稿归属不匹配');
    const currentFile = (row: Row) =>
      row.status === 'DRAFT'
        ? row.generated_version === row.version
        : row.status === 'PENDING_SIGNATURE' && row.generated_version + 1 === row.version;
    if (saved?.docx_attachment_id && currentFile(saved)) {
      const blob = await request<Blob>(
        `/attachments/${encodeURIComponent(saved.docx_attachment_id)}`,
        props.token,
        life.signal,
        undefined,
        'GET',
        undefined,
        true,
      );
      const latestDraft = await call(draftPath);
      if (
        latestDraft.employee_id !== p.id ||
        latestDraft.version !== saved.version ||
        latestDraft.docx_attachment_id !== saved.docx_attachment_id ||
        !currentFile(latestDraft)
      )
        throw Error('草稿已更新，请重新下载');
      life.signal.throwIfAborted();
      downloadBlob(blob, `${saved.title || p.name + '-未签草稿'}.docx`);
      return;
    }
    const doc = saved
      ? contractDocument(saved)
      : profileDocument(
          { ...p, department: { name: p.department }, team: { name: p.team_name }, salary: r.salary },
          { ...p, duties: r.duties },
        );
    if (print) {
      cleanup?.();
      cleanup = printDocument(doc);
    } else {
      const blob = await wordBlob(doc);
      life.signal.throwIfAborted();
      downloadBlob(blob, `${p.name}-${isDraft ? '未签草稿' : '员工基本信息表'}.docx`);
    }
  });
}
function saveDraft(fields: Record<string, string>, version: number) {
  void run(async () => {
    try {
      draft.value = await call<Draft>(draftPath, { version, fields });
      notice.value = '未签草稿已保存';
    } catch (e) {
      if (e instanceof RequestError && e.status === 409) latest.value = await call<Draft>(draftPath);
      throw e;
    }
  });
}
onMounted(() => run(load));
onBeforeUnmount(() => {
  life.abort();
  cleanup?.();
});
</script>
<template>
  <RecordPane
    title="员工档案"
    close-label="关闭档案"
    :index="index"
    :count="count"
    :busy="busy"
    :nested="!!reader"
    @select="emit('select', $event)"
    @close="emit('close')"
    ><p role="alert" v-if="error">{{ error }}</p>
    <p role="status" v-if="busy || notice">{{ busy ? '正在处理…' : notice }}</p>
    <template v-if="person && data"
      ><div class="identity-bar">
        <i>{{ person.name?.[0] }}</i>
        <div>
          <h2>{{ person.name }}</h2>
          <small
            >{{ person.account }} · {{ person.department || '未分配部门' }} ·
            {{ person.job_title || '未设置职务' }}</small
          >
        </div>
        <Badge variant="secondary">{{ labels[person.status] }}</Badge
        ><Button
          variant="outline"
          :disabled="busy || person.status === 'PENDING'"
          @click="emit('edit', { ...person, has_id_card: person.hasIdCard })"
          ><PenLine />编辑资料</Button
        >
      </div>
      <Tabs v-model="tab"
        ><TabsList
          ><TabsTrigger value="profile">基本资料</TabsTrigger><TabsTrigger value="job">任职与组织</TabsTrigger
          ><TabsTrigger value="contracts"
            >合同与文件 · {{ data.files.filter((x: Row) => x.source !== 'BASIC').length }}</TabsTrigger
          ></TabsList
        >
        <TabsContent value="profile"
          ><Card class="record-card"
            ><h3>个人信息</h3>
            <dl class="fields-grid">
              <div
                v-for="[k, v] in [
                  ['姓名', person.name],
                  ['性别', person.gender],
                  ['年龄', person.age],
                  ['证件号码', person.maskedIdCard],
                  ['手机', person.phone],
                  ['账号', person.account],
                ]"
              >
                <dt>{{ k }}</dt>
                <dd>{{ v ?? '未录入' }}</dd>
              </div>
            </dl>
            <div class="salary-panel">
              <div>
                <span>月薪（元）</span>
                <strong>{{ salaryDisplay }}</strong>
              </div>
              <Button
                variant="outline"
                :disabled="busy || person.status === 'PENDING'"
                @click="openSalary"
                ><PenLine />编辑薪资</Button
              >
            </div>
            <div class="hr-actions">
              <Button variant="outline" @click="exportDoc(false)"><Download />下载基本信息表</Button
              ><Button variant="outline" @click="exportDoc(true)"><Printer />打印</Button>
            </div></Card
          ></TabsContent
        >
        <TabsContent value="job"
          ><Card class="record-card"
            ><dl class="fields-grid">
              <div
                v-for="[k, v] in [
                  ['部门', person.department],
                  ['团队', person.team_name],
                  ['职务', person.job_title],
                  ['直属上级', person.manager_name],
                  ['系统角色', labels[person.role]],
                  ['账号状态', labels[person.status]],
                ]"
              >
                <dt>{{ k }}</dt>
                <dd>{{ v || '未设置' }}</dd>
              </div>
            </dl>
            <label
              >工作职责（选填）<Textarea
                v-model="duties"
                :disabled="person.status === 'PENDING'"
                rows="5"
                maxlength="4000" /></label
            ><Button
              :disabled="busy || person.status === 'PENDING' || !duties.trim() || duties === data.duties"
              @click="save"
              >保存职责</Button
            ></Card
          ></TabsContent
        >
        <TabsContent value="contracts"
          ><Card class="record-card"
            ><h3>归档合同</h3>
            <p v-if="!contracts.length">暂无归档合同</p>
            <div class="contract-line" v-for="f in contracts" :key="f.id">
              <FileText />
              <div>
                <strong>{{ f.title }}</strong
                ><small>{{ f.startsOn || '未记录' }} 至 {{ f.endsOn || '未记录' }} · v{{ f.version }}</small>
              </div>
              <Badge variant="outline" v-if="f.contentType?.startsWith('text/plain')">待补档</Badge
              ><Button variant="outline" @click="reader = f.id">查看合同<ChevronRight /></Button>
            </div>
            <template v-for="f in data.files.filter((x: Row) => x.source === 'DRAFT')" :key="f.id">
              <h3>{{ f.status === 'PENDING_SIGNATURE' ? '待签署' : '未签草稿' }}</h3>
              <div class="contract-line">
                <FileText />
                <div>
                  <strong>{{ f.title }}</strong
                  ><small>v{{ f.version }} · 未归档</small>
                </div>
              </div>
              <div class="hr-actions">
                <Button
                  v-if="f.status === 'DRAFT'"
                  variant="outline"
                  @click="
                    run(async () => {
                      draft = await call<Draft>(draftPath);
                    })
                  "
                  >编辑未签草稿</Button
                ><Button variant="outline" @click="exportDoc(false, true)">下载草稿 Word</Button>
              </div>
            </template>
            <ContractDraftEditor
              v-if="draft"
              :draft="draft"
              :busy="busy"
              :latest="latest"
              @save="saveDraft"
              @compared="latest = null"
              @close="draft = latest = null" /></Card></TabsContent
      ></Tabs>
      <ContractReader
        v-if="reader"
        :contract-id="reader"
        :employee-id="employeeId"
        :token="token"
        @close="reader = ''"
        @denied="emit('denied', $event)" /></template
  ></RecordPane>
  <WorkDialog v-if="salaryOpen" title="编辑月薪" :busy="busy" @close="closeSalary">
    <form class="salary-form" @submit.prevent="saveSalary">
      <label>月薪（元）<Input v-model.trim="salaryInput" inputmode="decimal" maxlength="12" /></label>
      <p v-if="salaryError" role="alert">{{ salaryError }}</p>
      <div class="form-actions">
        <Button type="button" variant="outline" :disabled="busy" @click="closeSalary">取消</Button>
        <Button class="primary" :disabled="busy">保存月薪</Button>
      </div>
    </form>
  </WorkDialog>
</template>
