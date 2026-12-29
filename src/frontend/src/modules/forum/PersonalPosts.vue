<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { forum, errorText, type ManagedPost } from '../../api/forum'
const items = ref<ManagedPost[]>([])
const page = ref(1)
const hasNext = ref(false)
const error = ref('')
const loading = ref(true)
const statusName = { VISIBLE: '可见', HIDDEN: '已下架', DELETED: '已删除' }
async function load(next = 1) {
  loading.value = true; error.value = ''
  try { const result = await forum.mine(next); items.value = result.items; page.value = next; hasNext.value = result.hasNext }
  catch (cause) { items.value = []; hasNext.value = false; error.value = errorText(cause) }
  finally { loading.value = false }
}
async function remove(id: string) {
  try { await forum.remove(id); await load(page.value) }
  catch (cause) { error.value = errorText(cause) }
}
onMounted(() => load())
</script>
<template>
  <a-card :bordered="false">
    <template #title><h1>我的帖子</h1></template>
    <a-alert v-if="error" type="error">{{ error }}</a-alert>
    <a-skeleton v-else-if="loading" animation><a-skeleton-line :rows="5" /></a-skeleton>
    <a-empty v-else-if="!items.length" description="目前没有发布记录" />
    <a-list v-else :bordered="false">
      <a-list-item v-for="post in items" :key="post.id" class="post-row">
        <div class="meta">
          <a-tag color="arcoblue">{{ post.board.name }}</a-tag>
          <a-tag :color="post.status === 'VISIBLE' ? 'green' : 'gray'">{{ statusName[post.status] }}</a-tag>
          <time>{{ new Date(post.publishedAt).toLocaleString() }}</time>
        </div>
        <RouterLink v-if="post.status === 'VISIBLE'" :to="'/posts/' + post.id" class="post-title">{{ post.title }}</RouterLink>
        <span v-else class="post-title">{{ post.title }}</span>
        <template #actions>
          <RouterLink v-if="post.status === 'VISIBLE'" :to="'/posts/' + post.id + '/edit'">编辑</RouterLink>
          <a-popconfirm v-if="post.status !== 'DELETED'" content="确认删除帖子？" @ok="remove(post.id)">
            <a-button type="text" status="danger" size="small">删除</a-button>
          </a-popconfirm>
        </template>
      </a-list-item>
    </a-list>
    <div v-if="page > 1 || hasNext" class="paging">
      <a-button :disabled="page === 1 || loading" @click="load(page - 1)">上一页</a-button>
      第 {{ page }} 页
      <a-button :disabled="!hasNext || loading" @click="load(page + 1)">下一页</a-button>
    </div>
  </a-card>
</template>
