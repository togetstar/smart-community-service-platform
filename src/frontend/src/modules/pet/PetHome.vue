<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { ApiError } from '../../api/request'
import { checkIn, displayDay, loadPet, type Pet } from '../../api/pet'
import { useSession } from '../../stores/session'
import GardenCat from './GardenCat.vue'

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
  <div class="pet-page">
    <div class="section-heading">
      <h1>我的宠物</h1>
      <button class="refresh" type="button" :disabled="!!busy" @click="refresh()">刷新状态</button>
    </div>
    <section class="panel home" :aria-busy="!!busy">
      <GardenCat :stage="pet?.stage" :happy="pet?.checkedInToday" />
      <div v-if="pet" class="info">
        <span class="badge">{{ pet.stage }}阶段</span>
        <h2>校园小橘</h2>
        <div class="stats">
          <div>成长值<strong data-testid="growth">{{ pet.growthValue }}</strong></div>
          <div>每日奖励<strong>+{{ pet.dailyGrowth }}</strong></div>
        </div>
        <button class="sign" type="button" :disabled="!!busy || pet.checkedInToday" @click="sign">
          {{ busy === 'signing' ? '正在签到…' : pet.checkedInToday ? '今日已签到' : '每日签到' }}
        </button>
        <p class="muted">{{ pet.checkedInToday ? '明天再来看看小橘吧。' : '每天可签到一次，北京时间零点更新。' }}</p>
      </div>
      <div v-else class="info">
        <h2>{{ guest ? '登录后查看你的宠物' : busy ? '正在读取成长记录…' : '暂时无法加载' }}</h2>
        <p v-if="guest">登录后刷新此页，即可查看成长记录和签到。</p>
        <RouterLink v-if="!busy" to="/">回到帖子广场</RouterLink>
      </div>
    </section>
    <p v-if="notice" class="success" role="status">{{ notice }}</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <section v-if="pet" class="panel rules">
      <h2>成长规则</h2>
      <p>{{ pet.ruleDescription }}</p>
      <small class="muted">按北京时间自然日计算 · 规则版本 {{ pet.ruleVersion }}</small>
    </section>
  </div>
</template>

<style scoped>
.pet-page { max-width: 880px; margin: auto; }
.home { overflow: hidden; display: grid; grid-template-columns: 1fr 1fr; }
.info { align-self: center; padding: 36px; }
.badge { display: inline-block; color: #87501a; background: #fff1d7; border-radius: 16px; padding: 3px 12px; font-size: 13px; }
.info h2 { font-size: 26px; margin: 10px 0 18px; }
.stats { display: flex; gap: 18%; color: #62718a; font-size: 14px; }
.stats strong { display: block; color: #19345e; font-size: 28px; font-variant-numeric: tabular-nums; }
button { font: inherit; cursor: pointer; }
.refresh { color: #315ca8; background: transparent; border: none; padding: 6px 0; }
.sign { width: 100%; padding: 11px; margin-top: 22px; color: white; border: none; background: #315ca8; border-radius: 8px; font-weight: 600; }
.sign:hover:enabled { background: #244981; }
button:disabled { cursor: default; color: #486581; }
.sign:disabled { background: #eaf1f8; }
.info p { margin: 10px 0 0; font-size: 14px; }
.success { background: #e0f4eb; color: #205e47; padding: 10px 16px; border-radius: 8px; }
.rules { margin-top: 18px; padding: 20px 26px; }
.rules p { margin: 6px 0; }
@media (max-width: 680px) {
  .home { grid-template-columns: 1fr; }
  .info { padding: 20px; }
}
</style>
