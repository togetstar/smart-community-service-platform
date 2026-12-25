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
    <RouterLink class="back" to="/errands">返回跑腿大厅</RouterLink>
    <a-card :bordered="false">
      <template #title><h1>跑腿纠纷管理</h1></template>
      <template #extra>
        <a-select v-model="status" :disabled="busy" @change="load()" aria-label="处理状态" style="width: 112px">
          <a-option value="PENDING">待处理</a-option><a-option value="RESOLVED">已结案</a-option>
        </a-select>
      </template>
      <a-alert v-if="error" type="error">{{ error }}</a-alert>
      <a-skeleton v-if="busy" animation><a-skeleton-line :rows="4" /></a-skeleton>
      <template v-if="result">
        <a-empty v-if="!result.items.length" description="暂无纠纷记录" />
        <a-list v-else :bordered="false">
          <a-list-item v-for="item in result.items" :key="item.id">
            <div class="meta">纠纷 #{{ item.id }} · 任务 #{{ item.taskId }} · {{ dateText(item.createdAt) }}</div>
            <RouterLink :to="'/admin/errand-disputes/' + item.id">{{ item.description }}</RouterLink>
          </a-list-item>
        </a-list>
        <div class="paging" v-if="result.page > 1 || result.hasNext">
          <a-button :disabled="result.page === 1" @click="load(result.page - 1)">上一页</a-button>
          <a-button :disabled="!result.hasNext" @click="load(result.page + 1)">下一页</a-button>
        </div>
      </template>
    </a-card>
  </section>
</template>
