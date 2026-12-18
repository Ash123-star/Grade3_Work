<script setup lang="ts">
import { Input } from '../shell/ui/input';
import { Checkbox } from '../shell/ui/checkbox';
import { Textarea } from '../shell/ui/textarea';
import { NativeSelect } from '../shell/ui/native-select';
import { Table, TableHeader, TableRow, TableHead, TableCell, TableBody } from '../shell/ui/table';
import { Badge } from '../shell/ui/badge';
import WorkDialog from '../shell/ui/WorkDialog.vue';

import { computed, defineAsyncComponent, nextTick, onMounted, onBeforeUnmount, ref } from 'vue';
import { Button } from '../shell/ui/button';
import { Card } from '../shell/ui/card';
import { Pin } from 'lucide-vue-next';
import { useRouter } from 'vue-router';
import { ageFromIdCard, nameError } from './employee-input';
import OrganizationDirectory from './OrganizationDirectory.vue';
type Row = Record<string, any>;
const props = defineProps<{
    user: Row;
    token: string;
    section: 'priorities' | 'employees';
    hrEnabled?: boolean;
  }>(),
  emit = defineEmits<{ denied: [message: string] }>(),
  router = useRouter();
const tab = ref(props.section);
const employeeView = router.currentRoute.value.query.view === 'tree' ? 'tree' : 'list';
const rows = ref<Row[]>([]),
  departments = ref<Row[]>([]),
  teams = ref<Row[]>([]),
  managers = ref<Row[]>([]),
  departmentFilter = ref(new URLSearchParams(location.search).get('department') || '');
const busy = ref(false),
  loading = ref(false),
  error = ref(''),
  notice = ref('');
const search = ref(''),
  cursor = ref(0),
  nextCursor = ref(0),
  total = ref(0);
const editor = ref(''),
  form = ref<Row>({});
const Studio = defineAsyncComponent(() => import('../hr/ContractIntakeStudio.vue'));
const Archive = defineAsyncComponent(() => import('../hr/EmployeeProfile.vue'));
const intake = ref(false),
  archiveId = ref('');
const fieldErrors = ref<Record<string, string>>({});
const positionName: Record<string, string> = {
  NONE: '普通岗位',
  GENERAL_MANAGER: '总经理',
  DEPUTY_GENERAL_MANAGER: '分管副总',
};
function managerLabel(row: Row): string {
  return row.manager_name
    ? `${row.manager_name}（${positionName[row.manager_business_position] && row.manager_business_position !== 'NONE' ? positionName[row.manager_business_position] : stateName[row.manager_role] || '管理人员'}）`
    : '未指定';
}
const companyLevel = computed(
  () =>
    form.value.role === 'DIRECTOR' || (form.value.businessPosition && form.value.businessPosition !== 'NONE'),
);
let generation = 0,
  pageGeneration = 0;
const stateName: Record<string, string> = {
  ACTIVE: '已启用',
  DISABLED: '已停用',
  PENDING: '待确认',
  APPROVED: '已通过',
  REJECTED: '已驳回',
  SUPERSEDED: '已由管理员处理',
  EMPLOYEE: '员工',
  ADMIN: '管理员',
  FOUNDER: '创始人',
  DIRECTOR: '部门负责人',
  LEADER: '团队长',
};
const availableTeams = computed(() => teams.value.filter((t) => t.department_id === form.value.departmentId));
const availableManagers = computed(() =>
  managers.value.filter(
    (m) =>
      m.id !== form.value.id &&
      (companyLevel.value
        ? m.role === 'FOUNDER' || ['GENERAL_MANAGER', 'DEPUTY_GENERAL_MANAGER'].includes(m.business_position)
        : m.department_id === form.value.departmentId &&
          (['LEADER', 'DIRECTOR', 'FOUNDER'].includes(m.role) ||
            ['GENERAL_MANAGER', 'DEPUTY_GENERAL_MANAGER'].includes(m.business_position))),
  ),
);
function changeDepartment() {
  form.value.teamId = '';
  form.value.managerId = '';
}
const lifetime = new AbortController();
onBeforeUnmount(() => {
  generation++;
  pageGeneration++;
  lifetime.abort();
});
async function api(path: string, method = 'GET', body?: Row): Promise<any> {
  const ticket = generation;
  const response = await fetch(path, {
    method,
    signal: lifetime.signal,
    headers: {
      Authorization: `Bearer ${props.token}`,
      ...(body ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const data = await response.json().catch(() => null);
  if (ticket !== generation) throw new Error('会话已切换，请重新操作');
  if (!response.ok) {
    if ([401, 403].includes(response.status)) emit('denied', '登录已失效，请重新登录');
    if (path.startsWith('/api/admin/console/employees') && method === 'POST') {
      fieldErrors.value = data?.fieldErrors || {};
      const key: Record<string, string> = {
        INVALID_NAME: 'name',
        INVALID_ACCOUNT: 'account',
        INVALID_PHONE: 'phone',
        INVALID_PHONE_PREFIX: 'phone',
        INVALID_ID_CARD: 'idCardNumber',
        INVALID_ID_ADDRESS: 'idCardNumber',
        IDENTITY_GENDER_MISMATCH: 'gender',
        ACCOUNT_EXISTS: 'account',
        PHONE_EXISTS: 'phone',
        ID_CARD_EXISTS: 'idCardNumber',
        INVALID_MANAGER: 'managerId',
      };
      if (key[data?.code]) fieldErrors.value[key[data.code]] = data.message;
    }
    throw new Error(data?.message || `请求未完成（${response.status}），请稍后重试`);
  }
  if (!data || typeof data !== 'object') throw new Error('服务响应异常，请刷新重试');
  return data;
}
async function run(action: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  notice.value = '';
  try {
    await action();
  } catch (e) {
    error.value = e instanceof Error ? e.message : '操作未完成，请重试';
  } finally {
    busy.value = false;
    await nextTick();
    document.querySelector<HTMLElement>('.editor-fields [aria-invalid="true"]')?.focus();
  }
}
async function load(offset = 0) {
  if (rows.value.length && archiveId.value) closeArchive();
  const ticket = ++pageGeneration,
    selectedTab = tab.value;
  loading.value = true;
  error.value = '';
  try {
    if (selectedTab === 'priorities' || employeeView === 'tree') {
      const all: Row[] = [];
      let position = 0;
      for (;;) {
        const result = await api('/api/admin/console/' + selectedTab + '?cursor=' + position + '&limit=100');
        if (ticket !== pageGeneration) return;
        if (!Array.isArray(result.items) || !Number.isFinite(Number(result.total)))
          throw new Error('列表响应异常');
        all.push(...result.items);
        if (all.length >= Number(result.total)) break;
        const next = Number(result.nextCursor);
        if (!result.items.length || !Number.isFinite(next) || next <= position)
          throw new Error('列表尚未完整读取，请重试');
        position = next;
      }
      rows.value = all;
      total.value = all.length;
      cursor.value = 0;
      nextCursor.value = all.length;
      return;
    }
    const query = new URLSearchParams({
      cursor: String(offset),
      limit: '20',
      ...(selectedTab === 'employees'
        ? { search: search.value.trim(), departmentId: departmentFilter.value }
        : {}),
    });
    const data = await api(`/api/admin/console/${selectedTab}?${query}`);
    if (ticket !== pageGeneration) return;
    if (
      !Array.isArray(data.items) ||
      !Number.isFinite(Number(data.total)) ||
      !Number.isFinite(Number(data.nextCursor))
    )
      throw new Error('列表响应异常，请重试');
    rows.value = data.items;
    total.value = Number(data.total);
    cursor.value = offset;
    nextCursor.value = Number(data.nextCursor);
  } catch (e) {
    if (ticket === pageGeneration) {
      rows.value = [];
      error.value = e instanceof Error ? e.message : '加载失败';
    }
  } finally {
    if (ticket === pageGeneration) loading.value = false;
  }
}
async function enter() {
  if (tab.value === 'priorities') return load();
  [departments.value, teams.value, managers.value] = await Promise.all(
    ['/api/admin/console/departments', '/api/admin/console/teams', '/api/admin/console/managers'].map(
      (path) => api(path),
    ),
  );
  await load();
}
async function openEditor(type: string, row?: Row) {
  editor.value = type;
  fieldErrors.value = {};
  error.value = '';

  if (type === 'employee' && row)
    form.value = {
      id: row.id,
      name: row.name,
      role: row.role,
      jobTitle: row.job_title ?? row.jobTitle ?? '',
      businessPosition: row.business_position || 'NONE',
      gender: row.gender || '',
      idCardNumber: '',
      hasIdCard: row.has_id_card,
      age: row.age,
      departmentId: row.department_id || '',
      teamId: row.team_id || '',
      managerId: row.manager_id || '',
      status: row.status,
      version: row.version,
      reason: '',
    };
  if (type === 'priority')
    form.value = {
      id: row?.id || '',
      title: row?.title || '',
      text: row?.body?.text || '',
      pinned: row?.pinned ?? false,
      archived: row?.archived ?? false,
      position: row?.position ?? 0,
      version: row?.version ?? 0,
      reason: '',
    };
  await nextTick();
  document.querySelector<HTMLInputElement>('.editor-fields input')?.focus();
}
function closeEditor() {
  if (busy.value) return;
  editor.value = '';
  form.value = {};
  fieldErrors.value = {};
  error.value = '';
}
function viewEmployee(row: Row) {
  if (!props.hrEnabled && row.status === 'PENDING') {
    error.value = '历史待确认账号不可直接启用，请核实签署材料。';
    return;
  }
  if (props.hrEnabled) archiveId.value = row.id;
  else void openEditor('employee', row);
}
function closeArchive() {
  archiveId.value = '';
  const route = router.currentRoute.value;
  if (route.query.archive)
    void router.replace({ query: { ...route.query, archive: undefined, tab: undefined } });
}
function committed(count: number) {
  intake.value = false;
  notice.value = `已录入 ${count} 份合同`;
  void load(cursor.value);
}
function changePosition() {
  form.value.managerId = '';
}
function save() {
  void run(async () => {
    if (!form.value.reason?.trim()) throw new Error('请填写修改原因');
    if (editor.value === 'priority' && (!form.value.title?.trim() || !form.value.text?.trim()))
      throw new Error('请填写事项名称和说明');
    fieldErrors.value = {};
    if (editor.value === 'employee') {
      form.value.idCardNumber = String(form.value.idCardNumber ?? '')
        .trim()
        .toUpperCase();
      if (form.value.idCardNumber && !/^[0-9]{17}[0-9X]$/.test(form.value.idCardNumber))
        fieldErrors.value.idCardNumber = '须为18位，末位可为X';
      const invalidName = nameError(form.value.name);
      if (!invalidName) form.value.name = form.value.name.normalize('NFC').trim();
      if (invalidName) fieldErrors.value.name = invalidName;
      if (Object.keys(fieldErrors.value).length) throw new Error('请检查标出的资料后重新提交');
    }
    if (editor.value === 'employee') {
      const { id, hasIdCard, age, role, ...body } = form.value;
      if (body.status === 'PENDING') delete body.status;
      if (!body.gender) delete body.gender;
      if (!body.idCardNumber) delete body.idCardNumber;
      await api(`/api/admin/console/employees/${encodeURIComponent(id)}/revisions`, 'POST', body);
    } else await api('/api/admin/console/priorities/revisions', 'POST', form.value);
    editor.value = '';
    form.value = {};
    notice.value = '修改已保存并立即生效，操作记录已保留。';
    await load(cursor.value);
  });
}
const archived = router.currentRoute.value.query.view === 'archive';
const selectedId = ref('');
const priorities = computed(() =>
  rows.value.filter(
    (r) => !!r.archived === archived && [r.title, r.body?.text].some((t) => t?.includes(search.value.trim())),
  ),
);
const current = computed(
  () => priorities.value.find((r) => r.id === selectedId.value) ?? priorities.value[0],
);
function create() {
  if (tab.value === 'priorities') void openEditor('priority');
  else if (props.hrEnabled) intake.value = true;
}
defineExpose({
  create,
  busy: computed(() => busy.value || loading.value || !!editor.value || intake.value || !!archiveId.value),
});
onMounted(() => {
  const query = router.currentRoute.value.query;
  search.value = String(query.search || '');
  if (props.section === 'employees' && props.hrEnabled && typeof query.archive === 'string')
    archiveId.value = query.archive;
  void run(enter);
});
</script>
<template>
  <div class="admin-app">
    <main :aria-busy="loading">
      <section class="page-content">
        <p v-if="error" role="alert" class="alert error">{{ error }}</p>
        <p v-if="notice" role="status" class="alert success">{{ notice }}</p>
        <div v-if="tab === 'priorities'" class="notice-grid">
          <Card>
            <div class="tools">
              <h2>
                事项列表 <small>{{ priorities.length }} 条</small>
              </h2>
              <Input
                v-model="search"
                type="search"
                aria-label="搜索事项（选填）"
                placeholder="搜索标题或正文"
              />
            </div>
            <p v-if="loading" role="status">正在加载…</p>
            <p v-else-if="!priorities.length">暂无匹配的事项</p>
            <Button
              variant="outline"
              v-for="n in priorities"
              :key="n.id"
              class="notice-option"
              :aria-pressed="n.id === current?.id"
              @click="selectedId = n.id"
            >
              <strong><Pin v-if="n.pinned" aria-label="置顶" />{{ n.title }}</strong
              ><small>排序 {{ n.position }}　·　版本 {{ n.version }}</small>
            </Button></Card
          >
          <Card v-if="current" class="reading"
            ><small
              >{{ archived ? '已归档' : current.pinned ? '已置顶' : '已发布' }}　·　版本
              {{ current.version }}</small
            >
            <h2>{{ current.title }}</h2>
            <p>{{ current.body?.text }}</p>
            <Button v-if="!archived" variant="outline" @click="openEditor('priority', current)"
              >编辑事项</Button
            ></Card
          >
        </div>
        <section v-else class="data-panel">
          <div class="panel-toolbar">
            <h2>
              {{ employeeView === 'tree' ? '组织架构' : '员工名册' }} <span class="count">{{ total }}</span>
            </h2>
            <form v-if="tab === 'employees'" class="search-form" @submit.prevent="load()">
              <NativeSelect v-model="departmentFilter" aria-label="按部门筛选" @change="load()">
                <option value="">全部部门</option>
                <option v-for="d in departments" :key="d.id" :value="d.id">{{ d.name }}</option></NativeSelect
              ><Input
                v-model="search"
                aria-label="搜索员工"
                placeholder="搜索姓名、账号或手机号"
                maxlength="100"
              /><Button variant="outline" :disabled="busy || loading">搜索</Button>
            </form>
          </div>
          <div v-if="loading" role="status" class="empty-state">正在加载…</div>
          <div v-else-if="!rows.length" class="empty-state">
            <span aria-hidden="true">{{ error ? '!' : '◇' }}</span>
            <h3>{{ error ? '暂时无法加载' : '暂无记录' }}</h3>
            <p>{{ error ? '请检查服务连接后重试。' : '请检查搜索条件或通过已签合同入职。' }}</p>
            <Button variant="outline" v-if="error" @click="load(cursor)">重试加载</Button>
          </div>
          <OrganizationDirectory
            v-else-if="tab === 'employees' && employeeView === 'tree'"
            :rows="rows"
            :search="search"
            :department="departmentFilter"
            @select="viewEmployee"
          />
          <div v-else class="table-scroll" :class="{ 'employee-directory': tab === 'employees' }">
            <Table role="table">
              <TableHeader>
                <TableRow v-if="tab === 'employees'">
                  <TableHead>员工 / 账号</TableHead>
                  <TableHead>组织归属</TableHead>
                  <TableHead>角色 / 职位</TableHead>
                  <TableHead>直属上级</TableHead>
                  <TableHead>账号状态</TableHead>
                  <TableHead>操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                <TableRow v-for="row in rows" :key="row.id" :aria-selected="archiveId === row.id" @click="tab === 'employees' && hrEnabled && !busy && viewEmployee(row)">
                  <template v-if="tab === 'employees'">
                    <TableCell data-label="员工 / 账号">
                      <Button
                        variant="outline"
                        class="text-button person-name"
                        :disabled="busy"
                        @click.stop="viewEmployee(row)"
                      >
                        {{ row.name }}</Button
                      ><small class="cell-note">{{ row.account }}</small>
                    </TableCell>
                    <TableCell data-label="组织归属">
                      {{ row.department || '未分配'
                      }}<small class="cell-note">{{ row.team_name || '未分配组' }}</small>
                    </TableCell>
                    <TableCell data-label="角色 / 职位">
                      {{ stateName[row.role] || row.role
                      }}<small
                        v-if="row.business_position && row.business_position !== 'NONE'"
                        class="cell-note"
                        >{{ positionName[row.business_position] }}</small
                      >
                    </TableCell>
                    <TableCell data-label="直属上级">{{ managerLabel(row) }}</TableCell>
                    <TableCell data-label="账号状态">
                      <Badge
                        variant="outline"
                        class="status-badge"
                        :class="{ inactive: row.status !== 'ACTIVE' }"
                        >{{ stateName[row.status] || row.status }}</Badge
                      ><small v-if="row.must_change_password" class="cell-note">首次登录待改密</small
                      ><small v-if="row.status === 'PENDING'" class="cell-note">待核实入职资料</small>
                    </TableCell>
                    <TableCell data-label="操作" class="employee-actions">
                      <Button
                        variant="outline"
                        class="text-button"
                        :disabled="busy"
                        @click.stop="viewEmployee(row)"
                      >
                        {{ hrEnabled ? '查看档案' : '编辑资料' }}</Button
                      ><span v-if="nameError(row.name)" class="field-error">姓名待核实，请编辑更正</span>
                    </TableCell>
                  </template>
                </TableRow>
              </TableBody>
            </Table>
          </div>
          <footer v-if="employeeView === 'list'" class="pagination">
            <span
              >共 {{ total }} 条<span v-if="rows.length">
                · 当前 {{ cursor + 1 }}–{{ cursor + rows.length }}</span
              ></span
            >
            <div>
              <Button
                variant="outline"
                :disabled="loading || busy || cursor === 0"
                @click="load(Math.max(0, cursor - 20))"
              >
                上一页</Button
              ><Button
                variant="outline"
                :disabled="loading || busy || nextCursor >= total || nextCursor <= cursor"
                @click="load(nextCursor)"
              >
                下一页
              </Button>
            </div>
          </footer>
        </section>
      </section>
    </main>
    <Studio
      v-if="intake"
      :token="token"
      :departments="departments"
      :teams="teams"
      :managers="managers"
      @denied="emit('denied', $event)"
      @close="intake = false"
      @committed="committed"
    />
    <Archive
      v-if="archiveId"
      :key="archiveId"
      :index="rows.findIndex(r => r.id === archiveId)"
      :count="rows.length"
      @select="viewEmployee(rows[$event])"
      :employee-id="archiveId"
      :token="token"
      @denied="emit('denied', $event)"
      @close="closeArchive"
      @edit="
        (row) => {
          closeArchive();
          openEditor('employee', row);
        }
      "
    />
    <WorkDialog
      v-if="editor"
      :title="editor === 'employee' ? '编辑员工资料' : '维护公司重要事项'"
      :busy="busy"
      @close="closeEditor"
      ><div class="editor-fields">
        <p v-if="error" role="alert" class="alert error">{{ error }}</p>
        <form @submit.prevent="save">
          <p v-if="fieldErrors.name" id="name-error" class="field-error">{{ fieldErrors.name }}</p>
          <p v-if="editor === 'employee'" class="muted">
            姓名2–50个字符，支持汉字、字母和姓名内部的 ·、空格、连字符或撇号。
          </p>
          <label v-if="editor === 'employee'"
            >员工姓名（必填）<Input
              v-model="form.name"
              aria-label="员工姓名"
              required
              :aria-invalid="!!fieldErrors.name"
              aria-describedby="name-error"
              @input="delete fieldErrors.name"
          /></label>
          <label v-if="editor === 'employee'"
            >性别（选填）<NativeSelect v-model="form.gender">
              <option value="" disabled>请选择性别</option>
              <option value="男">男</option>
              <option value="女">女</option>
            </NativeSelect></label
          >
          <label v-if="editor === 'employee'"
            >身份证号（选填）<Input
              v-model.trim="form.idCardNumber"
              :aria-invalid="!!fieldErrors.idCardNumber"
              aria-describedby="id-error"
              @input="delete fieldErrors.idCardNumber"
              autocomplete="off"
              :placeholder="
                editor === 'employee' && form.hasIdCard ? '已录入，留空保持原号码' : '18位身份证号'
              "
            /><small v-if="editor === 'employee'" class="muted">{{
              form.hasIdCard ? '已录入，留空不修改' : '尚未录入'
            }}</small></label
          >
          <p v-if="fieldErrors.idCardNumber" id="id-error" class="field-error">
            {{ fieldErrors.idCardNumber }}
          </p>
          <p v-if="fieldErrors.gender" class="field-error">{{ fieldErrors.gender }}</p>
          <label v-if="editor === 'employee'"
            >年龄<Input
              aria-label="年龄"
              :value="form.idCardNumber ? (ageFromIdCard(form.idCardNumber) ?? '') : (form.age ?? '')"
              readonly
              placeholder="从身份证号自动计算"
          /></label>
          <label v-if="editor === 'employee'"
            >所属部门（必填）<NativeSelect v-model="form.departmentId" required @change="changeDepartment">
              <option value="" disabled>请选择部门</option>
              <option v-for="d in departments" :key="d.id" :value="d.id">{{ d.name }}</option>
            </NativeSelect></label
          >
          <label v-if="editor === 'employee'"
            >所属组（选填）<NativeSelect v-model="form.teamId">
              <option value="" disabled>请选择组</option>
              <option v-for="t in availableTeams" :key="t.id" :value="t.id">{{ t.name }}</option>
            </NativeSelect></label
          >
          <label v-if="editor === 'employee'"
            >职务（选填）<Input v-model.trim="form.jobTitle" maxlength="64" placeholder="如：资深顾问"
          /></label>
          <label v-if="editor === 'employee'"
            >业务职位（选填）<NativeSelect v-model="form.businessPosition" @change="changePosition">
              <option v-for="(label, key) in positionName" :key="key" :value="key">
                {{ label }}
              </option></NativeSelect
            ><small class="muted">按实际任职设置。此项不改变账号的系统权限。</small></label
          >
          <label v-if="editor === 'employee'"
            >直接上级（选填）<NativeSelect
              v-model="form.managerId"
              :aria-invalid="!!fieldErrors.managerId"
              aria-describedby="manager-error"
              @change="delete fieldErrors.managerId"
            >
              <option value="">
                {{ companyLevel ? '请选择本公司创始人、总经理或分管副总' : '请选择同部门业务管理人员' }}
              </option>
              <option v-for="m in availableManagers" :key="m.id" :value="m.id">
                {{ m.name }}（{{
                  m.business_position && m.business_position !== 'NONE'
                    ? positionName[m.business_position]
                    : stateName[m.role] || m.role
                }}）
              </option>
            </NativeSelect></label
          >
          <p v-if="fieldErrors.managerId" id="manager-error" class="field-error">
            {{ fieldErrors.managerId }}
          </p>
          <label v-if="editor === 'employee'"
            >账号状态（必填）<NativeSelect v-model="form.status">
              <option v-if="form.status === 'PENDING'" value="PENDING" disabled>待确认</option>
              <option value="ACTIVE">启用</option>
              <option value="DISABLED">停用</option>
            </NativeSelect></label
          >
          <template v-if="editor === 'priority'"
            ><label>事项名称（必填）<Input v-model.trim="form.title" required maxlength="200" /></label
            ><label
              >事项说明（必填）<Textarea
                v-model.trim="form.text"
                required
                rows="6"
                maxlength="20000"
              ></Textarea></label
            ><label
              >排序（必填，数字越小越靠前）<Input
                type="number"
                required
                min="0"
                max="10000"
                v-model.number="form.position" /></label
            ><label
              ><Checkbox v-model="form.pinned" :disabled="form.archived" />置顶（选填，最多 10 条）</label
            ><label v-if="form.id"
              ><Checkbox
                v-model="form.archived"
                @update:model-value="
                  (v) => {
                    if (v) form.pinned = false;
                  }
                "
              />归档（选填，归档后员工不可见）</label
            ></template
          >
          <label
            >修改原因（必填）<Textarea
              v-model.trim="form.reason"
              required
              rows="3"
              maxlength="2000"
              placeholder="请说明此次修改的原因"
            ></Textarea>
          </label>
          <div class="form-actions">
            <Button variant="outline" type="button" :disabled="busy" @click="closeEditor">取消</Button
            ><Button class="primary" :disabled="busy">{{ busy ? '正在提交…' : '保存并立即生效' }}</Button>
          </div>
        </form>
      </div></WorkDialog
    >
  </div>
</template>
