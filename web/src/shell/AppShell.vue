<script setup lang="ts">
import LoginPage from './LoginPage.vue';

import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { request, RequestError, type Identity, type Row } from '../shared/api';
import { useOssAsset } from '../shared/ossAssets';
import pandoraLocal from '../assets/pandora.png';
import AccountMenu from './AccountMenu.vue';
import {
  ChartNoAxesCombined,
  Building2,
  UsersRound,
  History,
  RefreshCw,
  PanelLeft,
  CalendarDays,
  Upload,
  Plus,
} from 'lucide-vue-next';
import { Button } from './ui/button';
import { Tabs, TabsList, TabsTrigger } from './ui/tabs';
const CustomerDesk = defineAsyncComponent(() => import('./CustomerDesk.vue'));
const AuditLog = defineAsyncComponent(() => import('./AuditLog.vue'));
import { initializeSession, tokenKey, destination } from '../shared/auth';
const Admin = defineAsyncComponent(() => import('../console/AdminConsole.vue'));
const Hr = defineAsyncComponent(() => import('../hr/Contracts.vue'));
const route = useRoute(),
  router = useRouter(),
  token = ref(initializeSession()),
  user = ref<Identity>(),
  hr = ref<Row>(),
  hrError = ref('');
const account = ref(''),
  password = ref(''),
  replacement = ref(''),
  message = ref(''),
  ready = ref(false),
  busy = ref(false);
const ctrl = new AbortController();
onBeforeUnmount(() => ctrl.abort());
const admin = computed(() => user.value?.role === 'ADMIN'),
  path = computed(() => route.path.replace(/\/$/, '') || '/');
const pandoraSrc = useOssAsset('web/src/assets/pandora.png', pandoraLocal);
const collapsed = ref(innerWidth <= 1100),
  revision = ref(0);
const panel = ref<{ create: () => void; busy: boolean }>();
const links = [
  {
    label: '客户经营',
    icon: ChartNoAxesCombined,
    tabs: [
      ['经营概览', '/customer-operations'],
      ['会员管理', '/customer-operations/members'],
      ['商城导入', '/customer-operations/imports'],
    ],
  },
  {
    label: '公司重要事项',
    icon: Building2,
    tabs: [
      ['当前事项', '/items'],
      ['归档事项', '/items?view=archive'],
    ],
  },
  {
    label: '员工管理',
    icon: UsersRound,
    tabs: [
      ['员工名册', '/employees'],
      ['组织架构', '/employees?view=tree'],
      ['合同管理', '/employees/contracts'],
    ],
  },
  { label: '操作记录', icon: History, tabs: [['操作记录', '/audit']] },
];
const section = computed(() => links.find((l) => l.tabs.some((t) => t[1] === path.value)));
const active = computed(
  () => section.value?.tabs.find((t) => t[1] === path.value + '?view=' + route.query.view)?.[1] ?? path.value,
);
const today = new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai', dateStyle: 'long' });
const authPage = computed(() => ['/login', '/change-password'].includes(path.value));
function clear() {
  token.value = '';
  user.value = undefined;
  hr.value = undefined;
  hrError.value = '';
  sessionStorage.removeItem(tokenKey);
  password.value = '';
  replacement.value = '';
}
async function guard() {
  if (!ready.value) return;
  const dest = destination(authPage.value ? route.query.redirect : route.fullPath);
  if (!user.value) {
    if (path.value !== '/login') await router.replace({ path: '/login', query: { redirect: dest } });
    return;
  }
  if (user.value.must_change_password) {
    if (path.value !== '/change-password')
      await router.replace({ path: '/change-password', query: { redirect: dest } });
    return;
  }
  if (authPage.value || path.value === '/')
    await router.replace(/^\/(?:[?#]|$)/.test(dest) ? '/items' : dest);
}
function denied(reason: string) {
  clear();
  message.value = reason;
  void guard();
}
async function identity() {
  const t = token.value,
    me = await request<Identity>('/auth/me', t, ctrl.signal);
  if (me.status !== 'ACTIVE' || !me.role || typeof me.must_change_password !== 'boolean')
    throw new Error('账号未启用或身份无效');
  if (!me.must_change_password && me.role === 'ADMIN') {
    try {
      hr.value = await request('/hr/me', t, ctrl.signal);
      hrError.value = '';
    } catch (e) {
      if (e instanceof RequestError && [401, 403].includes(e.status)) throw e;
      hr.value = undefined;
      hrError.value = e instanceof Error ? e.message : '无法读取人事权限';
    }
  }
  user.value = me;
}
onMounted(async () => {
  await router.isReady();
  try {
    if (token.value) await identity();
  } catch (e) {
    clear();
    message.value = e instanceof Error ? e.message : '身份校验失败';
  } finally {
    ready.value = true;
    await guard();
  }
});
const scrollHost = ref<HTMLElement>();
watch(
  () => route.fullPath,
  () => {
    scrollHost.value?.scrollTo(0, 0);
    void guard();
  },
);
async function submit() {
  if (busy.value) return;
  busy.value = true;
  message.value = '';
  try {
    if (user.value?.must_change_password) {
      await request('/auth/password', token.value, ctrl.signal, {
        oldPassword: password.value,
        newPassword: replacement.value,
      });
      clear();
      message.value = '密码已更新，请重新登录';
    } else {
      const result = await request('/auth/web-login', null, ctrl.signal, {
        account: account.value.trim(),
        password: password.value,
      });
      token.value = result.token;
      await identity();
      sessionStorage.setItem(tokenKey, token.value);
    }
    await guard();
  } catch (e) {
    if (!user.value || (e instanceof RequestError && e.status === 401 && e.code !== 'INVALID_CREDENTIALS'))
      clear();
    message.value = e instanceof Error ? e.message : '登录失败';
  } finally {
    busy.value = false;
    password.value = '';
    replacement.value = '';
  }
}
async function logout() {
  const t = token.value;
  clear();
  message.value = '';
  await guard();
  void request('/auth/logout', t, ctrl.signal, {}).catch(() => {});
}
</script>
<template>
  <main v-if="!ready" role="status">正在读取身份…</main>
  <LoginPage
    v-else-if="!user || user.must_change_password"
    v-model:account="account"
    v-model:password="password"
    v-model:replacement="replacement"
    :changing="!!user"
    :busy="busy"
    :message="message"
    @submit="submit"
    @logout="logout"
  />
  <main v-else-if="!admin" class="shell-auth">
    <h1>请使用移动端访问</h1>
    <Button variant="outline" @click="logout">退出登录</Button>
  </main>
  <div v-else class="pd" :class="{ compact: collapsed }">
    <aside class="rail">
      <div class="wordmark">
        <img :src="pandoraSrc" width="40" height="40" alt="潘多拉" />
        <span>潘多拉工作台</span>
      </div>
      <nav aria-label="工作台导航">
        <RouterLink
          v-for="l in links"
          :key="l.label"
          :to="l.tabs[0][1]"
          :title="l.label"
          :aria-label="l.label"
          :class="{ chosen: section === l }"
          ><component :is="l.icon" /><span>{{ l.label }}</span></RouterLink
        >
      </nav>
      <AccountMenu :key="token" :user="user" :token="token" @logout="logout" @denied="denied" />
    </aside>
    <div class="workspace-scroll" ref="scrollHost">
      <div class="desk" :key="token">
        <header class="desk-head">
          <Button
            size="icon"
            variant="ghost"
            aria-label="切换侧栏"
            :aria-expanded="!collapsed"
            @click="collapsed = !collapsed"
            ><PanelLeft
          /></Button>
          <h1>{{ section?.label || '页面不可用' }}</h1>
          <span><CalendarDays />{{ today.format(new Date()) }}</span
          ><Button
            variant="outline"
            size="icon"
            aria-label="刷新页面数据"
            :disabled="panel?.busy"
            @click="revision++"
            ><RefreshCw
          /></Button>
          <Button
            v-if="section === links[0] && path !== '/customer-operations/imports'"
            class="accent-btn"
            @click="router.push('/customer-operations/imports')"
            ><Upload />导入表格</Button
          >
          <Button
            v-if="path === '/items' || (path === '/employees' && hr?.admin === true)"
            :disabled="!panel || panel.busy"
            class="accent-btn"
            @click="panel?.create()"
            ><Plus />{{ path === '/items' ? '新增事项' : '员工入职' }}</Button
          >
        </header>
        <Tabs
          v-if="section && section.tabs.length > 1"
          :model-value="active"
          @update:model-value="(v) => router.push(String(v))"
          ><TabsList aria-label="模块导航"
            ><TabsTrigger v-for="[title, url] in section.tabs" :value="url" :key="url">{{
              title
            }}</TabsTrigger></TabsList
          ></Tabs
        >
        <div class="desk-body" :key="active + ':' + revision">
          <Admin
            v-if="path === '/employees' || path === '/items'"
            ref="panel"
            :section="path === '/items' ? 'priorities' : 'employees'"
            :hr-enabled="hr?.admin === true"
            :token="token"
            @denied="denied"
          />
          <CustomerDesk v-else-if="section === links[0]" :path="path" :token="token" @denied="denied" />
          <AuditLog v-else-if="path === '/audit'" :token="token" @denied="denied" />
          <Hr
            v-else-if="path === '/employees/contracts' && hr?.admin === true"
            :token="token"
            @denied="denied"
          />
          <p v-else-if="path === '/employees/contracts'" role="alert">
            {{ hrError || '仅管理账号可以访问员工档案' }}
          </p>
          <p v-else-if="!authPage" role="alert">页面不存在或未授权。</p>
        </div>
      </div>
    </div>
  </div>
</template>
<style scoped>
.shell-auth {
  max-width: 420px;
  margin: 12vh auto;
  padding: 24px;
}
</style>
