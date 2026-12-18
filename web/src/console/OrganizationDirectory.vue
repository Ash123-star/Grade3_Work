<script setup lang="ts">
import { Button } from '../shell/ui/button';

import { computed, ref } from 'vue';
import { ChevronRight, UsersRound } from 'lucide-vue-next';
import { Card } from '../shell/ui/card';
type Row = Record<string, any>;
const props = defineProps<{ rows: Row[]; search: string; department: string }>(),
  emit = defineEmits<{ select: [Row] }>();
const expanded = ref<Record<string, boolean>>({}),
  focusId = ref('');
const roles: Record<string, string> = {
  FOUNDER: '创始人',
  DIRECTOR: '部门负责人',
  LEADER: '团队长',
  ADMIN: '管理员',
  EMPLOYEE: '员工',
};
const positions: Record<string, string> = { GENERAL_MANAGER: '总经理', DEPUTY_GENERAL_MANAGER: '分管副总' };
const state: Record<string, string> = { ACTIVE: '已启用', DISABLED: '已停用', PENDING: '待确认' };
const graph = computed(() => {
  const byId = new Map(props.rows.map((r) => [r.id, r])),
    parent = new Map<string, string>(),
    issues = new Map<string, string>();
  for (const r of props.rows) {
    if (r.manager_id && byId.has(r.manager_id)) parent.set(r.id, r.manager_id);
    else if (r.manager_id) issues.set(r.id, '上级不在当前目录');
  }
  for (const r of props.rows) {
    const seen = new Set<string>();
    let id = r.id;
    while (parent.has(id)) {
      if (seen.has(id)) {
        for (const node of seen) issues.set(node, '汇报关系异常');
        parent.delete(id);
        break;
      }
      seen.add(id);
      id = parent.get(id)!;
    }
  }
  const children = new Map<string, Row[]>();
  for (const r of props.rows) {
    const key = parent.get(r.id) || '';
    children.set(key, [...(children.get(key) || []), r]);
  }
  const hits = new Set<string>(),
    wanted = new Set<string>(),
    term = props.search.trim().toLocaleLowerCase();
  for (const r of props.rows)
    if (
      (!props.department || r.department_id === props.department) &&
      (!term ||
        [r.name, r.account, r.phone].some((v) =>
          String(v ?? '')
            .toLocaleLowerCase()
            .includes(term),
        ))
    ) {
      hits.add(r.id);
      let id = r.id;
      while (id && !wanted.has(id)) {
        wanted.add(id);
        id = parent.get(id) || '';
      }
    }
  return { byId, parent, children, issues, hits, wanted, filter: !!(term || props.department) };
});
const visible = computed(() => {
  const g = graph.value,
    result: { row: Row; depth: number; count: number; open: boolean; context: boolean; issue?: string }[] =
      [];
  const stack = (g.children.get('') || [])
    .slice()
    .reverse()
    .map((row) => ({ row, depth: 0 }));
  while (stack.length) {
    const { row, depth } = stack.pop()!;
    if (!g.wanted.has(row.id)) continue;
    const children = (g.children.get(row.id) || []).filter((r) => g.wanted.has(r.id));
    const open = children.length > 0 && (g.filter || (expanded.value[row.id] ?? depth === 0));
    result.push({
      row,
      depth,
      count: (g.children.get(row.id) || []).length,
      open,
      context: !g.hits.has(row.id),
      issue: g.issues.get(row.id),
    });
    if (open) for (const child of children.slice().reverse()) stack.push({ row: child, depth: depth + 1 });
  }
  return result;
});
function toggle(id: string, open: boolean) {
  expanded.value = { ...expanded.value, [id]: !open };
}
function keyboard(event: KeyboardEvent, item: (typeof visible.value)[number]) {
  if (event.target !== event.currentTarget) return;
  const el = event.currentTarget as HTMLElement,
    items = Array.from(el.closest('[role=tree]')!.querySelectorAll<HTMLElement>('[role=treeitem]')),
    index = items.indexOf(el);
  const focus = (n: number) => {
    const next = items[Math.max(0, Math.min(items.length - 1, n))];
    focusId.value = next.dataset.id || '';
    next.focus();
  };
  if (event.key === 'ArrowDown') focus(index + 1);
  else if (event.key === 'ArrowUp') focus(index - 1);
  else if (event.key === 'Home') focus(0);
  else if (event.key === 'End') focus(items.length - 1);
  else if (event.key === 'ArrowRight' && item.count)
    expanded.value = { ...expanded.value, [item.row.id]: true };
  else if (event.key === 'ArrowLeft') {
    if (item.open) expanded.value = { ...expanded.value, [item.row.id]: false };
    else {
      const parent = graph.value.parent.get(item.row.id);
      const n = items.findIndex((e) => e.dataset.id === parent);
      if (n >= 0) focus(n);
    }
  } else if (event.key === 'Enter' || event.key === ' ') focusId.value = item.row.id;
  else return;
  event.preventDefault();
}
const active = computed(
  () => visible.value.find((x) => x.row.id === focusId.value)?.row ?? visible.value[0]?.row,
);
</script>
<template>
  <div class="organization">
    <Card
      ><div class="hr-actions">
        <UsersRound />汇报关系 · {{ graph.hits.size }} 人<Button
          variant="ghost"
          @click="expanded = Object.fromEntries(rows.map((r) => [r.id, true]))"
          >全部展开</Button
        ><Button
          variant="ghost"
          :disabled="graph.filter"
          @click="expanded = Object.fromEntries(rows.map((r) => [r.id, false]))"
          >全部收起</Button
        >
      </div>
      <p v-if="!visible.length">没有符合条件的员工</p>
      <div role="tree" aria-label="员工汇报关系" class="org-list">
        <div
          v-for="item in visible"
          :key="item.row.id"
          role="treeitem"
          :data-id="item.row.id"
          :aria-level="item.depth + 1"
          :aria-expanded="item.count ? item.open : undefined"
          :aria-selected="active === item.row"
          :tabindex="active === item.row ? 0 : -1"
          :style="{ paddingLeft: Math.min(8, item.depth) * 18 + 12 + 'px' }"
          @focus="focusId = item.row.id"
          @keydown="keyboard($event, item)"
          @click="focusId = item.row.id"
        >
          <Button
            v-if="item.count"
            variant="ghost"
            size="icon-sm"
            tabindex="-1"
            :aria-label="(item.open ? '收起' : '展开') + item.row.name + '的下属'"
            @click.stop="toggle(item.row.id, item.open)"
            ><ChevronRight :style="{ transform: item.open ? 'rotate(90deg)' : '' }" /></Button
          ><span v-else style="width: 32px" />{{ item.row.name
          }}<small
            >{{ item.row.department || '未分配' }} · {{ item.row.job_title || roles[item.row.role] }}</small
          ><small v-if="item.issue">{{ item.issue }}</small>
        </div>
      </div></Card
    >
    <Card v-if="active" class="record-card"
      ><h2>员工信息</h2>
      <div class="identity-bar">
        <i>{{ active.name?.[0] }}</i
        ><strong>{{ active.name }}</strong
        ><small>{{ active.department }} · {{ active.job_title || roles[active.role] }}</small>
      </div>
      <dl class="fields-grid">
        <div
          v-for="[k, v] in [
            ['账号', active.account],
            ['所属组', active.team_name],
            ['直属上级', active.manager_name],
            ['账号状态', state[active.status]],
            ['系统角色', roles[active.role]],
            ['业务职位', positions[active.business_position]],
          ]"
        >
          <dt>{{ k }}</dt>
          <dd>{{ v || '未设置' }}</dd>
        </div>
      </dl>
      <Button variant="outline" @click="emit('select', active)">查看员工详情<ChevronRight /></Button
    ></Card>
  </div>
</template>
