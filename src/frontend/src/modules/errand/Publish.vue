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
    <form class="card detail editor-form" @submit.prevent="submit">
      <h1>发布跑腿任务</h1>
      <label>任务概要<input required maxlength="120" v-model="draft.summary" placeholder="例如，代取图书馆预约书籍"></label>
      <label>公开内容<textarea required maxlength="5000" rows="5" v-model="draft.content" placeholder="描述任务要求，请勿填写手机号或取件码"></textarea></label>
      <label>报酬（元，线下结算）<input required inputmode="decimal" v-model="draft.reward" placeholder="5.00"></label>
      <label>接单截止时间（北京时间）<input type="datetime-local" required v-model="draft.deadline"></label>
      <label>私密交接（选填）<textarea maxlength="2000" rows="3" v-model="draft.handover" placeholder="仅任务双方及获授权的管理员可查看"></textarea></label>
      <p role="alert" v-if="error" class="error">{{ error }}。若发布结果未知，保持内容不变即可安全重试。</p>
      <el-button type="primary" native-type="submit" :loading="busy">发布任务</el-button>
    </form>
  </section>
</template>
