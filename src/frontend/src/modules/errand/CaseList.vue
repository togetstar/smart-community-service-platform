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
      <a-select v-model="status" :disabled="busy" @change="load()" aria-label="处理状态">
        <a-option value="PENDING">待处理</a-option><a-option value="RESOLVED">已结案</a-option>
      </a-select>
    </div>
    <a-alert type="error" v-if="error" role="alert">{{ error }}</a-alert>
    <template v-if="result">
      <RouterLink class="case-row" v-for="item in result.items" :key="item.id" :to="'/admin/errand-disputes/' + item.id">
        <a-card hoverable :bordered="false">
          <div class="meta">纠纷 #{{ item.id }} · 任务 #{{ item.taskId }} · {{ dateText(item.createdAt) }}</div>
          {{ item.description }}
        </a-card>
      </RouterLink>
      <a-empty v-if="!result.items.length" description="暂无纠纷记录" />
      <div class="paging" v-if="result.page > 1 || result.hasNext">
        <a-button :disabled="result.page === 1" @click="load(result.page - 1)">上一页</a-button>
        <a-button :disabled="!result.hasNext" @click="load(result.page + 1)">下一页</a-button>
      </div>
    </template>
  </section>
</template>
