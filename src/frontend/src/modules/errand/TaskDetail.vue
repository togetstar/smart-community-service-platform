<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { request } from '../../api/request'
import { canAdvance, labels, dateText, message, money, post, type Detail, type Cancellation, type Dispute } from './errand'
import PrivateHandover from './PrivateHandover.vue'
import './errand.css'

const router = useRouter()
const path = '/errands/' + encodeURIComponent(String(useRoute().params.id))
const task = ref<Detail>(), cancel = ref<Cancellation>()
const busy = ref(false), error = ref(''), reason = ref(''), description = ref('')
const needsRefresh = ref(false)
function onVisibility() {
  if (!document.hidden && !busy.value) void reload()
}
onMounted(() => { document.addEventListener('visibilitychange', onVisibility); void reload() })
onUnmounted(() => { document.removeEventListener('visibilitychange', onVisibility) })

async function reload() {
  busy.value = true
  task.value = undefined
  cancel.value = undefined
  error.value = ''
  try {
    const value = await request<Detail>(path)
    if (value.pendingCancellationId) cancel.value = await request<Cancellation>('/cancellations/' + value.pendingCancellationId)
    task.value = value
    needsRefresh.value = false
  } catch (e) { error.value = message(e) }
  finally { busy.value = false }
}
async function act(url: string, body?: object, dispute = false) {
  if (busy.value || needsRefresh.value) return
  busy.value = true
  try {
    const result = await post<Dispute>(url, body)
    if (dispute) { await router.push('/disputes/' + result.id); return }
    reason.value = ''
    await reload()
  } catch (e) {
    error.value = message(e)
    needsRefresh.value = true
  } finally { busy.value = false }
}
</script>

<template>
  <section class="errands editor">
    <div class="split"><RouterLink to="/errands">返回跑腿大厅</RouterLink>
      <el-button :disabled="busy" @click="reload">刷新进度</el-button></div>
    <p class="error" role="alert" v-if="error">{{ error }}{{ needsRefresh ? '。请先刷新进度再操作。' : '' }}</p>
    <template v-if="task">
      <article class="card detail">
        <div class="split"><span class="board-label">{{ labels[task.status] }}</span><strong>{{ money(task.rewardCents) }}</strong></div>
        <h1>{{ task.summary }}</h1>
        <div class="muted">任务 #{{ task.id }} · 接单截止 {{ dateText(task.deadlineAt) }}（北京时间）</div>
        <p class="post-body">{{ task.content }}</p>
        <div class="actions">
          <el-button v-if="task.viewerRole === 'NONE' && task.status === 'OPEN'" type="primary"
            :disabled="busy || needsRefresh" @click="act(path + '/accept')">接下任务</el-button>
          <el-button v-if="canAdvance(task)" type="primary" :disabled="busy || needsRefresh"
            @click="act(path + (task.viewerRole === 'ACCEPTOR' ? '/submit-completion' : '/confirm-completion'))">
            {{ task.viewerRole === 'ACCEPTOR' ? '提交完成' : '确认完成' }}
          </el-button>
        </div>
        <PrivateHandover v-if="task.viewerRole !== 'NONE' && !busy" :task-id="task.id" />
      </article>
      <template v-if="task.viewerRole !== 'NONE'">
        <section v-if="cancel" class="card detail">
          <h2>取消申请 · {{ cancel.viewerRole === 'REQUESTER' ? '等待对方答复' : '等待你答复' }}</h2>
          <p>{{ cancel.reason }}</p><p class="muted">答复期限 {{ dateText(cancel.expiresAt) }}，到期后可继续履约。</p>
          <div v-if="!needsRefresh && cancel.status === 'PENDING'" class="actions">
            <el-button v-if="cancel.viewerRole === 'REQUESTER'" :disabled="busy"
              @click="act('/cancellations/' + cancel.requestId + '/withdraw')">撤回申请</el-button>
            <template v-else>
              <el-button v-for="(label,key) in { APPROVE: '同意取消', REJECT: '拒绝取消' }" :key="key" :disabled="busy"
                @click="act('/cancellations/' + cancel.requestId + '/decision', { decision: key })">{{ label }}</el-button>
            </template>
          </div>
        </section>
        <details v-else-if="['OPEN','ACCEPTED','AWAITING_CONFIRMATION'].includes(task.status)" class="card detail">
          <summary>{{ task.status === 'OPEN' ? '取消任务' : '申请取消' }}</summary>
          <form class="editor-form" @submit.prevent="act(path + '/cancellations', { reason })">
            <p>{{ task.status === 'OPEN' ? '提交后将直接取消尚未被接取的任务。' : '需对方同意，等待答复期间暂停履约。' }}</p>
            <textarea v-model.trim="reason" required maxlength="2000" aria-label="取消理由" placeholder="请填写取消理由"></textarea>
            <el-button native-type="submit" :disabled="busy || needsRefresh || !reason">{{ task.status === 'OPEN' ? '确认取消任务' : '提交申请' }}</el-button>
          </form>
        </details>
        <section v-if="task.hasAcceptor" class="card detail">
          <h2>任务纠纷</h2>
          <p v-for="id in task.disputeIds" :key="id"><RouterLink :to="'/disputes/' + id">查看对话与处理意见 #{{ id }}</RouterLink></p>
          <form class="editor-form" @submit.prevent="act(path + '/disputes', { description }, true)">
            <textarea v-model.trim="description" required maxlength="2000" aria-label="纠纷说明" placeholder="请说明争议。已有待处理纠纷时将打开原对话。"></textarea>
            <el-button native-type="submit" :disabled="busy || needsRefresh || !description">反馈纠纷</el-button>
          </form>
        </section>
      </template>
    </template>
  </section>
</template>
