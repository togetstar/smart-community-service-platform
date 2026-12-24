<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElButton } from 'element-plus'
import 'element-plus/es/components/button/style/css'
import { request } from '../../api/request'

type Board = { id: string; name: string; sortOrder: number }

const boards = ref<Board[]>([])
const loading = ref(true)
const failed = ref(false)

async function refresh() {
  loading.value = true
  failed.value = false
  try {
    boards.value = (await request<{ items: Board[] }>('/boards')).items
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

onMounted(refresh)
</script>

<template>
  <main>
    <h1>校园社区服务平台</h1>
    <section aria-labelledby="boards-heading">
      <h2 id="boards-heading">板块</h2>
      <p v-if="loading" role="status">正在加载板块…</p>
      <template v-else-if="failed">
        <p role="alert">暂时无法读取板块。</p>
        <ElButton @click="refresh">重试</ElButton>
      </template>
      <p v-else-if="!boards.length">暂无启用板块</p>
      <ul v-else>
        <li v-for="board in boards" :key="board.id">{{ board.name }}</li>
      </ul>
    </section>
  </main>
</template>
