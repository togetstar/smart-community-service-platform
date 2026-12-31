<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { IconBook, IconPlus, IconMessage, IconNotification, IconApps, IconThunderbolt,
  IconFile, IconStar, IconSafe, IconTag, IconUser, IconHeart, IconDown, IconSchedule } from '@arco-design/web-vue/es/icon'
import { useSession } from './stores/session'
import { forum, type Board } from './api/forum'
import { comingSoon } from './comingSoon'
import { permissions } from './modules/governance/api'
import AccountDialog from './modules/account/AccountDialog.vue'
const dialog = ref<'login' | 'policy' | 'profile'>()
const logoutError = ref(false)
const canManage = ref(false)

const route = useRoute()
const router = useRouter()
const session = useSession()
watch(() => session.user?.userId, async id => {
  canManage.value = false
  if (!id) return
  const codes = await permissions().catch(() => [])
  if (session.user?.userId === id) canManage.value = codes.length > 0
})
function expired() {
  if (!session.user) return
  session.clear()
  dialog.value = 'login'
  void router.replace('/')
}
async function logout() {
  logoutError.value = false
  try {
    await session.logout()
    dialog.value = undefined
    await router.replace('/')
  } catch { logoutError.value = true }
}
const boards = ref<Board[]>([])
const boardError = ref(false)
const q = ref('')
const selected = computed(() => {
  if (route.path === '/' && route.query.board) return 'board-' + route.query.board
  if (route.meta.errand && route.path !== '/me/errands') return '/errands'
  return route.path
})
watch(() => route.fullPath, () => { q.value = String(route.query.q || '') }, { immediate: true })

function search() {
  router.push({ path: '/', query: { board: route.query.board, q: q.value.trim() || undefined } })
}
async function loadBoards() {
  try {
    boards.value = (await forum.boards()).items
    boardError.value = false
  } catch { boardError.value = true }
}
onMounted(() => {
  window.addEventListener('boards-changed', loadBoards)
  window.addEventListener('session-expired', expired)
  void session.refresh().catch(() => {})
  void loadBoards()
})
onUnmounted(() => window.removeEventListener('boards-changed', loadBoards))
onUnmounted(() => window.removeEventListener('session-expired', expired))
</script>

<template>
  <a-layout>
    <AccountDialog v-if="dialog" :initial="dialog" :key="dialog" @close="dialog = undefined" />
    <a-alert v-if="logoutError" type="error" closable @close="logoutError = false">退出失败，请重试</a-alert>
    <a-layout-header class="top">
      <div class="wrap bar">
        <RouterLink class="brand" to="/"><icon-book />校园社区</RouterLink>
        <form class="search" @submit.prevent="search">
          <a-input v-model="q" allow-clear :max-length="100" placeholder="搜索标题或正文" @clear="q = ''; search()">
            <template #suffix><a-button type="text" html-type="submit" size="small">搜索</a-button></template>
          </a-input>
        </form>
        <a-button type="primary" @click="router.push('/posts/new')"><template #icon><icon-plus /></template>发帖</a-button>
        <a-button type="text" aria-label="私信" @click="comingSoon('私信')"><template #icon><icon-message /></template><span class="wide">私信</span></a-button>
        <a-button type="text" aria-label="通知" @click="router.push('/me/notifications')"><template #icon><icon-notification /></template><span class="wide">通知</span></a-button>
        <a-dropdown v-if="session.user" trigger="click" position="br">
          <a-button type="text" class="account" aria-label="个人菜单">
            <a-avatar :size="28">{{ session.user.nickname.slice(0, 1) }}</a-avatar>
            <span class="wide">{{ session.user.nickname }}</span><icon-down />
          </a-button>
          <template #content>
            <a-doption @click="dialog = 'profile'">个人资料</a-doption>
            <a-doption @click="router.push('/me/posts')">我的帖子</a-doption>
            <a-doption @click="router.push('/me/favorites')">我的收藏</a-doption>
            <a-doption v-if="canManage" @click="router.push('/admin/governance')">管理中心</a-doption>
            <a-doption @click="logout">退出登录</a-doption>
          </template>
        </a-dropdown>
        <a-button v-else @click="dialog = 'login'"><template #icon><icon-user /></template>登录</a-button>
      </div>
    </a-layout-header>
    <a-layout-content class="wrap columns" :class="{ full: route.path !== '/' }">
      <nav>
        <a-menu :selected-keys="[selected]">
          <a-menu-item key="/" @click="router.push('/')"><icon-apps />帖子广场</a-menu-item>
          <a-menu-item key="/errands"><RouterLink to="/errands" class="nav-link"><icon-thunderbolt />跑腿大厅</RouterLink></a-menu-item>
          <a-menu-item-group title="话题板块">
            <a-menu-item v-if="boardError" key="retry" @click="loadBoards">重新加载板块</a-menu-item>
            <a-menu-item v-for="board in boards" :key="'board-' + board.id" role="button" tabindex="0"
              @click="router.push({ path: '/', query: { board: board.id, q: route.query.q } })"
              @keydown.enter.prevent="($event.currentTarget as HTMLElement).click()">
              <icon-tag />{{ board.name }}
            </a-menu-item>
          </a-menu-item-group>
          <a-menu-item-group title="我的社区">
            <a-menu-item key="/me/posts" @click="router.push('/me/posts')"><icon-file />我的帖子</a-menu-item>
            <a-menu-item key="/me/favorites" @click="router.push('/me/favorites')"><icon-star />我的收藏</a-menu-item>
            <a-menu-item key="/me/errands"><RouterLink to="/me/errands" class="nav-link"><icon-schedule />我的任务</RouterLink></a-menu-item>
            <a-menu-item key="/me/reports" @click="router.push('/me/reports')"><icon-safe />我的举报</a-menu-item>
            <a-menu-item v-if="canManage" key="/admin/governance" @click="router.push('/admin/governance')">社区管理</a-menu-item>
            <a-menu-item key="/me/pet"><RouterLink to="/me/pet" class="nav-link"><icon-heart />我的宠物</RouterLink></a-menu-item>
          </a-menu-item-group>
        </a-menu>
      </nav>
      <main>
        <RouterView v-slot="{ Component }">
          <component :is="Component" :key="[route.path, session.user?.userId].join('/')" v-bind="route.path === '/' ? { boards } : {}" />
        </RouterView>
      </main>
      <aside v-if="route.path === '/'">
        <a-card class="pet" :bordered="false">
          <a-avatar :size="44"><icon-heart /></a-avatar>
          <h2>我的宠物</h2>
          <p>每日签到，陪伴校园伙伴成长。</p>
          <a-button long @click="router.push('/me/pet')">签到与成长</a-button>
        </a-card>
        <a-card :bordered="false">
          <h2><icon-thunderbolt /> 校园跑腿</h2>
          <p>发布需求，或帮同学完成任务。</p>
          <a-button long @click="router.push('/errands')">进入跑腿大厅</a-button>
        </a-card>
        <div class="links">
          <a-button type="text" @click="dialog = 'policy'">社区规则</a-button>
          <a-button type="text" @click="dialog = 'policy'">隐私说明</a-button>
        </div>
      </aside>
    </a-layout-content>
  </a-layout>
</template>
