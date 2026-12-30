<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError, errorText, forum, type Detail } from '../../api/forum'
import { useSession } from '../../stores/session'

import { comingSoon } from '../../comingSoon'
import ReportButton from '../governance/ReportButton.vue'
import { IconThumbUp, IconStar, IconLeft } from '@arco-design/web-vue/es/icon'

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
  error.value = ''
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
  void mutate(() => forum.deleteComment(commentId))
}
async function removePost() {
  busy.value = true
  try { await forum.remove(id); await router.push('/me/posts') }
  catch (cause) { error.value = errorText(cause) }
  finally { busy.value = false }
}
onMounted(() => load())
</script>

<template>
  <RouterLink to="/" class="back"><icon-left /> 返回帖子广场</RouterLink>
  <a-alert v-if="error" type="error">{{ error }}</a-alert>
  <a-skeleton v-if="loading && !post" animation><a-skeleton-line :rows="5" /></a-skeleton>
  <a-card v-else-if="!post" :bordered="false"><a-empty description="帖子不存在或不可访问" /></a-card>
  <template v-if="post">
    <a-card class="detail" :bordered="false">
      <a-tag color="arcoblue">{{ post.board.name }}</a-tag>
      <h1>{{ post.title }}</h1>
      <div class="meta">
        <span>{{ post.author.displayName }}</span>
        <time>{{ new Date(post.publishedAt).toLocaleString() }}</time>
        <a-button v-if="post.author.kind === 'NAMED' && !post.viewer?.isAuthor" type="text" size="small" @click="comingSoon('私信')">申请私信</a-button>
      </div>
      <div class="post-body">{{ post.body }}</div>
      <div class="actions">
        <a-button :disabled="!post.viewer || busy" :type="post.viewer?.liked ? 'primary' : 'secondary'" @click="toggleLike">
          <template #icon><icon-thumb-up /></template>{{ post.viewer?.liked ? '已点赞' : '点赞' }} {{ post.likeCount }}
        </a-button>
        <a-button :disabled="!post.viewer || busy" @click="toggleFavorite">
          <template #icon><icon-star /></template>{{ post.viewer?.favorited ? '取消收藏' : '收藏' }}
        </a-button>
        <template v-if="post.viewer?.isAuthor">
          <RouterLink :to="'/posts/' + id + '/edit'">编辑</RouterLink>
          <a-button :disabled="busy" @click="mutate(() => forum.commentSetting(id, !post!.commentsEnabled))">
            {{ post.commentsEnabled ? '关闭评论' : '开启评论' }}
          </a-button>
          <a-popconfirm content="确认删除这篇帖子？" @ok="removePost">
            <a-button status="danger" :disabled="busy">删除帖子</a-button>
          </a-popconfirm>
        </template>
        <ReportButton v-else-if="post.viewer" type="POST" :id="post.id" />
      </div>
      <p v-if="!post.viewer" class="muted">登录后可以点赞、收藏和评论。</p>
    </a-card>
    <a-card :bordered="false">
      <template #title><h2>评论（{{ post.commentCount }}）</h2></template>
      <form v-if="post.viewer && post.commentsEnabled" @submit.prevent="submitComment">
        <a-textarea v-model="comment" :auto-size="{ minRows: 3, maxRows: 10 }" :max-length="2000"
          :disabled="busy" show-word-limit placeholder="写下你的评论" />
        <a-button type="primary" html-type="submit" :disabled="busy || !comment.trim()">发表评论</a-button>
      </form>
      <p v-else-if="!post.commentsEnabled" class="muted">帖主已关闭评论，历史评论仍可查看。</p>
      <a-empty v-if="!post.comments.items.length" description="暂无评论" />
      <a-comment v-for="item in post.comments.items" :key="item.id" :author="item.author.displayName"
        :datetime="new Date(item.createdAt).toLocaleString()">
        <template #avatar><a-avatar>{{ item.author.displayName.slice(0, 1) }}</a-avatar></template>
        <template #content><div class="comment-body">{{ item.body }}</div></template>
        <template #actions>
          <a-popconfirm v-if="item.author.kind === 'NAMED' && session.user?.userId === item.author.userId"
            content="确认撤回这条评论？" @ok="removeComment(item.id)">
            <a-button type="text" size="small" :disabled="busy">撤回</a-button>
          </a-popconfirm>
          <ReportButton v-else-if="post.viewer" type="COMMENT" :id="item.id" />
        </template>
      </a-comment>
      <div v-if="post.comments.page > 1 || post.comments.hasNext" class="paging">
        <a-button :disabled="loading || post.comments.page === 1" @click="load(post.comments.page - 1)">上一页</a-button>
        <a-button :disabled="loading || !post.comments.hasNext" @click="load(post.comments.page + 1)">下一页</a-button>
      </div>
    </a-card>
  </template>
</template>
