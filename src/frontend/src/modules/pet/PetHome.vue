<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { ApiError } from '../../api/request'
import { checkIn, displayDay, loadPet, type Pet } from '../../api/pet'
import { useSession } from '../../stores/session'
import GardenCat from './GardenCat.vue'
import { IconRefresh, IconCheckCircle, IconBook } from '@arco-design/web-vue/es/icon'

const session = useSession()
const pet = ref<Pet>()
const busy = ref<'loading' | 'signing' | null>(null)
const notice = ref('')
const error = ref('')
const guest = ref(false)
let lastDay = ''
let timer: number
let generation = 0

async function refresh(message = '') {
  const run = ++generation
  busy.value = 'loading'
  guest.value = false
  error.value = notice.value = ''
  const day = displayDay()
  try {
    const saved = await loadPet()
    if (run !== generation) return
    pet.value = saved
    lastDay = day
    notice.value = message
  } catch (cause) {
    if (run !== generation) return
    pet.value = undefined
    guest.value = cause instanceof ApiError && cause.status === 401
    if (!guest.value) error.value = '暂时无法读取宠物信息，请稍后刷新。'
  } finally {
    if (run === generation) busy.value = null
  }
}

async function sign() {
  if (busy.value || !pet.value || pet.value.checkedInToday) return
  if (lastDay !== displayDay()) return refresh('新的一天到了，请确认今日签到状态。')
  const run = ++generation
  busy.value = 'signing'
  notice.value = error.value = ''
  try {
    const result = await checkIn()
    if (run !== generation) return
    if (result.businessDate !== displayDay()) return refresh('已按北京时间更新签到状态。')
    pet.value = result.pet
    notice.value = result.duplicate ? '今天已经签到过了。' : '签到成功，成长值 +' + result.growthDelta
  } catch (cause) {
    if (run !== generation) return
    if (cause instanceof ApiError && cause.status === 401) {
      guest.value = true
      pet.value = undefined
    } else {
      await refresh()
      if (run + 1 === generation && pet.value) {
        if (pet.value.checkedInToday) notice.value = '已确认今天签到成功。'
        else error.value = '未查到今天的签到记录，可以重新签到。'
      }
    }
  } finally {
    if (run === generation) busy.value = null
  }
}

function onVisible() {
  if (document.visibilityState === 'visible' && !busy.value) void refresh()
}
// undefined 仅表示首次会话查询尚未完成。已确认的访客为 null，登录后也要刷新。
watch(() => session.checked ? (session.user?.userId ?? null) : undefined, (id, previous) => {
  if (previous !== undefined && previous !== id) {
    pet.value = undefined
    void refresh()
  }
})
onMounted(() => {
  void refresh()
  document.addEventListener('visibilitychange', onVisible)
  timer = window.setInterval(() => {
    if (pet.value && lastDay !== displayDay()) onVisible()
  }, 30000)
})
onUnmounted(() => {
  generation++
  window.clearInterval(timer)
  document.removeEventListener('visibilitychange', onVisible)
})
</script>

<template>
  <section class="pet-page" aria-labelledby="pet-title">
    <a-card :bordered="false" class="pet-home">
      <template #title><h1 id="pet-title">我的宠物</h1></template>
      <template #extra>
        <a-button type="text" :disabled="!!busy" @click="refresh()">
          <template #icon><icon-refresh /></template>刷新状态
        </a-button>
      </template>
      <div class="pet-overview" :aria-busy="!!busy">
        <GardenCat :stage="pet?.stage" :happy="pet?.checkedInToday" />
        <div v-if="pet" class="info">
          <div class="identity">
            <h2>校园小橘</h2>
            <a-tag color="orange">{{ pet.stage }}阶段</a-tag>
          </div>
          <dl class="metrics">
            <div><dt>成长值</dt><dd data-testid="growth">{{ pet.growthValue }}</dd></div>
            <div><dt>每日奖励</dt><dd>+{{ pet.dailyGrowth }}</dd></div>
          </dl>
          <a-button long size="large" :type="pet.checkedInToday ? 'secondary' : 'primary'"
            :loading="busy === 'signing'" :disabled="!!busy || pet.checkedInToday" @click="sign">
            <template v-if="pet.checkedInToday" #icon><icon-check-circle /></template>
            {{ busy === 'signing' ? '正在签到…' : pet.checkedInToday ? '今日已签到' : '每日签到' }}
          </a-button>
          <p class="hint">{{ pet.checkedInToday ? '明天再来看看小橘吧。' : '每天可签到一次，北京时间零点更新。' }}</p>
        </div>
        <div v-else class="info">
          <a-skeleton v-if="busy" animation aria-label="正在读取成长记录"><a-skeleton-line :rows="4" /></a-skeleton>
          <template v-else>
            <h2>{{ guest ? '登录后查看你的宠物' : '暂时无法加载' }}</h2>
            <p v-if="guest">登录后刷新此页，即可查看成长记录和签到。</p>
            <RouterLink to="/">回到帖子广场</RouterLink>
          </template>
        </div>
      </div>
      <a-alert v-if="notice" type="success" role="status">{{ notice }}</a-alert>
      <a-alert v-if="error" type="error" role="alert">{{ error }}</a-alert>
    </a-card>
    <a-card v-if="pet" :bordered="false">
      <template #title><h2 class="rules"><icon-book />成长规则</h2></template>
      <template #extra><span class="muted">规则版本 {{ pet.ruleVersion }}</span></template>
      <p class="description">{{ pet.ruleDescription }}</p>
    </a-card>
  </section>
</template>

<style scoped>
.pet-overview {
  display: grid;
  grid-template-columns: minmax(0, 44fr) minmax(0, 56fr);
  align-items: center;
  line-height: 1.6;
}
.pet-overview :deep(.garden) { border-radius: 10px; overflow: hidden; }
.info { padding: clamp(20px, 4vw, 48px); }
.identity, .rules { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.rules svg { color: rgb(var(--primary-6)); font-size: 18px; }
.identity h2 { font-size: 24px; }
.metrics { display: grid; grid-template-columns: 1fr 1fr; margin: 24px 0; }
.metrics div + div { padding-left: 24px; border-left: 1px solid var(--color-border-2); }
dt, .description, .info p { color: var(--color-text-2); }
dd { margin: 0; font-size: 28px; font-weight: 600; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
.hint { text-align: center; margin: 10px 0 0; font-size: 13px; }
.pet-home .arco-alert { margin: 16px 0 0; }
.description { margin: 0; line-height: 1.8; overflow-wrap: anywhere; }
@media (max-width: 820px) {
  .pet-overview { grid-template-columns: minmax(0, 1fr); }
  .info { padding: 20px 6px 6px; }
  .metrics { margin: 16px 0; }
}
</style>
