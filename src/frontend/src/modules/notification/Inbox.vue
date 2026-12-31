<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { ApiError, request } from '../../api/request'
import type { Page } from '../../api/forum'

type Item = { id: string; title: string; summary: string; createdAt: string; isRead: boolean; readAt: string | null }
type Target = { targetType: string; targetId: string }
const router = useRouter()
const base = '/me/notifications'
const page = ref(1)
const items = ref<Item[]>([])
const hasNext = ref(false)
const loading = ref(false)
const pending = ref('')
const error = ref('')
const unavailable = ref(new Set<string>())

async function load(number: number) {
  loading.value = true
  error.value = ''
  try {
    const data = await request<Page<Item>>(base + '?page=' + number)
    page.value = data.page
    items.value = data.items
    hasNext.value = data.hasNext
    unavailable.value.clear()
  } catch (e) {
    items.value = []
    hasNext.value = false
    error.value = (e as Error).message
  } finally { loading.value = false }
}

async function act(item: Item, open: boolean) {
  if (pending.value) return
  pending.value = item.id
  try {
    const url = base + '/' + item.id
    if (!open) {
      const receipt = await request<Pick<Item, 'isRead' | 'readAt'>>(url + '/read', { method: 'POST' })
      item.isRead = receipt.isRead
      item.readAt = receipt.readAt
      return
    }
    const target = await request<Target>(url + '/target')
    const key = encodeURIComponent(target.targetId)
    const paths: Record<string, string> = {
      POST: '/posts/' + key, ERRAND: '/errands/' + key,
      REPORT: '/me/reports/' + key, RESTRICTION: '/me/restrictions',
      CONTACT_REQUEST: '/me/contact-requests?requestId=' + key,
    }
    const path = paths[target.targetType]
    if (!path || !router.resolve(path).matched.length) {
      Message.warning('目标页面暂未开放')
      return
    }
    await router.push(path)
  } catch (e) {
    if (e instanceof ApiError && e.code === 'TARGET_UNAVAILABLE') unavailable.value.add(item.id)
    else if (e instanceof ApiError && [401, 404].includes(e.status)) await load(page.value)
    else Message.error((e as Error).message)
  } finally { pending.value = '' }
}
onMounted(() => load(1))
</script>

<template>
  <a-card :bordered="false">
    <template #title><h1>我的通知</h1></template>
    <template #extra><a-button size="small" :disabled="loading || !!pending" @click="load(1)">刷新</a-button></template>
    <a-alert v-if="error" type="error">{{ error }}</a-alert>
    <a-skeleton v-else-if="loading" animation><a-skeleton-line :rows="5" /></a-skeleton>
    <a-empty v-else-if="!items.length" description="暂无通知" />
    <article v-for="item in items" v-else :key="item.id">
      <header>
        <a-tag :color="item.isRead ? 'gray' : 'arcoblue'">{{ item.isRead ? '已读' : '未读' }}</a-tag>
        <strong>{{ item.title }}</strong>
        <time :datetime="item.createdAt">{{ new Date(item.createdAt).toLocaleString() }}</time>
      </header>
      <p>{{ item.summary }}</p>
      <a-space wrap>
        <span v-if="unavailable.has(item.id)" class="muted">目标已失效或不可访问</span>
        <a-button v-else size="small" :disabled="!!pending" @click="act(item,true)">查看详情</a-button>
        <a-button v-if="!item.isRead" type="text" size="small" :disabled="!!pending" @click="act(item,false)">标记已读</a-button>
      </a-space>
    </article>
    <div v-if="!loading && !error && (page > 1 || hasNext)" class="paging">
      <a-button :disabled="page === 1 || !!pending" @click="load(page-1)">上一页</a-button>
      <span>第 {{ page }} 页</span>
      <a-button :disabled="!hasNext || !!pending" @click="load(page+1)">下一页</a-button>
    </div>
  </a-card>
</template>

<style scoped>
article { border-top: 1px solid var(--color-border-2); padding: 20px 0 }
header { display: flex; align-items: center; gap: 10px; flex-wrap: wrap }
time { margin-left: auto; font-size: 12px; color: var(--color-text-3) }
p { color: var(--color-text-2); line-height: 1.6 }
</style>
