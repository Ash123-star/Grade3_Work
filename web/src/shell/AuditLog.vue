<script setup lang="ts">
import { computed, ref } from 'vue';
import { Search, ChevronRight, ShieldCheck } from 'lucide-vue-next';
import { Card } from './ui/card';
import { Button } from './ui/button';
import { Input } from './ui/input';
import { NativeSelect } from './ui/native-select';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from './ui/dialog';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from './ui/table';
import { useDeskRead } from './useDeskRead';
const props = defineProps<{ token: string }>(),
  emit = defineEmits<{ denied: [string] }>();
type Log = {
  id: string;
  type: string;
  created_at: string;
  actor_name: string;
  target_name: string;
  reason: string;
  before_value: Record<string, unknown> | null;
  after_value: Record<string, unknown> | null;
};
const types: Record<string, string> = {
  EMPLOYEE_PROVISIONED: '开通员工账号',
  ADMIN_EMPLOYEE_UPDATED: '修改员工资料',
  ADMIN_COMPANY_ITEM_UPDATED: '维护公司事项',
};
const fields: Record<string, string> = {
  name: '姓名',
  title: '事项名称',
  position: '排序',
  pinned: '置顶',
  archived: '归档',
  status: '账号状态',
  role: '角色',
  jobTitle: '职务',
  businessPosition: '业务职位',
  gender: '性别',
  idCardUpdated: '证件已更新',
  departmentId: '部门',
  teamId: '团队',
  managerId: '直属上级',
};
function value(v: unknown) {
  return typeof v === 'boolean'
    ? v
      ? '是'
      : '否'
    : typeof v === 'string' || typeof v === 'number'
      ? String(v)
      : '—';
}
const time = (x: Log) =>
  new Date(x.created_at).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false });
const { data, error, loading, load } = useDeskRead<{ items: Log[]; total: number; nextCursor: string }>(
  props.token,
  (m) => emit('denied', m),
);
const offset = ref(0),
  detail = ref<Log>(),
  query = ref(''),
  type = ref('');
function read(n: number) {
  offset.value = n;
  detail.value = undefined;
  query.value = '';
  type.value = '';
  void load(
    `/admin/console/history?cursor=${n}&limit=10`,
    (v) => Array.isArray(v.items) && Number.isFinite(v.total) && Number.isFinite(Number(v.nextCursor)),
  );
}
const rows = computed(
  () =>
    data.value?.items.filter(
      (x) =>
        (!type.value || x.type === type.value) &&
        [x.target_name, x.actor_name, types[x.type], time(x)].some((s) => s?.includes(query.value.trim())),
    ) ?? [],
);
const keys = computed(() =>
  Object.keys(fields).filter(
    (k) => detail.value?.before_value?.[k] !== undefined || detail.value?.after_value?.[k] !== undefined,
  ),
);
read(0);
</script>
<template>
  <div class="desk-list audit">
    <p><ShieldCheck />仅显示系统已记录的员工开通、员工资料和公司事项变更。时间为北京时间。</p>
    <Card
      ><div class="tools">
        <h2>
          历史操作 <small v-if="data">共 {{ data.total }} 条</small>
        </h2>
        <div class="search">
          <Search /><Input
            type="search"
            aria-label="本页搜索（选填）"
            v-model="query"
            placeholder="在本页搜索对象、管理员或日期"
          />
        </div>
        <NativeSelect aria-label="本页操作类型（选填）" v-model="type"
          ><option value="">全部操作</option>
          <option v-for="(label, k) in types" :value="k">{{ label }}</option></NativeSelect
        ><Button
          variant="ghost"
          @click="
            query = '';
            type = '';
          "
          >重置</Button
        >
      </div>
      <p v-if="error" role="alert">
        {{ error }} <Button variant="outline" @click="read(offset)">重试</Button>
      </p>
      <p v-else-if="loading" role="status">正在加载…</p>
      <template v-else-if="data"
        ><Table
          ><TableHeader
            ><TableRow
              ><TableHead v-for="h in ['操作时间', '管理员', '所属模块', '操作类型', '操作对象', '详情']">{{
                h
              }}</TableHead></TableRow
            ></TableHeader
          ><TableBody
            ><TableRow v-for="x in rows" :key="x.id"
              ><TableCell>{{ time(x) }}</TableCell
              ><TableCell>{{ x.actor_name || '—' }}</TableCell
              ><TableCell>{{
                x.type === 'ADMIN_COMPANY_ITEM_UPDATED' ? '公司重要事项' : types[x.type] ? '员工管理' : '—'
              }}</TableCell
              ><TableCell>{{ types[x.type] || '其他操作' }}</TableCell
              ><TableCell>{{ x.target_name || '—' }}</TableCell
              ><TableCell
                ><Button variant="ghost" @click="detail = x"
                  >查看详情<ChevronRight /></Button></TableCell></TableRow></TableBody
        ></Table>
        <p v-if="!rows.length">{{ data.total ? '本页没有符合条件的记录' : '暂无操作记录' }}</p>
        <footer>
          第 {{ offset / 10 + 1 }} 页 · 筛选仅限当前页
          <div>
            <Button variant="outline" :disabled="!offset" @click="read(Math.max(0, offset - 10))"
              >上一页</Button
            >
            <Button
              variant="outline"
              :disabled="Number(data.nextCursor) >= data.total || Number(data.nextCursor) <= offset"
              @click="read(Number(data.nextCursor))"
              >下一页</Button
            >
          </div>
        </footer></template
      ></Card
    >
    <Dialog
      :open="!!detail"
      @update:open="
        (v) => {
          if (!v) detail = undefined;
        }
      "
      ><DialogContent v-if="detail"
        ><DialogTitle>操作详情</DialogTitle
        ><DialogDescription
          >{{ time(detail) }} · {{ detail.actor_name }} · {{ types[detail.type] }}</DialogDescription
        >
        <p>对象：{{ detail.target_name }}</p>
        <p>原因：{{ detail.reason || '未填写' }}</p>
        <Table v-if="keys.length"
          ><TableHeader
            ><TableRow
              ><TableHead>字段</TableHead><TableHead>修改前</TableHead><TableHead>修改后</TableHead></TableRow
            ></TableHeader
          ><TableBody
            ><TableRow v-for="k in keys"
              ><TableCell>{{ fields[k] }}</TableCell
              ><TableCell>{{ value(detail.before_value?.[k]) }}</TableCell
              ><TableCell>{{ value(detail.after_value?.[k]) }}</TableCell></TableRow
            ></TableBody
          ></Table
        ></DialogContent
      ></Dialog
    >
  </div>
</template>
