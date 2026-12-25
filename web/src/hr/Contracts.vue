<script setup lang="ts">
import { computed, ref, onBeforeUnmount, onMounted } from 'vue';
import { request, RequestError, type Row } from '../shared/api';
import WorkDialog from '../shell/ui/WorkDialog.vue';
import { Input } from '../shell/ui/input';
import { Button } from '../shell/ui/button';
import { NativeSelect } from '../shell/ui/native-select';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '../shell/ui/table';
import { Badge } from '../shell/ui/badge';
import { Card } from '../shell/ui/card';
import { Plus, Search, FileText, CalendarClock } from 'lucide-vue-next';
import PrepareContract from './PrepareContract.vue';
import PdfPages from './PdfPages.vue';
import { downloadBlob } from './employee-documents';
import ContractReader from './ContractReader.vue';
import ContractSigningFields from './ContractSigningFields.vue';
const props = defineProps<{ token: string }>(),
  emit = defineEmits<{ denied: [string] }>();
type EditorMode = 'archive' | 'revise' | 'renew' | 'terminate';
const editorLabels = {
  archive: { title: '归档合同', confirm: '确认归档' },
  revise: { title: '修订合同', confirm: '确认修订' },
  renew: { title: '续签合同', confirm: '确认续签' },
  terminate: { title: '终止合同', confirm: '确认终止' },
} satisfies Record<EditorMode, { title: string; confirm: string }>;
const prepare = ref(false);
const life = new AbortController(),
  rows = ref<Row[]>([]),
  staff = ref<Row[]>([]),
  reminders = ref<Row[]>([]),
  busy = ref(false),
  error = ref(''),
  message = ref(''),
  reader = ref(''),
  filter = ref(''),
  query = ref(''),
  cursor = ref(0),
  total = ref(0),
  form = ref<Row>(),
  mode = ref<EditorMode>('archive'),
  file = ref<File>();
const stage = ref<'DRAFT' | 'PENDING_SIGNATURE' | 'SIGNED'>('SIGNED');
const preparing = ref<Row>();
const stageSearch = ref('');
const draftPreview = ref('');
function clearPreview() {
  if (draftPreview.value) URL.revokeObjectURL(draftPreview.value);
  draftPreview.value = '';
}
function downloadDraft() {
  void act(async () => {
    const f = form.value;
    if (!f?.wordId) return;
    const blob = await request<Blob>(
      `/attachments/${encodeURIComponent(f.wordId)}`,
      props.token,
      life.signal,
      undefined,
      'GET',
      undefined,
      true,
    );
    life.signal.throwIfAborted();
    downloadBlob(blob, `${f.title}-待签.docx`);
  });
}
const draftRows = computed(() =>
  staff.value.filter(
    (p) =>
      p.contract_draft_status === stage.value &&
      [p.name, p.contract_draft_title, p.department_name]
        .join(' ')
        .toLowerCase()
        .includes(stageSearch.value.trim().toLowerCase()),
  ),
);
async function showStage(next: typeof stage.value) {
  if (busy.value) return;
  stage.value = next;
  stageSearch.value = '';
  staff.value = [];
  await act(async () => {
    if (next === 'SIGNED') {
      await load();
      return;
    }
    const all: Row[] = [];
    for (let n = 0; ; n += 100) {
      const people = await api<Row[]>('/hr/employees?limit=100&cursor=' + n);
      if (!Array.isArray(people)) throw Error('员工合同列表格式异常');
      all.push(...people);
      if (people.length < 100) break;
    }
    staff.value = all;
  });
}
function openDraft(p: Row, archive: boolean) {
  return act(async () => {
    const draft = await api(`/hr/employees/${encodeURIComponent(p.id)}/contract-draft`);
    if (
      draft.employee_id !== p.id ||
      draft.version !== p.contract_draft_version ||
      draft.status !== stage.value
    )
      throw Error('合同已变更，请刷新列表后重新选择');
    if (!archive) {
      preparing.value = draft;
      prepare.value = true;
      return;
    }
    if (draft.status !== 'PENDING_SIGNATURE' || !draft.title || !draft.starts_on || !draft.ends_on)
      throw Error('请先补齐合同信息并生成待签稿');
    clearPreview();
    if (draft.pdf_attachment_id) {
      const pdf = await request<Blob>(
        `/attachments/${encodeURIComponent(draft.pdf_attachment_id)}`,
        props.token,
        life.signal,
        undefined,
        'GET',
        undefined,
        true,
      );
      if ((await pdf.slice(0, 5).text()) !== '%PDF-') throw Error('待签稿预览无效，请核对原文件');
      life.signal.throwIfAborted();
      draftPreview.value = URL.createObjectURL(pdf);
    }
    mode.value = 'archive';
    file.value = undefined;
    form.value = {
      employeeId: p.id,
      wordId: draft.docx_attachment_id,
      name: p.name,
      title: draft.title,
      startsOn: draft.starts_on,
      endsOn: draft.ends_on,
      version: draft.version,
      signedOn: '',
      monthlySalary: '',
      signedConfirmed: false,
      attachmentId: '',
    };
  });
}
const filters: Record<string, string> = {
  ACTIVE: '生效中',
  EXPIRING: '即将到期',
  EXPIRED: '已到期',
  TERMINATED: '已终止',
  HISTORY: '含历史版本',
};
const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(new Date());
function contractStatus(c: Row) {
  const level = c.expiryLevel as string | undefined;
  if (level) {
    if (level === 'TERMINATED') return { label: '已终止', tone: 'muted' };
    if (level === 'PENDING') return { label: '待核实', tone: 'pending' };
    if (level === 'NOT_STARTED') return { label: '未生效', tone: 'muted' };
    if (level === 'EXPIRED') return { label: '已到期', tone: 'expired' };
    if (level === 'URGENT' || level === 'SOON') {
      const days = Math.max(0, Number(c.remainingDays) || 0);
      return { label: `即将到期 · ${days} 天`, tone: level === 'URGENT' ? 'urgent' : 'soon' };
    }
    return { label: '生效中', tone: 'active' };
  }
  if (c.status === 'TERMINATED') return { label: '已终止', tone: 'muted' };
  if (c.status !== 'SIGNED') return { label: '待核实', tone: 'pending' };
  if (c.starts_on > today) return { label: '未生效', tone: 'muted' };
  const days = Math.round((Date.parse(c.ends_on) - Date.parse(today)) / 86400000);
  if (days < 0) return { label: '已到期', tone: 'expired' };
  if (days <= 30) return { label: `即将到期 · ${days} 天`, tone: 'urgent' };
  if (days <= 60) return { label: `即将到期 · ${days} 天`, tone: 'soon' };
  return { label: '生效中', tone: 'active' };
}
function reminderTone(r: Row) {
  if (r.level === 'EXPIRED') return 'expired';
  return r.level === 'URGENT' || Number(r.days) <= 30 ? 'urgent' : 'soon';
}
function reminderDays(r: Row) {
  const value = Number(r.remainingDays);
  return Number.isFinite(value) ? Math.max(0, value) : null;
}
const api = <T = Row,>(path: string, body?: unknown, method?: string) =>
  request<T>(path, props.token, life.signal, body, method);
async function act(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = message.value = '';
  try {
    await fn();
  } catch (e) {
    if (life.signal.aborted) return;
    if (e instanceof RequestError && [401, 403].includes(e.status)) {
      clearPreview();
      rows.value = [];
      staff.value = [];
      form.value = undefined;
      reader.value = '';
      emit('denied', '合同访问权限已失效');
    }
    error.value = e instanceof Error ? e.message : '操作失败，请重试';
  } finally {
    busy.value = false;
  }
}
const counts = ref<Record<string, number>>({});
async function summary() {
  const entries = await Promise.all(
    ['ACTIVE', 'EXPIRING', 'EXPIRED', 'TERMINATED'].map(
      async (k) => [k, (await api('/hr/contracts?limit=1&cursor=0&filter=' + k)).total] as const,
    ),
  );
  counts.value = Object.fromEntries(entries);
}
async function load(n = 0) {
  rows.value = [];
  total.value = 0;
  cursor.value = n;
  const p = new URLSearchParams({
    cursor: String(n),
    limit: '10',
    search: query.value.trim(),
    filter: filter.value,
  });
  const result = await api('/hr/contracts?' + p);
  rows.value = result.items;
  total.value = Number(result.total);
}
function nextDay(isoDate: string) {
  const date = new Date(isoDate + 'T00:00:00Z');
  date.setUTCDate(date.getUTCDate() + 1);
  return date.toISOString().slice(0, 10);
}
function openEditor(c: Row, action: Exclude<EditorMode, 'archive'>) {
  file.value = undefined;
  mode.value = action;
  form.value = {
    id: c.id,
    employeeId: c.employee_id,
    name: c.employee_name,
    title: c.title,
    startsOn: action === 'renew' ? nextDay(c.ends_on) : c.starts_on,
    endsOn: action === 'renew' ? '' : c.ends_on,
    previousEnd: c.ends_on,
    signedOn: '',
    monthlySalary: '',
    signedConfirmed: false,
    version: c.version,
    effectiveOn: c.ends_on < today ? c.ends_on : today,
    reason: '',
    attachmentId: '',
  };
}
function edit(c: Row, action: 'revise' | 'terminate' = 'revise') {
  void act(async () => openEditor(c, action));
}
function renew(reminder: Row) {
  void act(async () => {
    const current = await api('/hr/contracts/' + encodeURIComponent(reminder.object_id));
    if (current.status !== 'SIGNED' || Number(current.version) !== Number(reminder.version)) {
      reminders.value = await api<Row[]>('/hr/reminders');
      throw Error('合同已更新，请从最新提醒打开续签。');
    }
    openEditor({ ...current, employee_name: reminder.employee_name }, 'renew');
  });
}
function pick(e: Event) {
  const selected = (e.target as HTMLInputElement).files?.[0];
  const current = form.value;
  if (!current) return;
  file.value = selected;
  current.attachmentId = current.signedOn = current.monthlySalary = '';
  current.signedConfirmed = false;
  current.recognitionMessage = '';
  if (!selected) return;
  void act(async () => {
    if (selected.size > 10485760) throw Error('签署件不能超过 10 MiB');
    current.recognitionMessage = '正在识别签署日期和月薪…';
    try {
      const body = new FormData();
      body.append('file', selected);
      const uploaded = await api(
        '/admin/console/employees/' + encodeURIComponent(current.employeeId) + '/signed-originals?prefill=true',
        body,
      );
      current.attachmentId = uploaded.id;
      const fields = uploaded.suggestedFields || {};
      current.signedOn = fields.signedOn || '';
      current.monthlySalary = fields.monthlySalary || '';
      current.recognitionMessage =
        uploaded.recognitionMessage ||
        (current.signedOn && current.monthlySalary
          ? '已从原件填入签署日期和月薪，请核对。'
          : '请对照原件核对已填内容，并补充未识别的字段。');
    } catch (error) {
      current.recognitionMessage = '';
      throw error;
    }
  });
}
function save() {
  void act(async () => {
    const f = form.value!;
    const path = '/hr/contracts' + (f.id ? '/' + encodeURIComponent(f.id) : '');
    if (mode.value === 'terminate') {
      await api(path + '/terminate', {
        version: f.version,
        effectiveOn: f.effectiveOn,
        reason: f.reason.trim(),
      });
    } else {
      const salary = String(f.monthlySalary ?? '').trim();
      if (
        !file.value ||
        !f.signedConfirmed ||
        !f.employeeId ||
        !f.signedOn ||
        !f.startsOn ||
        !f.endsOn ||
        f.signedOn > today ||
        f.endsOn < f.startsOn ||
        f.signedOn > f.endsOn
      )
        throw Error('请核对签署件、签署日期与合同期限');
      if (mode.value === 'renew' && f.endsOn <= f.previousEnd)
        throw Error('续签截止日须晚于原合同截止日');
      if (salary && !/^\d{1,9}(\.\d{1,2})?$/.test(salary))
        throw Error('请输入 0 至 999999999.99 元，最多保留两位小数');
      if (file.value.size > 10485760) throw Error('签署件不能超过 10 MiB');
      if (!f.attachmentId) {
        const body = new FormData();
        body.append('file', file.value);
        const uploaded = await api(
          `/admin/console/employees/${encodeURIComponent(f.employeeId)}/signed-originals`,
          body,
        );
        f.attachmentId = uploaded.id;
      }
      const { employeeId, title, startsOn, endsOn, signedOn, signedConfirmed, attachmentId, version } = f;
      if (f.id) {
        await api(
          mode.value === 'renew' ? path + '/renew' : path,
          {
            employeeId,
            title,
            startsOn,
            endsOn,
            signedOn,
            signedConfirmed,
            attachmentId,
            version,
            ...(salary ? { monthlySalary: salary } : {}),
          },
          mode.value === 'renew' ? 'POST' : 'PUT',
        );
      } else {
        await api(
          `/hr/employees/${encodeURIComponent(employeeId)}/contract-draft/sign`,
          { version, signedOn, signedConfirmed, attachmentId, ...(salary ? { monthlySalary: salary } : {}) },
          'POST',
        );
        stage.value = 'SIGNED';
        filter.value = query.value = '';
      }
    }
    clearPreview();
    form.value = undefined;
    file.value = undefined;
    message.value = {
      terminate: '合同已终止，员工账号已停用。',
      revise: '合同已修订，提醒按更新后的截止日计算。',
      renew: '合同已续签，提醒按新合同截止日计算。',
      archive: '签署件已归档',
    }[mode.value];
    await load();
    await summary();
    reminders.value = await api<Row[]>('/hr/reminders');
  });
}
function close() {
  clearPreview();
  form.value = undefined;
  file.value = undefined;
  error.value = '';
}
onMounted(() =>
  act(async () => {
    await load();
    await summary();
    reminders.value = await api<Row[]>('/hr/reminders');
  }),
);
onBeforeUnmount(() => {
  life.abort();
  clearPreview();
});
</script>
<template>
  <div class="desk-list contract-desk">
    <nav class="contract-tabs" aria-label="合同阶段">
      <button
        v-for="k in ['DRAFT', 'PENDING_SIGNATURE', 'SIGNED'] as const"
        :key="k"
        :disabled="busy"
        :aria-pressed="stage === k"
        @click="showStage(k)"
      >
        {{ { DRAFT: '待签署', PENDING_SIGNATURE: '待归档', SIGNED: '已归档' }[k] }}
      </button>
      <Button
        variant="outline"
        :disabled="busy"
        @click="
          preparing = undefined;
          prepare = true;
        "
        >准备待签合同</Button
      >
      <Button class="accent-btn" :disabled="busy" @click="showStage('PENDING_SIGNATURE')"
        ><Plus />归档合同</Button
      >
    </nav>
    <p role="alert" v-if="error && !form">{{ error }}</p>
    <p role="status" v-if="message">{{ message }}</p>
    <Card v-if="stage !== 'SIGNED'" class="draft-picker">
      <div class="tools">
        <h2>
          {{ stage === 'DRAFT' ? '未签草稿' : '选择待归档合同' }} <small>共 {{ draftRows.length }} 份</small>
        </h2>
        <Input v-model="stageSearch" aria-label="搜索合同（选填）" placeholder="搜索员工、部门或合同名称" />
      </div>
      <p v-if="busy" role="status">正在读取合同…</p>
      <div v-else-if="!draftRows.length && !error" class="draft-empty">
        <FileText />
        <h3>{{ stageSearch ? '没有匹配的合同' : stage === 'DRAFT' ? '暂无未签草稿' : '暂无待归档合同' }}</h3>
        <p v-if="stage === 'PENDING_SIGNATURE' && !stageSearch">
          请先在待签署列表中生成待签稿。归档时需要上传双方签署的文件。
        </p>
        <Button v-if="stage === 'PENDING_SIGNATURE'" variant="outline" @click="showStage('DRAFT')"
          >查看待签署合同</Button
        >
      </div>
      <div class="draft-item" v-for="p in draftRows" :key="p.id">
        <FileText />
        <div>
          <strong>{{ p.contract_draft_title || p.name + ' · 劳动合同' }}</strong>
          <small
            >{{ p.name }} · {{ p.department_name || '未分配部门' }} ·
            {{ p.contract_draft_starts_on || '日期待补' }} 至
            {{ p.contract_draft_ends_on || '日期待补' }}</small
          >
        </div>
        <Button variant="outline" :disabled="busy" @click="openDraft(p, stage === 'PENDING_SIGNATURE')">{{
          stage === 'DRAFT' ? '核对草稿' : '选择并归档'
        }}</Button>
      </div>
    </Card>
    <template v-else>
      <div class="contract-totals">
        <Button
          v-for="k in ['ACTIVE', 'EXPIRING', 'EXPIRED', 'TERMINATED']"
          :key="k"
          variant="outline"
          :disabled="busy"
          :aria-pressed="filter === k"
          @click="
            filter = filter === k ? '' : k;
            query = '';
            act(() => load());
          "
          ><CalendarClock />{{ filters[k] }}<strong>{{ counts[k] ?? '—' }}</strong></Button
        >
      </div>
      <Card
        ><form class="tools" @submit.prevent="act(() => load())">
          <h2>
            合同管理 <small>共 {{ total }} 条</small>
          </h2>
          <div class="search">
            <Search /><Input
              v-model="query"
              type="search"
              aria-label="筛选已归档合同（选填）"
              placeholder="搜索合同名称或员工"
              maxlength="100"
            />
          </div>
          <NativeSelect
            :model-value="filter"
            :disabled="busy"
            aria-label="合同状态（选填）"
            @update:model-value="
              (v) => {
                filter = String(v);
                act(() => load());
              }
            "
            ><option value="">全部合同</option>
            <option v-for="(label, k) in filters" :value="k">{{ label }}</option></NativeSelect
          ><Button variant="outline" :disabled="busy">查询</Button>
        </form>
        <Table
          ><TableHeader
            ><TableRow
              ><TableHead v-for="h in ['合同名称', '员工', '生效日期', '截止日期', '版本', '状态', '操作']">{{
                h
              }}</TableHead></TableRow
            ></TableHeader
          ><TableBody
            ><TableRow v-for="c in rows" :key="c.id"
              ><TableCell>{{ c.title }}</TableCell
              ><TableCell>{{ c.employee_name }}</TableCell
              ><TableCell>{{ c.starts_on }}</TableCell
              ><TableCell>{{ c.ends_on }}</TableCell
              ><TableCell>v{{ c.version }}</TableCell
              ><TableCell
                ><Badge
                  variant="outline"
                  class="status-badge"
                  :class="'is-' + contractStatus(c).tone"
                  >{{ contractStatus(c).label }}</Badge
                ></TableCell
              ><TableCell
                ><Button variant="ghost" @click="reader = c.id">查看详情</Button
                ><template v-if="c.status !== 'TERMINATED'"
                  ><Button variant="ghost" :disabled="busy" @click="edit(c)">修订</Button
                  ><Button variant="ghost" :disabled="busy" @click="edit(c, 'terminate')">终止</Button></template
                ></TableCell
              ></TableRow
            ></TableBody
          ></Table
        >
        <p v-if="!rows.length">{{ busy ? '正在加载…' : '暂无匹配的合同' }}</p>
        <footer>
          第 {{ cursor / 10 + 1 }} 页
          <div>
            <Button variant="outline" :disabled="busy || !cursor" @click="act(() => load(cursor - 10))"
              >上一页</Button
            >
            <Button
              variant="outline"
              :disabled="busy || cursor + 10 >= total"
              @click="act(() => load(cursor + 10))"
              >下一页</Button
            >
          </div>
        </footer></Card
      >
      <Card
        ><div class="tools">
          <h2>
            <CalendarClock />合同到期提醒 <small>{{ reminders.length }} 条</small>
          </h2>
          <Button
            variant="outline"
            :disabled="busy"
            @click="
              act(async () => {
                await api('/hr/reminders/run', {});
                reminders = await api<Row[]>('/hr/reminders');
              })
            "
            >检查到期提醒</Button
          >
        </div>
        <div v-if="reminders.length" class="reminder-list">
          <div v-for="r in reminders" :key="r.id || r.object_id" class="reminder-item">
            <Badge variant="outline" class="status-badge" :class="'is-' + reminderTone(r)">
              {{ r.days }} 天提醒
            </Badge>
            <Button variant="ghost" class="reminder-copy" @click="reader = r.object_id">
              <strong>{{ [r.employee_name, r.title].filter(Boolean).join(' · ') }}</strong>
              <small>合同截止 {{ r.ends_on }}</small>
            </Button>
            <span class="reminder-left" :class="'is-' + reminderTone(r)">
              {{ r.level === 'EXPIRED' ? '已到期' : '剩余 ' + (reminderDays(r) ?? '—') + ' 天' }}
            </span>
            <Button :disabled="busy" @click="renew(r)">续签</Button>
          </div>
        </div>
        <p v-else class="reminder-empty">暂无到期提醒</p></Card
      >
    </template>
    <PrepareContract
      :draft="preparing"
      @submitted="showStage('PENDING_SIGNATURE')"
      v-if="prepare"
      :token="token"
      @close="
        prepare = false;
        preparing = undefined;
      "
      @denied="emit('denied', $event)"
    /><ContractReader
      v-if="reader"
      :key="reader"
      :records="rows"
      @switch="reader = $event"
      :contract-id="reader"
      :token="token"
      @close="reader = ''"
      @denied="emit('denied', $event)"
    />
    <WorkDialog
      v-if="form"
      :wide="!!draftPreview"
      :title="editorLabels[mode].title"
      :busy="busy"
      @close="close"
      ><div :class="{ 'archive-layout': draftPreview }">
        <div v-if="draftPreview" class="archive-preview"><PdfPages :url="draftPreview" /></div>
        <form class="contract-form" @submit.prevent="save">
          <fieldset :disabled="busy" style="border: 0; padding: 0; margin: 0; min-width: 0">
            <p v-if="error" role="alert">{{ error }}</p>
            <template v-if="mode === 'terminate'"
              ><strong>{{ form.name }} · {{ form.title }} · v{{ form.version }}</strong
              ><p class="contract-action-note is-warning">
                确认后将停用该员工账号并撤销现有会话。员工档案和合同原件仍可查看。
              </p>
              <label>终止生效日（必填）<Input type="date" v-model="form.effectiveOn"
                :min="form.startsOn" :max="form.endsOn < today ? form.endsOn : today" required /></label
              ><label
                >终止原因（必填）<Input v-model="form.reason" maxlength="500" required /></label></template
            ><template v-else
              ><div v-if="!form.id" class="archive-check">
                <strong>{{ form.title }}</strong>
                <p v-if="draftPreview">预览为未签稿，请对照双方签署的文件核实。</p>
                <Button v-if="form.wordId" type="button" variant="outline" @click="downloadDraft"
                  >下载待签 Word</Button
                >
                <p>员工：{{ form.name }}</p>
                <p>合同期限：{{ form.startsOn }} 至 {{ form.endsOn }}</p>
              </div>
              <template v-else>
                <p><strong>{{ form.name }}</strong> · 当前合同 v{{ form.version }} · 截止 {{ form.previousEnd }}</p>
                <p class="contract-action-note" v-if="mode === 'renew'">
                  上传新签署件。续签成功后按新合同截止日提醒，原合同和原件仍可在历史版本中查看。
                </p>
                <p class="contract-action-note" v-else>
                  上传新签署件。保存后按修订后的截止日提醒，填写的新月薪同步到员工档案。
                </p>
                <label>合同名称（必填）<Input required v-model="form.title" maxlength="200" /></label>
                <div class="contract-date-fields">
                  <label>生效日期（必填）<Input type="date" v-model="form.startsOn" required /></label>
                  <label>截止日期（必填）<Input type="date" v-model="form.endsOn" :min="form.startsOn" required /></label>
                </div>
              </template>
              <label
                >已签原件（必填）<Input
                  type="file"
                  accept=".pdf,.docx,.png,.jpeg,.jpg,.webp"
                  required
                  @change="pick" /></label
              ><p v-if="form.recognitionMessage" class="contract-action-note" role="status">
                {{ form.recognitionMessage }}
              </p>
              <ContractSigningFields
                v-model:signed-on="form.signedOn"
                v-model:monthly-salary="form.monthlySalary"
                v-model:confirmed="form.signedConfirmed"
                :today="today"
                :ends-on="form.endsOn"
              /></template
            >
          </fieldset>
          <div class="contract-form-actions">
            <Button type="button" variant="outline" :disabled="busy" @click="close">取消</Button>
            <Button
              type="submit"
              :class="{ 'contract-terminate-button': mode === 'terminate' }"
              :disabled="busy || (mode === 'terminate' ? !form.reason.trim() : !file || !form.signedConfirmed)"
            >{{ editorLabels[mode].confirm }}</Button>
          </div>
        </form>
      </div></WorkDialog
    >
  </div>
</template>
