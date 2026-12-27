<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { request } from '../../api/request'
import { useSession } from '../../stores/session'
import { labels, money, cents, dateText, message, type Task, type Page } from './errand'
import './errand.css'

const route = useRoute(), session = useSession()
const scope = ref(route.path === '/me/errands' ? 'publisher' : '')
const status = ref(''), low = ref(''), high = ref('')
const result = ref<Page<Task>>(), error = ref(''), busy = ref(false)
let serial = 0
async function load(page = 1) {
  const current = ++serial
  error.value = ''
  busy.value = true
  result.value = undefined
  try {
    const params = new URLSearchParams({ page: String(page), pageSize: '12' })
    if (scope.value) params.set('role', scope.value)
    else {
      if (status.value) params.set('status', status.value)
      if (low.value) params.set('minRewardCents', String(cents(low.value, true)))
      if (high.value) params.set('maxRewardCents', String(cents(high.value, true)))
      if (low.value && high.value && cents(low.value, true) > cents(high.value, true)) throw Error('最低报酬不能高于最高报酬')
    }
    const data = await request<Page<Task>>((scope.value ? '/me/errands?' : '/errands?') + params)
    if (current === serial) result.value = data
  } catch (e) { if (current === serial) error.value = message(e) }
  finally { if (current === serial) busy.value = false }
}
watch([scope, () => session.user?.userId], () => load(), { immediate: true })
</script>

<template>
  <section class="errands">
    <a-card :bordered="false">
      <div class="section-heading">
        <div><h1>校园跑腿</h1><span class="muted">报酬线下结算 · 截止时间仅限制接单</span></div>
        <div class="actions"><RouterLink to="/admin/errand-disputes">纠纷管理</RouterLink>
          <a-button type="primary" @click="$router.push('/errands/new')">发布任务</a-button></div>
      </div>
      <div class="actions tabs">
        <a-button :type="scope === key ? 'primary' : 'text'" v-for="(title, key) in { '': '任务大厅', publisher: '我发布的', acceptor: '我接的' }" :key="key"
          :aria-pressed="scope === key" @click="scope = key">{{ title }}</a-button>
      </div>
      <form class="actions filters" @submit.prevent="load()">
        <template v-if="!scope">
          <a-select v-model="status" aria-label="任务状态">
            <a-option value="">可接任务</a-option>
            <a-option v-for="(title,key) in labels" :key="key" :value="key">{{ title }}</a-option>
          </a-select>
          <a-input v-model.trim="low" placeholder="最低报酬（元）" :input-attrs="{ inputmode: 'decimal', 'aria-label': '最低报酬' }" />
          <a-input v-model.trim="high" placeholder="最高报酬（元）" :input-attrs="{ inputmode: 'decimal', 'aria-label': '最高报酬' }" />
        </template>
        <a-button type="primary" html-type="submit" :disabled="busy">{{ scope ? '刷新' : '筛选' }}</a-button>
      </form>
    </a-card>
    <a-alert type="error" v-if="error" role="alert">{{ error }}</a-alert>
    <p v-else-if="busy" class="empty">正在加载…</p>
    <template v-if="result">
      <div class="task-grid">
        <RouterLink v-for="item in result.items" :key="item.id" :to="'/errands/' + item.id" class="task-card">
          <a-card hoverable :bordered="false">
            <div class="split"><a-tag color="arcoblue">{{ labels[item.status] }}</a-tag><strong>{{ money(item.rewardCents) }}</strong></div>
            <h2>{{ item.summary }}</h2>
            <span class="muted">接单截止 {{ dateText(item.deadlineAt) }}</span>
          </a-card>
        </RouterLink>
      </div>
      <a-empty v-if="!result.items.length" description="暂无符合条件的任务" />
      <div class="paging" v-if="result.hasNext || result.page > 1">
        <a-button :disabled="result.page === 1" @click="load(result.page - 1)">上一页</a-button>
        第 {{ result.page }} 页
        <a-button :disabled="!result.hasNext" @click="load(result.page + 1)">下一页</a-button>
      </div>
    </template>
  </section>
</template>
