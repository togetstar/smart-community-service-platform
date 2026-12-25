<script setup lang="ts">
import { ref, watch } from 'vue'
import { IconPlus, IconSchedule } from '@arco-design/web-vue/es/icon'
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
  <a-card class="errands" :bordered="false">
    <template #title><h1>{{ scope ? '我的任务' : '跑腿大厅' }}</h1></template>
    <template #extra>
      <div class="actions">
        <RouterLink v-if="session.user?.isAdmin" to="/admin/errand-disputes">纠纷管理</RouterLink>
        <a-button type="primary" @click="$router.push('/errands/new')"><template #icon><icon-plus /></template>发布任务</a-button>
      </div>
    </template>
    <form class="actions filters" @submit.prevent="load()">
      <template v-if="!scope">
        <a-select v-model="status" aria-label="任务状态">
          <a-option value="">可接任务</a-option>
          <a-option v-for="(title, key) in labels" :key="key" :value="key">{{ title }}</a-option>
        </a-select>
        <a-input v-model="low" :input-attrs="{ 'aria-label': '最低报酬', inputmode: 'decimal' }" placeholder="最低报酬（元）" allow-clear />
        <a-input v-model="high" :input-attrs="{ 'aria-label': '最高报酬', inputmode: 'decimal' }" placeholder="最高报酬（元）" allow-clear />
      </template>
      <template v-else>
        <a-button v-for="(title, key) in {publisher: '我发布的', acceptor: '我接的'}" :key="key"
          :type="scope === key ? 'primary' : 'secondary'" :aria-pressed="scope === key" @click="scope = key">{{ title }}</a-button>
      </template>
      <a-button html-type="submit" :loading="busy">{{ scope ? '刷新' : '筛选' }}</a-button>
    </form>
    <p class="muted">报酬线下结算 · 截止时间仅限制接单</p>
    <a-alert v-if="error" type="error">{{ error }}</a-alert>
    <a-skeleton v-else-if="busy" animation><a-skeleton-line :rows="5" /></a-skeleton>
    <template v-if="result">
      <a-empty v-if="!result.items.length" description="暂无符合条件的任务" />
      <a-list v-else :bordered="false">
        <a-list-item v-for="item in result.items" :key="item.id">
          <RouterLink :to="'/errands/' + item.id" class="split task-row">
            <div class="summary">
              <div class="meta">
                <a-tag :color="item.status === 'OPEN' ? 'green' : 'arcoblue'">{{ labels[item.status] }}</a-tag>
                <span><icon-schedule /> 接单截止 {{ dateText(item.deadlineAt) }}</span>
              </div>
              <span class="post-title">{{ item.summary }}</span>
            </div>
            <strong>{{ money(item.rewardCents) }}</strong>
          </RouterLink>
        </a-list-item>
      </a-list>
      <div class="paging" v-if="result.hasNext || result.page > 1">
        <a-button :disabled="result.page === 1" @click="load(result.page - 1)">上一页</a-button>
        第 {{ result.page }} 页
        <a-button :disabled="!result.hasNext" @click="load(result.page + 1)">下一页</a-button>
      </div>
    </template>
  </a-card>
</template>
