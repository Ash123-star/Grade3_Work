<script setup lang="ts">
import { ref } from 'vue';
import { ArrowRight, Eye, EyeOff, LockKeyhole, ShieldCheck, UserRound } from 'lucide-vue-next';
import { useOssAsset } from '../shared/ossAssets';
import pandoraLocal from '../assets/pandora.png';
import collaborationLocal from '../assets/collaboration.webp';

const pandoraSrc = useOssAsset('web/src/assets/pandora.png', pandoraLocal);
const collaborationSrc = useOssAsset('web/src/assets/collaboration.webp', collaborationLocal);

const props = defineProps<{ changing: boolean; busy: boolean; message: string }>();
const emit = defineEmits<{ submit: []; logout: [] }>();
const account = defineModel<string>('account', { required: true });
const password = defineModel<string>('password', { required: true });
const replacement = defineModel<string>('replacement', { required: true });
const visible = ref(false);
const error = ref('');
const username = ref<HTMLInputElement>();
const current = ref<HTMLInputElement>();
const next = ref<HTMLInputElement>();

function submit() {
  if (props.busy) return;
  visible.value = false;
  const issue = !props.changing && !account.value.trim() ? [username, '请输入管理员账号'] as const
    : !password.value ? [current, props.changing ? '请输入原密码' : '请输入密码'] as const
    : props.changing && replacement.value.length < 12 ? [next, '新密码至少需要 12 个字符'] as const
    : props.changing && replacement.value === password.value ? [next, '新密码不能与原密码相同'] as const
    : null;
  error.value = issue?.[1] ?? '';
  if (issue) issue[0].value?.focus();
  else emit('submit');
}
</script>

<template>
  <main>
    <div class="art" aria-hidden="true" :style="{ backgroundImage: `linear-gradient(#ffffff5c, transparent 36%), url('${collaborationSrc}')` }"></div>
    <div class="mark"><img :src="pandoraSrc" alt="" />潘多拉工作台</div>
    <section>
      <form novalidate @submit.prevent="submit" :aria-busy="busy">
        <div class="entry"><ShieldCheck :size="17" />管理员入口</div>
        <h1>{{ changing ? '设置新的登录密码' : '登录潘多拉工作台' }}</h1>
        <p>{{ changing ? '首次登录，请设置新密码后重新登录。' : '请使用已开通的管理员账号登录。' }}</p>
        <div v-if="!changing" class="field">
          <label for="account">账号</label><small>必填</small>
          <div class="control">
            <UserRound />
            <input id="account" ref="username" v-model="account" autocomplete="username" placeholder="请输入管理员账号" required :disabled="busy" />
          </div>
        </div>
        <div class="field">
          <label for="current">{{ changing ? '原密码' : '登录密码' }}</label><small>必填</small>
          <div class="control">
            <LockKeyhole />
            <input id="current" ref="current" v-model="password" autocomplete="current-password" :type="visible ? 'text' : 'password'" placeholder="请输入密码" required :disabled="busy" />
            <button type="button" :aria-label="visible ? '隐藏密码' : '显示密码'" :disabled="busy" @click="visible = !visible">
              <component :is="visible ? EyeOff : Eye" :size="16" />
            </button>
          </div>
        </div>
        <div v-if="changing" class="field">
          <label for="replacement">新密码</label><small>必填</small>
          <div class="control">
            <LockKeyhole />
            <input id="replacement" ref="next" v-model="replacement" autocomplete="new-password" type="password" minlength="12" placeholder="至少 12 个字符" required :disabled="busy" />
          </div>
        </div>
        <div class="feedback"><span v-if="error || message" role="alert">{{ error || message }}</span></div>
        <button type="submit" class="go" :disabled="busy">
          {{ busy ? '请稍候…' : changing ? '修改并重新登录' : '登录' }}<ArrowRight v-if="!busy" :size="16" />
        </button>
        <button v-if="changing" type="button" class="back" :disabled="busy" @click="visible = false; error = ''; emit('logout')">返回登录</button>
      </form>
    </section>
  </main>
</template>

<style scoped>
main {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  min-height: 100dvh;
  padding: 18px;
  background: white;
  color: #24221f;
  font: 15px/1.6 'Microsoft YaHei UI', 'Microsoft YaHei', sans-serif;
}
.art, .mark { grid-area: 1 / 1; }
.art {
  min-height: 560px;
  border-radius: 24px;
  background: #fdf9ed center bottom / contain no-repeat;
}
.mark {
  z-index: 1;
  align-self: start;
  position: relative;
  top: 6%;
  margin-left: 7%;
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: -.5px;
}
.mark img { width: 42px; border-radius: 12px; }
section { display: grid; place-items: center; padding: 84px 34px; }
form { width: min(100%, 380px); min-width: 0; }
.entry { display: flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 600; color: #805800; margin-bottom: 16px; }
h1 { font-size: 32px; line-height: 1.35; letter-spacing: -1.4px; margin: 0; }
p { font-size: 14px; color: #706e69; margin: 10px 0 34px; }
.field + .field { margin-top: 22px; }
label { display: inline; margin: 0; font-size: 14px; font-weight: 600; }
small { display: inline; margin-left: 7px; color: #706e69; font-size: 11px; }
.control { margin-top: 8px; position: relative; color: #77736b; }
.control > svg { position: absolute; top: 13px; left: 15px; width: 18px; pointer-events: none; }
input {
  width: 100%; height: 50px; padding: 0 44px;
  border: 1px solid #e2dfd7; border-radius: 11px;
  background: white; color: #24221f; font-size: 14px;
  box-shadow: 0 2px 3px #2221;
}
input:focus { outline: 3px solid #ffdc4655; border-color: #b6981f; }
button { border: none; color: inherit; background: transparent; padding: 0; display: grid; place-items: center; }
button:focus-visible { outline: 3px solid #a16d00; outline-offset: 2px; }
.control button { position: absolute; top: 3px; right: 3px; width: 44px; }
button:hover { background: #fff6cf; }
.feedback { display: flex; align-items: center; min-height: 42px; color: #b23b29; font-size: 13px; overflow-wrap: anywhere; }
.go { position: relative; width: 100%; height: 50px; color: #231e10; background: #ffda35; border-radius: 11px; font-size: 16px; font-weight: 700; }
.go:hover:not(:disabled) { background: #ffcf16; }
.go:active:not(:disabled) { background: #f7bf00; }
.go svg { position: absolute; right: 20px; }
.back { margin: 12px auto 0; padding: 0 14px; font-size: 14px; }
@media (max-width: 820px) {
  main { display: block; padding: 0; position: relative; }
  .art { display: none; }
  .mark { position: absolute; top: 34px; left: 26px; margin: 0; font-size: 18px; }
  .mark img { width: 32px; }
  section { min-height: 100dvh; padding: 120px 26px 86px; }
  form { width: min(100%, 420px); }
  h1 { font-size: 27px; }
}
</style>
