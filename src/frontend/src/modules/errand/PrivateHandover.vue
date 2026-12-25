<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { request } from '../../api/request'
import { message } from './errand'

const props = defineProps<{ taskId: string; admin?: boolean }>()
const value = ref<string | null>(), busy = ref(false), error = ref('')
let generation = 0
function hide() {
  generation++
  value.value = undefined
  error.value = ''
}
async function toggle() {
  if (value.value !== undefined) { hide(); return }
  const current = ++generation
  error.value = ''
  busy.value = true
  try {
    const path = (props.admin ? '/admin' : '') + '/errands/' + props.taskId + '/private-handover'
    const data = await request<{ privateHandover: string | null }>(path)
    if (current === generation) value.value = data.privateHandover
  } catch (e) { if (current === generation) error.value = message(e) }
  finally { busy.value = false }
}
onMounted(() => document.addEventListener('visibilitychange', hide))
onUnmounted(() => { document.removeEventListener('visibilitychange', hide); hide() })
</script>

<template>
  <div class="handover">
    <a-button :loading="busy" @click="toggle">{{ value === undefined ? '查看私密交接' : '隐藏交接信息' }}</a-button>
    <a-alert v-if="error" type="error" role="alert">{{ error }}</a-alert>
    <p class="private" v-if="value !== undefined">{{ value || '未填写交接信息' }}</p>
  </div>
</template>

<style scoped>
.handover { margin-top: 14px; }
</style>
