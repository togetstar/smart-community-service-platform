<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError, errorText, forum, type Detail } from '../../api/forum'
import { useSession } from '../../stores/session'

const route = useRoute()
const router = useRouter()
const session = useSession()
const post = ref<Detail | null>(null)
const error = ref('')
const loading = ref(true)
const busy = ref(false)
const comment = ref('')
let readNumber = 0
const id = String(route.params.id)

async function load(page = 1) {
  const number = ++readNumber
  loading.value = true
  try {
    const data = await forum.detail(id, page)
    if (number === readNumber) post.value = data
  } catch (cause) {
    if (number === readNumber) {
      post.value = null
      error.value = errorText(cause)
    }
  } finally { if (number === readNumber) loading.value = false }
}

async function mutate(action: () => Promise<unknown>, page = 1) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await action(); await load(page) }
  catch (cause) {
    error.value = errorText(cause)
    if (cause instanceof ApiError && cause.code === 'POST_UNAVAILABLE') post.value = null
  } finally { busy.value = false }
}

function toggleLike() {
  if (!post.value?.viewer) return
  void mutate(() => forum.like(id, !post.value!.viewer!.liked))
}
function toggleFavorite() {
  if (!post.value?.viewer) return
  void mutate(() => forum.favorite(id, !post.value!.viewer!.favorited))
}
function submitComment() {
  if (!comment.value.trim()) return
  void mutate(async () => { await forum.comment(id, comment.value); comment.value = '' })
}
function removeComment(commentId: string) {
  if (!window.confirm('确认撤回这条评论？')) return
  void mutate(() => forum.deleteComment(commentId))
}
async function removePost() {
  if (!window.confirm('确认删除这篇帖子？')) return
  busy.value = true
  try { await forum.remove(id); await router.push('/me/posts') }
  catch (cause) { error.value = errorText(cause) }
  finally { busy.value = false }
}
onMounted(() => load())
</script>

<template>
  <RouterLink to="/" class="back">← 返回帖子广场</RouterLink>
  <p v-if="error" class="error" role="alert">{{ error }}</p>
  <p v-if="loading" class="muted">加载中…</p>
  <p v-else-if="!post" class="panel empty">帖子不存在或不可访问</p>
  <template v-if="post">
    <article class="panel detail">
      <span class="board-label">{{ post.board.name }}</span>
      <h1>{{ post.title }}</h1>
      <div class="meta"><span>{{ post.author.displayName }}</span><time>{{ new Date(post.publishedAt).toLocaleString() }}</time></div>
      <div class="post-body">{{ post.body }}</div>
      <div class="actions">
        <el-button :disabled="!post.viewer || busy" :type="post.viewer?.liked ? 'primary' : 'default'" @click="toggleLike">
          {{ post.viewer?.liked ? '已点赞' : '点赞' }} {{ post.likeCount }}
        </el-button>
        <el-button :disabled="!post.viewer || busy" @click="toggleFavorite">{{ post.viewer?.favorited ? '取消收藏' : '收藏' }}</el-button>
        <template v-if="post.viewer?.isAuthor">
          <RouterLink :to="'/posts/' + id + '/edit'">编辑</RouterLink>
          <el-button :disabled="busy" @click="mutate(() => forum.commentSetting(id, !post!.commentsEnabled))">
            {{ post.commentsEnabled ? '关闭评论' : '开启评论' }}
          </el-button>
          <el-button type="danger" plain :disabled="busy" @click="removePost">删除帖子</el-button>
        </template>
      </div>
      <p v-if="!post.viewer" class="muted">登录后可以点赞、收藏和评论。</p>
    </article>
    <section class="panel detail">
      <h2>评论（{{ post.commentCount }}）</h2>
      <form v-if="post.viewer && post.commentsEnabled" @submit.prevent="submitComment">
        <el-input v-model="comment" type="textarea" :rows="3" maxlength="2000" show-word-limit placeholder="写下你的评论" />
        <el-button type="primary" native-type="submit" :disabled="busy || !comment.trim()">发表评论</el-button>
      </form>
      <p v-else-if="!post.commentsEnabled" class="muted">帖主已关闭评论，历史评论仍可查看。</p>
      <p v-if="!post.comments.items.length" class="muted">暂无评论</p>
      <div v-for="item in post.comments.items" :key="item.id" class="comment">
        <div class="meta"><strong>{{ item.author.displayName }}</strong><time>{{ new Date(item.createdAt).toLocaleString() }}</time></div>
        <p class="comment-body">{{ item.body }}</p>
        <el-button v-if="item.author.kind === 'NAMED' && session.user?.userId === item.author.userId"
                   size="small" :disabled="busy" @click="removeComment(item.id)">撤回</el-button>
      </div>
      <div class="paging">
        <el-button :disabled="post.comments.page === 1" @click="load(post.comments.page - 1)">上一页</el-button>
        <el-button :disabled="!post.comments.hasNext" @click="load(post.comments.page + 1)">下一页</el-button>
      </div>
    </section>
  </template>
</template>
