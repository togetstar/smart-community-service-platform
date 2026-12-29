<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { forum, errorText, type Board, type Post } from '../../api/forum'
import { useRoute } from 'vue-router'
import { IconThumbUp, IconMessage } from '@arco-design/web-vue/es/icon'
const { boards } = defineProps<{ boards: Board[] }>()
const route = useRoute()
const items = ref<Post[]>([])
const boardId = computed(() => String(route.query.board || ''))
const q = computed(() => String(route.query.q || ''))
const page = ref(1)
const hasNext = ref(false)
const loading = ref(true)
const error = ref('')
let sequence = 0

async function load(next = 1) {
  const run = ++sequence
  loading.value = true
  error.value = ''
  try {
    const result = await forum.posts(next, q.value, boardId.value)
    if (run !== sequence) return
    items.value = result.items
    page.value = result.page
    hasNext.value = result.hasNext
  } catch (cause) {
    if (run === sequence) { items.value = []; hasNext.value = false; error.value = errorText(cause) }
  } finally { if (run === sequence) loading.value = false }
}
watch([boardId, q], () => load(), { immediate: true })
</script>

<template>
  <a-card :bordered="false">
    <template #title><h1>{{ boards.find(b => b.id === boardId)?.name || '帖子广场' }}</h1></template>
    <template #extra><span class="muted">最新发布</span></template>
    <a-tag v-if="q" closable color="arcoblue" @close="$router.push({ query: { board: boardId || undefined } })">搜索 · {{ q }}</a-tag>
    <a-alert v-if="error" type="error">{{ error }}</a-alert>
    <a-skeleton v-else-if="loading" animation><a-skeleton-line :rows="5" /></a-skeleton>
    <a-empty v-else-if="!items.length" description="暂无符合条件的帖子" />
    <a-list v-else :bordered="false">
      <a-list-item v-for="post in items" :key="post.id" class="post-row">
        <div class="row">
          <a-avatar :size="40">{{ post.author.displayName.slice(0, 1) }}</a-avatar>
          <div class="summary">
            <div class="meta">
              <span>{{ post.author.displayName }}</span>
              <time>{{ new Date(post.publishedAt).toLocaleString() }}</time>
              <a-tag color="arcoblue" size="small">{{ post.board.name }}</a-tag>
            </div>
            <RouterLink class="post-title" :to="'/posts/' + post.id">{{ post.title }}</RouterLink>
          </div>
          <div class="stats">
            <span title="点赞"><icon-thumb-up /> {{ post.likeCount }}</span>
            <span title="评论"><icon-message /> {{ post.commentCount }}</span>
          </div>
        </div>
      </a-list-item>
    </a-list>
    <div v-if="page > 1 || hasNext" class="paging">
      <a-button :disabled="page === 1 || loading" @click="load(page - 1)">上一页</a-button>
      第 {{ page }} 页
      <a-button :disabled="!hasNext || loading" @click="load(page + 1)">下一页</a-button>
    </div>
  </a-card>
</template>
