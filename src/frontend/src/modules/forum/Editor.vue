<script setup lang="ts">
import { onMounted, ref, reactive, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { forum, errorText, type Board, type PublishInput } from '../../api/forum'
import { useSession } from '../../stores/session'
import { draftStorageKey, prepareSubmission, readDraft, type Draft } from './draft'

const router = useRouter()
const route = useRoute()
const session = useSession()
const editId = typeof route.params.id === 'string' ? route.params.id : null
const form = reactive<PublishInput>({ boardId: '', title: '', body: '', isAnonymous: false })
const boards = ref<Board[]>([])
const busy = ref(false)
const loading = ref(true)
const allowed = ref(false)
const error = ref('')
let draft: Draft | null = null
let owner: string | null = null

onMounted(async () => {
  try {
    await session.refresh()
    if (!session.user) { error.value = '请登录后再发布或编辑帖子'; return }
    owner = session.user.userId
    boards.value = (await forum.boards()).items
    if (editId) {
      const post = await forum.detail(editId)
      if (!post.viewer?.isAuthor) { error.value = '帖子不可编辑'; return }
      Object.assign(form, { boardId: post.board.id, title: post.title, body: post.body,
        isAnonymous: post.author.kind === 'ANONYMOUS' })
      if (!boards.value.some(board => board.id === post.board.id)) {
        boards.value.unshift({ ...post.board, sortOrder: 0 })
      }
    } else {
      const state = readDraft(sessionStorage, owner)
      if (state) {
        draft = state.submission
        Object.assign(form, state.input)
      }
    }
    allowed.value = true
  } catch (cause) { error.value = errorText(cause) }
  finally { loading.value = false }
})

watch(form, () => {
  if (!owner || !allowed.value || editId || busy.value) return
  sessionStorage.setItem(draftStorageKey(owner), JSON.stringify({ input: { ...form }, submission: draft }))
}, { deep: true })

async function save() {
  if (busy.value || !allowed.value || !owner) return
  error.value = ''
  busy.value = true
  try {
    await session.refresh()
    if (session.user?.userId !== owner) { allowed.value = false; error.value = '登录状态已变化，请重新打开编辑页面'; return }
    if (editId) {
      await forum.edit(editId, { boardId: form.boardId, title: form.title, body: form.body })
      await router.push('/posts/' + editId)
    } else {
      draft = prepareSubmission(form, draft, () => crypto.randomUUID())
      sessionStorage.setItem(draftStorageKey(owner), JSON.stringify({ input: { ...form }, submission: draft }))
      const result = await forum.publish(draft.input, draft.key)
      sessionStorage.removeItem(draftStorageKey(owner))
      await router.push('/posts/' + result.postId)
    }
  } catch (cause) { error.value = errorText(cause) + (editId ? '' : '。草稿已保留。') }
  finally { busy.value = false }
}
</script>

<template>
  <RouterLink :to="editId ? '/me/posts' : '/'" class="back">← 返回</RouterLink>
  <section class="panel detail editor">
    <h1>{{ editId ? '编辑帖子' : '发布帖子' }}</h1>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="loading" class="muted">加载中…</p>
    <form v-if="allowed" class="editor-form" @submit.prevent="save">
      <label for="post-board">话题板块</label>
      <el-select id="post-board" v-model="form.boardId" placeholder="选择板块" :disabled="busy">
        <el-option v-for="board in boards" :key="board.id" :label="board.name" :value="board.id" />
      </el-select>
      <label for="post-title">标题</label>
      <el-input id="post-title" v-model="form.title" maxlength="120" show-word-limit :disabled="busy" />
      <label for="post-body">正文</label>
      <el-input id="post-body" v-model="form.body" type="textarea" :rows="9" maxlength="10000" show-word-limit :disabled="busy" />
      <el-checkbox v-if="!editId" v-model="form.isAnonymous" :disabled="busy">匿名发布</el-checkbox>
      <el-button type="primary" native-type="submit"
                 :disabled="busy || !form.boardId || !form.title.trim() || !form.body.trim()">
        {{ busy ? '保存中…' : editId ? '保存修改' : '发布帖子' }}
      </el-button>
    </form>
  </section>
</template>
