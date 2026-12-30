<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { request } from '../../api/request'
import { post, dateText, labels, message, resolutionBody, type Message, type Dispute, type Review, type Page } from './errand'
import PrivateHandover from './PrivateHandover.vue'
import './errand.css'
const route = useRoute()
const admin = route.path.startsWith('/admin/')
const path = (admin ? '/admin/errand-disputes/' : '/disputes/') + encodeURIComponent(String(route.params.id))
const dispute = ref<Dispute>(), review = ref<Review>(), messages = ref<Message[]>([])
const more = ref(true), busy = ref(false), stale = ref(false), error = ref('')
const content = ref(''), opinion = ref(''), reason = ref(''), reference = ref(''), adjust = ref(false)
let page = 1
async function readPage() {
  const data = await request<Page<Message>>(path + '/messages?page=' + page)
  const unique = new Map(messages.value.map(m => [m.id, m]))
  for (const item of data.items) unique.set(item.id, item)
  messages.value = [...unique.values()]
  more.value = data.hasNext
  page++
}
async function load(reset = true) {
  busy.value = true
  error.value = ''
  try {
    if (reset) {
      dispute.value = undefined
      review.value = undefined
      messages.value = []
      more.value = true
      page = 1
      if (admin) {
        review.value = await request<Review>(path)
        dispute.value = review.value.dispute
        if (review.value.task.status !== 'AWAITING_CONFIRMATION') adjust.value = false
      } else dispute.value = await request<Dispute>(path)
    }
    await readPage()
    if (reset) stale.value = false
  } catch (e) { error.value = message(e) }
  finally { busy.value = false }
}
async function submit() {
  if (busy.value || stale.value || more.value) return
  busy.value = true
  try {
    if (admin && review.value) {
      const body = resolutionBody(review.value, messages.value, more.value, opinion.value, adjust.value, reason.value, reference.value)
      await post(path + '/resolution', body)
    } else if (!admin) {
      await post(path + '/messages', { content: content.value })
      content.value = ''
    }
    await load()
  } catch (e) {
    error.value = message(e)
    stale.value = true
  } finally { busy.value = false }
}
onMounted(() => load())
</script>

<template>
  <section class="errands editor">
    <div class="split">
      <RouterLink :to="admin ? '/admin/errand-disputes' : '/errands/' + (dispute?.taskId || '')">{{ admin ? '返回纠纷列表' : '返回任务' }}</RouterLink>
      <a-button :disabled="busy" @click="load()">刷新进度与对话</a-button>
    </div>
    <a-alert type="error" v-if="error" role="alert">{{ error }}{{ stale ? '。草稿已保留，请刷新后复核。' : '' }}</a-alert>
    <a-card :bordered="false" class="detail" v-if="dispute">
      <h1>纠纷 #{{ dispute.id }} · {{ dispute.status === 'PENDING' ? '待处理' : '已结案' }}</h1>
      <RouterLink :to="'/errands/' + dispute.taskId">任务 #{{ dispute.taskId }}</RouterLink>
      <span v-if="review" class="muted"> · {{ labels[review.task.status] }} · 版本 {{ review.task.version }}</span>
      <PrivateHandover v-if="admin" :task-id="dispute.taskId" admin />
      <p v-for="m in messages" :key="m.id" class="comment">
        <span class="meta">{{ m.senderRole === 'PUBLISHER' ? '发布者' : '接单人' }} · {{ dateText(m.createdAt) }}</span>
        <span class="comment-body">{{ m.content }}</span>
      </p>
      <a-button v-if="more" :disabled="busy" @click="load(false)">继续查看发言</a-button>
      <section v-if="dispute.resolution" class="private">
        <h2>处理意见</h2>
        <p>{{ dispute.resolution.opinion }}</p>
        <p v-if="dispute.resolution.reason !== dispute.resolution.opinion">理由：{{ dispute.resolution.reason }}</p>
        {{ labels[dispute.resolution.beforeStatus] }} → {{ labels[dispute.resolution.afterStatus] }} · {{ dateText(dispute.resolution.handledAt) }}
      </section>
      <form v-else-if="!more" class="editor-form" @submit.prevent="submit">
        <template v-if="admin">
          <label>处理意见<a-textarea show-word-limit v-model.trim="opinion" :max-length="2000" :textarea-attrs="{ required: true }" /></label>
          <a-checkbox v-model="adjust" v-if="review?.task.status === 'AWAITING_CONFIRMATION'">
            同时确认完成（需调整权限及已核实的发布者确认依据）
          </a-checkbox>
          <template v-if="adjust">
            <label>调整理由<a-input v-model.trim="reason" :max-length="2000" :input-attrs="{ required: true }" /></label>
            <label>确认依据编号<a-input v-model.trim="reference" :max-length="128" :input-attrs="{ required: true }" /></label>
          </template>
        </template>
        <label v-else>补充说明<a-textarea show-word-limit v-model.trim="content" :max-length="2000" :textarea-attrs="{ required: true }" /></label>
        <a-button html-type="submit" type="primary" :disabled="busy || stale || !(admin ? opinion : content).trim()">
          {{ admin ? '提交意见并结案' : '发送' }}
        </a-button>
      </form>
    </a-card>
  </section>
</template>
