<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { request } from '../../api/request'
import { dateText, message, type Dispute, type Page } from './errand'
import './errand.css'
const result = ref<Page<Dispute>>(), status = ref('PENDING'), error = ref(''), busy = ref(false)
async function load(page = 1) {
  busy.value = true
  error.value = ''
  result.value = undefined
  try { result.value = await request<Page<Dispute>>('/admin/errand-disputes?status=' + status.value + '&page=' + page) }
  catch (e) { error.value = message(e) }
  finally { busy.value = false }
}
onMounted(() => load())
</script>

<template>
  <section class="errands">
    <RouterLink to="/errands">返回跑腿大厅</RouterLink>
    <div class="section-heading">
      <h1>跑腿纠纷管理</h1>
      <select v-model="status" :disabled="busy" @change="load()" aria-label="处理状态">
        <option value="PENDING">待处理</option><option value="RESOLVED">已结案</option>
      </select>
    </div>
    <p class="error" v-if="error" role="alert">{{ error }}</p>
    <template v-if="result">
      <RouterLink class="card post-row" v-for="item in result.items" :key="item.id" :to="'/admin/errand-disputes/' + item.id">
        <span class="muted">纠纷 #{{ item.id }} · 任务 #{{ item.taskId }} · {{ dateText(item.createdAt) }}</span>
        {{ item.description }}
      </RouterLink>
      <p v-if="!result.items.length" class="empty">暂无纠纷记录</p>
      <div class="paging" v-if="result.page > 1 || result.hasNext">
        <el-button :disabled="result.page === 1" @click="load(result.page - 1)">上一页</el-button>
        <el-button :disabled="!result.hasNext" @click="load(result.page + 1)">下一页</el-button>
      </div>
    </template>
  </section>
</template>
