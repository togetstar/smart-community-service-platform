<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { request } from '../../api/request'
import type { Page } from '../../api/forum'
import { labels, permissions, reasons, tabs, write } from './api'

type Row = {
  id: string; status: string; reason: string; createdAt: string
  target?: { type: string; id: string; summary: string; available: boolean }
  detail?: string; conclusion?: string; reporterId?: string
  name: string; sortOrder: number; nickname: string; userId: string
  action: string; operatorId: string; targetType: string; targetId: string
  restrictionId: string; type: string; endAt?: string; startAt: string
}
const admin = useRoute().path.startsWith('/admin/')
const reportId = useRoute().params.reportId
const onlyRestrictions = useRoute().path === '/me/restrictions'
const available = ref<typeof tabs>([])
const path = ref(admin ? '' : '/me/reports')
const rows = ref<Row[]>([])
const current = ref<Row[]>([])
const account = ref<Row>()
const search = ref('')
const status = ref(admin ? 'PENDING' : '')
const page = ref(1)
const next = ref(false)
const error = ref('')
const busy = ref(false)
const dialog = ref('')
const selected = ref<Row>()
const reason = ref('')
const action = ref('NONE')
const conclusion = ref('')
const type = ref('POST')
const until = ref('')
const name = ref('')
const sort = ref(0)
const date = (s: string) => new Date(s).toLocaleString()
let revision = 0

function fail(e: unknown) {
  error.value = (e as Error).message
  rows.value = []
  if ([401,403].includes((e as { status: number }).status)) {
    available.value = []
    current.value = []
    account.value = undefined
    dialog.value = ''
  }
}

async function load(number = 1) {
  const token = ++revision
  rows.value = []
  next.value = false
  error.value = ''
  busy.value = true
  try {
    const params = new URLSearchParams({ page: String(number) })
    if (path.value.endsWith('/reports') && status.value) params.set('status', status.value)
    if (path.value === '/admin/users' && search.value.trim()) params.set('q', search.value.trim())
    const data = await request<Page<Row>>(path.value + '?' + params)
    if (token !== revision) return
    rows.value = data.items
    page.value = number
    next.value = data.hasNext
  } catch (e) { if (token === revision) fail(e) }
  finally { if (token === revision) busy.value = false }
}

function navigate(url: string, user?: Row) {
  path.value = url
  account.value = user
  void load()
}
onMounted(async () => {
  try {
    if (admin) {
      available.value = await permissions()
      if (!available.value.length) throw new Error('当前账号没有社区管理权限')
      path.value = available.value[0].path
    } else {
      if (reportId) {
        rows.value = [await request<Row>('/me/reports/' + encodeURIComponent(String(reportId)))]
        return
      }
      current.value = (await request<{ items: Row[] }>('/me/restrictions/current')).items
      if (onlyRestrictions) return
    }
    await load()
  } catch (e) { fail(e) }
})

function open(title: string, row?: Row) {
  dialog.value = title
  selected.value = row
  reason.value = conclusion.value = until.value = ''
  action.value = 'NONE'
  name.value = row?.name ?? ''
  sort.value = row?.sortOrder ?? 0
  type.value = 'POST'
}

async function save() {
  const row = selected.value
  const url = path.value
  const why = reason.value.trim()
  try {
    if (!why) throw new Error('请填写操作理由')
    if (url.endsWith('/reports')) {
      await write(url + '/' + row!.id + '/handle', { action: action.value, conclusion: conclusion.value, reason: why })
    } else if (url.endsWith('/boards')) {
      if (dialog.value === '停用板块') await write(url + '/' + row!.id + '/disable', { reason: why })
      else await write(url + (row ? '/' + row.id : ''), { name: name.value, sortOrder: sort.value, reason: why }, row ? 'PATCH' : 'POST')
      window.dispatchEvent(new Event('boards-changed'))
    } else if (row) {
      await write(url + '/' + row.restrictionId + '/revoke', { reason: why })
    } else {
      await write(url, { type: type.value, reason: why, endAt: until.value ? new Date(until.value).toISOString() : undefined })
    }
    Message.success('操作已保存')
    dialog.value = ''
    await load(page.value)
    return true
  } catch (e) {
    Message.error((e as Error).message)
    if ([401,403].includes((e as { status: number }).status)) fail(e)
    return false
  }
}
</script>

<template>
  <a-card class="governance">
    <h2>{{ admin ? '社区管理' : onlyRestrictions ? '当前账号限制' : '我的举报' }}</h2>
    <div v-for="item in current" :key="item.id" class="notice">
      {{ item.type === 'POST' ? '发帖' : '评论' }}受限 · {{ item.reason }} · {{ item.endAt ? date(item.endAt) + ' 到期' : '长期有效' }}
    </div>
    <a-space wrap>
      <a-button v-for="tab in available" :key="tab.path" :type="path.startsWith(tab.path) ? 'primary' : 'secondary'"
        @click="navigate(tab.path)">{{ tab.title }}</a-button>
    </a-space>
    <div class="tools">
      <RouterLink v-if="onlyRestrictions" to="/me/notifications">返回通知</RouterLink>
      <RouterLink v-else-if="reportId" to="/me/reports">查看全部举报</RouterLink>
      <a-select v-else-if="path.endsWith('/reports')" v-model="status" style="width:150px" aria-label="处理状态" @change="load()">
        <a-option v-if="!admin" value="">全部状态</a-option>
        <a-option v-for="key in ['PENDING','UPHELD','REJECTED']" :key="key" :value="key">{{ labels[key] }}</a-option>
      </a-select>
      <a-input-search v-if="path === '/admin/users'" v-model="search" placeholder="按昵称查找" search-button @search="load()" />
      <a-button v-if="path === '/admin/boards'" @click="open('新增板块')">新增板块</a-button>
      <template v-if="account">
        <strong>{{ account.nickname }} · 限制历史</strong>
        <a-button @click="open('设置限制')">设置限制</a-button>
      </template>
    </div>
    <a-alert v-if="error" type="error">{{ error }}</a-alert>
    <a-spin v-else-if="busy" />
    <a-empty v-else-if="onlyRestrictions && !current.length" description="当前没有生效中的限制" />
    <a-empty v-else-if="!onlyRestrictions && !rows.length" description="暂无记录" />
    <article v-for="row in rows" :key="row.id || row.userId || row.restrictionId">
      <template v-if="row.target">
        <a-tag>{{ labels[row.status] }}</a-tag>
        <strong>{{ labels[row.target.type] }} #{{ row.target.id }} · {{ reasons[row.reason] }}</strong>
        <p>{{ row.target.available ? row.target.summary : '内容已不可见' }}</p>
        <p v-if="row.detail">补充说明：{{ row.detail }}</p>
        <p v-if="row.conclusion">处理结论：{{ row.conclusion }}（{{ labels[row.action] }}）</p>
        <small>举报 #{{ row.id }} · {{ date(row.createdAt) }}</small>
        <a-button v-if="admin && row.status === 'PENDING'" @click="open('处理举报',row)">处理举报</a-button>
      </template>
      <template v-else-if="row.userId">
        <strong>{{ row.nickname }} · #{{ row.userId }}</strong>
        <a-button @click="navigate('/admin/users/' + row.userId + '/restrictions',row)">管理限制</a-button>
      </template>
      <template v-else-if="row.restrictionId">
        <strong>{{ labels[row.type] }} · {{ labels[row.status] }}</strong>
        <p>{{ row.reason }}</p>
        <small>{{ date(row.startAt) }} 至 {{ row.endAt ? date(row.endAt) : '长期' }}</small>
        <a-button v-if="row.status === 'ACTIVE'" @click="open('解除限制',row)">解除限制</a-button>
      </template>
      <template v-else-if="row.name">
        <strong>{{ row.name }} · 排序 {{ row.sortOrder }}</strong>
        <a-tag>{{ labels[row.status] }}</a-tag>
        <a-button @click="open('修改板块',row)">修改</a-button>
        <a-button v-if="row.status === 'ACTIVE'" status="danger" @click="open('停用板块',row)">停用</a-button>
      </template>
      <template v-else>
        <strong>{{ row.action }} · {{ row.targetType }} #{{ row.targetId }}</strong>
        <p>{{ row.reason }}</p>
        <small>操作人 #{{ row.operatorId }} · {{ date(row.createdAt) }}</small>
      </template>
    </article>
    <div v-if="!error && (page > 1 || next)" class="tools">
      <a-button :disabled="page === 1 || busy" @click="load(page-1)">上一页</a-button>
      {{ page }}
      <a-button :disabled="!next || busy" @click="load(page+1)">下一页</a-button>
    </div>
    <a-modal :visible="!!dialog" :title="dialog" :on-before-ok="save" @cancel="dialog = ''" ok-text="确认提交">
      <a-space direction="vertical" fill>
        <template v-if="dialog === '处理举报'">
          <a-select v-model="action" aria-label="处置方式">
            <a-option v-for="key in ['NONE','VIOLATION_CONFIRMED','CONTENT_REMOVED']" :key="key" :value="key">{{ labels[key] }}</a-option>
          </a-select>
          <a-input v-model="conclusion" placeholder="给举报人的处理结论" :max-length="500" />
        </template>
        <template v-if="dialog === '设置限制'">
          <a-select v-model="type" aria-label="限制范围"><a-option value="POST">禁止发帖</a-option><a-option value="COMMENT">禁止评论</a-option></a-select>
          <label>到期时间（留空为永久） <input v-model="until" type="datetime-local"></label>
        </template>
        <template v-if="dialog === '新增板块' || dialog === '修改板块'">
          <a-input v-model="name" placeholder="板块名称" :max-length="120" />
          <a-input-number v-model="sort" :precision="0" placeholder="排序" />
        </template>
        <p v-if="dialog === '停用板块'">停用「{{ selected?.name }}」后将禁止新发帖，保留历史帖子。</p>
        <a-textarea v-model="reason" placeholder="操作理由（必填）" :max-length="500" show-word-limit />
      </a-space>
    </a-modal>
  </a-card>
</template>

<style scoped>
.governance { min-width: 0; overflow-wrap: anywhere }
article { border-top: 1px solid var(--color-border-2); padding: 18px 0; line-height: 1.7 }
article strong, article button { margin: 4px 10px }
small { color: var(--color-text-3) }
.tools { display:flex; gap:12px; flex-wrap:wrap; align-items:center; margin:16px 0 }
.notice { background: var(--color-warning-light-1); padding: 12px; margin-bottom: 12px }
</style>
