<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { forum, errorText, type Board, type Post } from '../../api/forum'
const boards = ref<Board[]>([])
const items = ref<Post[]>([])
const boardId = ref('')
const q = ref('')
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
function select(id: string) { boardId.value = id; void load() }
onMounted(async () => {
  try { boards.value = (await forum.boards()).items } catch (cause) { error.value = errorText(cause) }
  await load()
})
</script>

<template>
  <div class="feed">
    <aside class="panel board-menu">
      <h2>话题板块</h2>
      <button :class="{ selected: !boardId }" @click="select('')">全部帖子</button>
      <button v-for="board in boards" :key="board.id" :class="{ selected: boardId === board.id }"
              @click="select(board.id)">{{ board.name }}</button>
    </aside>
    <section>
      <div class="section-heading">
        <h1>{{ boardId ? boards.find(b => b.id === boardId)?.name : '帖子广场' }}</h1>
        <form class="search" @submit.prevent="load()">
          <el-input v-model="q" aria-label="搜索帖子" placeholder="搜索标题或正文" maxlength="100" clearable />
          <el-button type="primary" native-type="submit">搜索</el-button>
        </form>
      </div>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p v-if="loading" class="muted">加载中…</p>
      <p v-else-if="!items.length" class="panel empty">暂无符合条件的帖子</p>
      <article v-for="post in items" :key="post.id" class="panel post-row">
        <span class="board-label">{{ post.board.name }}</span>
        <RouterLink class="post-title" :to="'/posts/' + post.id">{{ post.title }}</RouterLink>
        <div class="meta"><span>{{ post.author.displayName }}</span><time>{{ new Date(post.publishedAt).toLocaleString() }}</time></div>
        <div class="meta"><span>赞 {{ post.likeCount }}</span><span>评论 {{ post.commentCount }}</span></div>
      </article>
      <div class="paging">
        <el-button :disabled="page === 1 || loading" @click="load(page - 1)">上一页</el-button>
        <span>第 {{ page }} 页</span>
        <el-button :disabled="!hasNext || loading" @click="load(page + 1)">下一页</el-button>
      </div>
    </section>
  </div>
</template>
