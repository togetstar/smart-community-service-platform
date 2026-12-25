<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { errorText, forum, type Favorite } from '../../api/forum'
const items = ref<Favorite[]>([])
const page = ref(1)
const hasNext = ref(false)
const error = ref('')
const loading = ref(true)
async function load(next = 1) {
  loading.value = true; error.value = ''
  try { const result = await forum.favorites(next); items.value = result.items; page.value = next; hasNext.value = result.hasNext }
  catch (cause) { items.value = []; hasNext.value = false; error.value = errorText(cause) }
  finally { loading.value = false }
}
async function remove(id: string) {
  try { await forum.favorite(id, false); await load(page.value) }
  catch (cause) { error.value = errorText(cause) }
}
onMounted(() => load())
</script>
<template>
  <h1>我的收藏</h1>
  <p v-if="error" class="error" role="alert">{{ error }}</p>
  <p v-if="loading" class="muted">加载中…</p>
  <p v-else-if="!items.length && !error" class="panel empty">暂无收藏</p>
  <article v-for="item in items" :key="item.postId" class="panel post-row">
    <template v-if="item.available && item.post">
      <span class="board-label">{{ item.post.board.name }}</span>
      <RouterLink class="post-title" :to="'/posts/' + item.postId">{{ item.post.title }}</RouterLink>
      <div class="meta">{{ item.post.author.displayName }}</div>
    </template>
    <p v-else class="muted">原帖已失效</p>
    <el-button size="small" @click="remove(item.postId)">取消收藏</el-button>
  </article>
  <div class="paging"><el-button :disabled="loading || page === 1" @click="load(page - 1)">上一页</el-button>
    <el-button :disabled="loading || !hasNext" @click="load(page + 1)">下一页</el-button></div>
</template>
