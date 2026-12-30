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
  <a-card :bordered="false" class="errands editor">
    <template #title><h1>发布跑腿任务</h1></template>
    <template #extra><RouterLink to="/errands">返回跑腿大厅</RouterLink></template>
    <a-alert v-if="error" type="error" role="alert">{{ error }}。若发布结果未知，保持内容不变即可安全重试。</a-alert>
    <a-form :model="draft" layout="vertical" :disabled="busy" @submit-success="submit">
      <a-form-item field="summary" label="任务概要">
        <a-input v-model="draft.summary" :input-attrs="{ 'aria-label': '任务概要' }" :max-length="120" show-word-limit
          placeholder="例如，代取图书馆预约书籍" />
      </a-form-item>
      <a-form-item field="content" label="公开内容">
        <a-textarea v-model="draft.content" :textarea-attrs="{ 'aria-label': '公开内容' }" :max-length="5000" show-word-limit
          :auto-size="{ minRows: 5, maxRows: 16 }" placeholder="描述任务要求，请勿填写手机号或取件码" />
      </a-form-item>
      <a-form-item field="reward" label="报酬（元，线下结算）">
        <a-input v-model="draft.reward" :input-attrs="{ 'aria-label': '报酬（元，线下结算）', inputmode: 'decimal' }" placeholder="5.00" />
      </a-form-item>
      <a-form-item field="deadline" label="接单截止时间（北京时间）">
        <input type="datetime-local" class="deadline" aria-label="接单截止时间（北京时间）" required :disabled="busy" v-model="draft.deadline">
      </a-form-item>
      <a-form-item field="handover" label="私密交接（选填）">
        <a-textarea v-model="draft.handover" :textarea-attrs="{ 'aria-label': '私密交接（选填）' }" :max-length="2000"
          :auto-size="{ minRows: 3, maxRows: 10 }" placeholder="仅任务双方及获授权的管理员可查看" />
      </a-form-item>
      <div class="actions">
        <a-button type="primary" html-type="submit" :loading="busy"
          :disabled="busy || !draft.summary.trim() || !draft.content.trim() || !draft.reward || !draft.deadline">发布任务</a-button>
      </div>
    </a-form>
  </a-card>
</template>
