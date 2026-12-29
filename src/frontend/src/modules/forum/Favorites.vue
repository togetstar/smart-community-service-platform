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
  <a-card :bordered="false">
    <template #title><h1>我的收藏</h1></template>
    <a-alert v-if="error" type="error">{{ error }}</a-alert>
    <a-skeleton v-else-if="loading" animation><a-skeleton-line :rows="5" /></a-skeleton>
    <a-empty v-else-if="!items.length" description="暂无收藏" />
    <a-list v-else :bordered="false">
      <a-list-item v-for="item in items" :key="item.postId" class="post-row">
        <template v-if="item.available && item.post">
          <div class="meta">
            <span>{{ item.post.author.displayName }}</span>
            <a-tag color="arcoblue">{{ item.post.board.name }}</a-tag>
          </div>
          <RouterLink class="post-title" :to="'/posts/' + item.postId">{{ item.post.title }}</RouterLink>
        </template>
        <span v-else class="muted">原帖已失效</span>
        <template #actions><a-button size="small" @click="remove(item.postId)">取消收藏</a-button></template>
      </a-list-item>
    </a-list>
    <div v-if="page > 1 || hasNext" class="paging">
      <a-button :disabled="page === 1 || loading" @click="load(page - 1)">上一页</a-button>
      第 {{ page }} 页
      <a-button :disabled="!hasNext || loading" @click="load(page + 1)">下一页</a-button>
    </div>
  </a-card>
</template>
