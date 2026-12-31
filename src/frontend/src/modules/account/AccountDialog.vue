<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { request } from '../../api/request'
import { useSession } from '../../stores/session'

type Policy = { publicationRules: string; reportingInstructions: string; profileUseNotice: string }
type Mode = 'login' | 'open' | 'saved' | 'policy' | 'profile'
const props = defineProps<{ initial: Mode }>()
const emit = defineEmits<{ close: [] }>()
const session = useSession()
const mode = ref<Mode>(props.initial)
const title = computed(() => ({ login: '登录校园社区', open: '开通社区账号', saved: '账号已开通',
  policy: '社区规则与隐私说明', profile: '个人资料' })[mode.value])
const email = ref('')
const password = ref('')
const code = ref('')
const confirmed = ref(false)
const policy = ref<Policy>()
const busy = ref(false)
const error = ref('')
const notice = ref('')
const seconds = ref(0)
let timer: number | undefined
onUnmounted(() => window.clearInterval(timer))

async function run(task: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  error.value = notice.value = ''
  try { await task() }
  catch (e) { error.value = e instanceof TypeError ? '网络异常，请检查连接后重试' : (e as Error).message }
  finally { busy.value = false }
}
function switchTo(next: Mode) {
  mode.value = next
  password.value = code.value = error.value = notice.value = ''
  confirmed.value = false
  if ((next === 'open' || next === 'policy') && !policy.value)
    void run(async () => { policy.value = await request<Policy>('/community-policy') })
}
onMounted(() => switchTo(props.initial))
function sendCode() {
  void run(async () => {
    await request('/account-verification-codes', { method: 'POST', body: JSON.stringify({ email: email.value }) })
    notice.value = '验证码已发送，请使用最新邮件中的六位数字。'
    seconds.value = 60
    timer = window.setInterval(() => { if (--seconds.value <= 0) window.clearInterval(timer) }, 1000)
  })
}
function submit() {
  void run(async () => {
    if (mode.value === 'login') {
      await session.login(email.value, password.value)
      emit('close')
    } else if (mode.value === 'open' && policy.value && confirmed.value) {
      const result = await request<{ initialPassword: string }>('/accounts', { method: 'POST',
        body: JSON.stringify({ email: email.value, verificationCode: code.value, rulesConfirmed: confirmed.value }) })
      password.value = result.initialPassword
      mode.value = 'saved'
    }
  })
}
</script>

<template>
  <a-modal visible :title="title" :footer="false" width="min(440px, 94vw)" :mask-closable="false"
    :closable="!busy && mode !== 'saved'" :esc-to-close="!busy && mode !== 'saved'" @cancel="emit('close')">
    <div class="account-panel">
      <a-alert v-if="error" type="error" role="alert">{{ error }}</a-alert>
      <a-alert v-if="notice" type="success">{{ notice }}</a-alert>
      <template v-if="mode === 'saved'">
        <p>请保存 {{ email }} 的初始密码。离开此页后将无法再次查看。</p>
        <code>{{ password }}</code>
        <a-button long type="primary" @click="switchTo('login')">已保存，去登录</a-button>
      </template>
      <template v-else-if="mode === 'profile' && session.user">
        <h2>{{ session.user.nickname }}</h2>
        <p>社区 ID　{{ session.user.userId }}</p>
        <p>{{ session.user.bio || '暂未填写个人简介' }}</p>
      </template>
      <template v-else>
        <template v-if="mode !== 'login'">
          <section v-if="policy">
            <strong>发布规范</strong><p>{{ policy.publicationRules }}</p>
            <strong>举报方式</strong><p>{{ policy.reportingInstructions }}</p>
            <strong>资料使用</strong><p>{{ policy.profileUseNotice }}</p>
          </section>
          <a-button v-else :loading="busy" @click="switchTo(mode)">重新获取社区规则</a-button>
        </template>
        <form v-if="mode === 'login' || mode === 'open'" @submit.prevent="submit">
          <label>QQ 邮箱
            <input v-model.trim="email" type="email" autocomplete="username" placeholder="你的邮箱@qq.com"
              required maxlength="254" :disabled="busy" />
          </label>
          <label v-if="mode === 'login'">密码
            <input v-model="password" type="password" required maxlength="256" autocomplete="current-password" placeholder="请输入开通时获得的密码" />
          </label>
          <template v-else>
            <div class="verify">
              <input v-model="code" aria-label="验证码" autocomplete="one-time-code" inputmode="numeric"
                required maxlength="6" pattern="[0-9]{6}" placeholder="六位验证码" />
              <a-button :disabled="busy || seconds > 0 || !email" @click="sendCode">{{ seconds ? seconds + ' 秒后重发' : '发送验证码' }}</a-button>
            </div>
            <a-checkbox v-model="confirmed" :disabled="!policy">我已阅读并同意社区规则与隐私说明</a-checkbox>
          </template>
          <a-button long type="primary" html-type="submit" :loading="busy" :disabled="mode === 'open' && (!confirmed || !policy)">
            {{ mode === 'login' ? '登录' : '开通账号' }}
          </a-button>
          <a-button long type="text" :disabled="busy" @click="switchTo(mode === 'login' ? 'open' : 'login')">
            {{ mode === 'login' ? '没有账号？开通社区账号' : '已有账号？返回登录' }}
          </a-button>
        </form>
      </template>
    </div>
  </a-modal>
</template>

<style scoped>
.account-panel, form, label { display: grid; gap: 14px; }
label { gap: 7px; }
input { box-sizing: border-box; width: 100%; min-width: 0; padding: 10px 12px; font: inherit;
  background: var(--color-fill-2); border: 1px solid transparent; border-radius: 5px; }
input:focus { outline: 2px solid rgb(var(--primary-6)); }
.verify { display: flex; align-items: center; gap: 10px; }
section { padding: 14px; background: var(--color-fill-1); border-radius: 8px; font-size: 13px; }
p { margin: 3px 0 10px; color: var(--color-text-2); line-height: 1.6; overflow-wrap: anywhere; }
p:last-child { margin-bottom: 0; }
code { padding: 16px; font-size: 20px; text-align: center; user-select: all; background: var(--color-fill-2); }
</style>
