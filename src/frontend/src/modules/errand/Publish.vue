<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { publisher, message } from './errand'
import './errand.css'

const draft = reactive({ summary: '', content: '', reward: '', deadline: '', handover: '' })
const router = useRouter()
const error = ref(''), busy = ref(false)
const publish = publisher()
async function submit() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const result = await publish(draft)
    await router.replace('/errands/' + result.taskId)
  } catch (e) { error.value = message(e) }
  finally { busy.value = false }
}
</script>

<template>
  <section class="errands editor">
    <RouterLink to="/errands">返回跑腿大厅</RouterLink>
    <a-card :bordered="false" class="detail">
      <form class="editor-form" @submit.prevent="submit">
        <h1>发布跑腿任务</h1>
        <label>任务概要<a-input :max-length="120" v-model="draft.summary" placeholder="例如，代取图书馆预约书籍" :input-attrs="{ required: true }" /></label>
        <label>公开内容<a-textarea :max-length="5000" v-model="draft.content" placeholder="描述任务要求，请勿填写手机号或取件码" :textarea-attrs="{ rows: 5, required: true }" /></label>
        <label>报酬（元，线下结算）<a-input v-model="draft.reward" placeholder="5.00" :input-attrs="{ inputmode: 'decimal', required: true }" /></label>
        <label>接单截止时间（北京时间）<a-input v-model="draft.deadline" :input-attrs="{ type: 'datetime-local', required: true }" /></label>
        <label>私密交接（选填）<a-textarea :max-length="2000" v-model="draft.handover" placeholder="仅任务双方及获授权的管理员可查看" :textarea-attrs="{ rows: 3 }" /></label>
        <a-alert type="error" role="alert" v-if="error">{{ error }}。若发布结果未知，保持内容不变即可安全重试。</a-alert>
        <a-button type="primary" html-type="submit" :loading="busy">发布任务</a-button>
      </form>
    </a-card>
  </section>
</template>
