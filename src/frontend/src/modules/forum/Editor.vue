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
  <a-card :bordered="false" class="editor">
    <template #title><h1>{{ editId ? '编辑帖子' : '发布帖子' }}</h1></template>
    <template #extra><RouterLink :to="editId ? '/posts/' + editId : '/'">返回</RouterLink></template>
    <a-alert v-if="error" type="error">{{ error }}</a-alert>
    <a-skeleton v-if="loading" animation><a-skeleton-line :rows="5" /></a-skeleton>
    <a-form v-if="allowed" :model="form" layout="vertical" :disabled="busy" @submit-success="save">
      <a-form-item field="boardId" label="话题板块">
        <a-select v-model="form.boardId" placeholder="选择板块">
          <a-option v-for="board in boards" :key="board.id" :value="board.id">{{ board.name }}</a-option>
        </a-select>
      </a-form-item>
      <a-form-item field="title" label="标题">
        <a-input :input-attrs="{ id: 'post-title' }" v-model="form.title" :max-length="120" show-word-limit placeholder="用一句话概括主题" />
      </a-form-item>
      <a-form-item field="body" label="正文">
        <a-textarea :textarea-attrs="{ id: 'post-body' }" v-model="form.body" :auto-size="{ minRows: 9, maxRows: 22 }"
          :max-length="10000" show-word-limit placeholder="分享你的想法或问题…" />
      </a-form-item>
      <div class="actions">
        <a-checkbox v-if="!editId" v-model="form.isAnonymous">匿名发布</a-checkbox>
        <a-button type="primary" html-type="submit" :loading="busy"
          :disabled="busy || !form.boardId || !form.title.trim() || !form.body.trim()">
          {{ editId ? '保存修改' : '发布帖子' }}
        </a-button>
      </div>
    </a-form>
  </a-card>
</template>
