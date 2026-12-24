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
  if (!window.confirm('确认删除帖子？')) return
  try { await forum.remove(id); await load(page.value) }
  catch (cause) { error.value = errorText(cause) }
}
onMounted(() => load())
</script>
<template>
  <h1>我的帖子</h1>
  <p v-if="error" class="error" role="alert">{{ error }}</p>
  <p v-if="loading" class="muted">加载中…</p>
  <p v-else-if="!items.length && !error" class="panel empty">目前没有发布记录</p>
  <article v-for="post in items" :key="post.id" class="panel post-row">
    <div class="meta"><span>{{ post.board.name }}</span><strong>{{ statusName[post.status] }}</strong></div>
    <RouterLink v-if="post.status === 'VISIBLE'" :to="'/posts/' + post.id" class="post-title">{{ post.title }}</RouterLink>
    <span v-else class="post-title">{{ post.title }}</span>
    <div class="actions">
      <RouterLink v-if="post.status === 'VISIBLE'" :to="'/posts/' + post.id + '/edit'">编辑</RouterLink>
      <el-button v-if="post.status !== 'DELETED'" type="danger" plain size="small" @click="remove(post.id)">删除</el-button>
    </div>
  </article>
  <div class="paging"><el-button :disabled="loading || page === 1" @click="load(page - 1)">上一页</el-button>
    <el-button :disabled="loading || !hasNext" @click="load(page + 1)">下一页</el-button></div>
</template>
