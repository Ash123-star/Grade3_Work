<script setup lang="ts">
import { Button } from '../shell/ui/button';
import WorkDialog from '../shell/ui/WorkDialog.vue';

import { ref, onMounted, onBeforeUnmount } from 'vue';
import { useRouter } from 'vue-router';
import { User, Clock, LogOut as SwitchButton, ChevronUp as ArrowUp } from 'lucide-vue-next';
import { request, RequestError, type Row } from '../shared/api';

const props = defineProps<{ user: Row; token: string }>(),
  emit = defineEmits<{ logout: []; denied: [string] }>();
const router = useRouter(),
  open = ref(false),
  show = ref(false),
  profile = ref<Row>(),
  error = ref(''),
  busy = ref(false),
  box = ref<HTMLElement>(),
  trigger = ref<InstanceType<typeof Button>>();
const ctrl = new AbortController();
function close() {
  open.value = false;
  trigger.value?.$el.focus();
}
function outside(e: Event) {
  if (!box.value?.contains(e.target as Node)) open.value = false;
}
onMounted(() => document.addEventListener('pointerdown', outside));
onBeforeUnmount(() => {
  ctrl.abort();
  document.removeEventListener('pointerdown', outside);
});
async function personal() {
  close();
  show.value = true;
  busy.value = true;
  error.value = '';
  profile.value = undefined;
  try {
    const result = await request('/profiles/' + encodeURIComponent(props.user.id), props.token, ctrl.signal);
    if (!ctrl.signal.aborted && show.value) profile.value = result;
  } catch (e) {
    if (!ctrl.signal.aborted) {
      error.value = e instanceof Error ? e.message : '个人信息读取失败';
      if (e instanceof RequestError && e.status === 401) emit('denied', error.value);
    }
  } finally {
    busy.value = false;
  }
}
function audit() {
  close();
  void router.push('/audit');
}
</script>
<template>
  <div ref="box" class="account-area" @keydown.esc.stop.prevent="close">
    <div v-if="open" class="account-popover" aria-label="账户操作">
      <p>
        {{ user.name }}<small>{{ user.role === 'ADMIN' ? '系统管理员' : '工作台账号' }}</small>
      </p>
      <Button variant="outline" @click="personal"><User />个人信息</Button
      ><Button variant="outline" v-if="user.role === 'ADMIN'" @click="audit"><Clock />操作记录</Button
      ><Button
        variant="outline"
        @click="
          close();
          emit('logout');
        "
        ><SwitchButton />退出登录</Button
      >
    </div>
    <Button
      variant="outline"
      ref="trigger"
      class="account-trigger"
      :aria-expanded="open"
      aria-label="打开账户菜单"
      @click="open = !open"
      ><span class="account-avatar" aria-hidden="true">{{ Array.from(user.name || '我')[0] }}</span
      ><span class="account-label"
        >{{ user.name }}<small>{{ user.role === 'ADMIN' ? '管理员工作台' : '协作工作台' }}</small></span
      ><ArrowUp :class="{ turned: open }"
    /></Button>
  </div>
  <WorkDialog
    v-if="show"
    title="个人信息"
    @close="
      show = false;
      profile = undefined;
    "
    ><p v-if="busy" role="status">正在读取个人信息…</p>
    <p v-if="error" role="alert">{{ error }} <Button variant="outline" @click="personal">重试</Button></p>
    <dl v-if="profile" class="personal-fields">
      <template
        v-for="(value, label) in {
          姓名: profile.name,
          手机号: profile.phone,
          邮箱: profile.email,
          部门: profile.department?.name,
          团队: profile.team?.name,
          年龄: profile.age == null ? undefined : profile.age + ' 岁',
          入职日期: profile.employmentStartDate,
        }"
        :key="label"
        ><template v-if="value != null && value !== ''"
          ><dt>{{ label }}</dt>
          <dd>{{ value }}</dd></template
        ></template
      >
    </dl></WorkDialog
  >
</template>
<style scoped>
.account-area {
  position: relative;
  width: 100%;
}
.account-trigger {
  display: flex;
  align-items: center;
  gap: 10px;
  border: 0;
  background: transparent;
  width: 100%;
  text-align: left;
  padding: 10px;
  min-height: 60px;
}
.account-avatar {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  flex: none;
  border-radius: 12px;
  background: #e3ece7;
  color: #285c49;
  font-weight: 700;
}
.account-label {
  min-width: 0;
  flex: 1;
  overflow-wrap: anywhere;
  font-size: 13px;
  font-weight: 600;
}
.account-label small {
  font-weight: 400;
  font-size: 11px;
  color: #77857d;
}
svg {
  width: 17px;
  height: 17px;
  flex: none;
}
.turned {
  transform: rotate(180deg);
}
.account-popover {
  position: absolute;
  bottom: calc(100% + 8px);
  left: 0;
  right: 0;
  background: white;
  padding: 8px;
  border: 1px solid #dce3df;
  border-radius: 14px;
  box-shadow: 0 12px 35px #1f362426;
  z-index: 60;
}
.account-popover p {
  padding: 10px;
  margin: 0;
  font-weight: 600;
  font-size: 13px;
}
.account-popover small {
  color: #738278;
  font-weight: 400;
  font-size: 11px;
}
.account-popover button {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  border: 0;
  text-align: left;
  font-size: 13px;
}
.personal-fields {
  display: grid;
  grid-template-columns: 90px 1fr;
  gap: 16px;
}
.personal-fields dd {
  margin: 0;
  overflow-wrap: anywhere;
}
.personal-fields dt {
  color: #77857d;
}
</style>
