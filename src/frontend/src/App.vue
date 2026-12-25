<script setup lang="ts">
import { onMounted } from 'vue'
import { useSession } from './stores/session'
const session = useSession()
onMounted(() => { void session.refresh().catch(() => {}) })
</script>

<template>
  <header class="site-header">
    <div class="header-inner">
      <RouterLink class="brand" to="/">校园社区</RouterLink>
      <nav>
        <RouterLink to="/">帖子广场</RouterLink>
        <RouterLink to="/errands">校园跑腿</RouterLink>
        <RouterLink to="/me/posts">我的帖子</RouterLink>
        <RouterLink to="/me/favorites">我的收藏</RouterLink>
        <RouterLink to="/me/pet">我的宠物</RouterLink>
      </nav>
      <span class="session">{{ session.user?.nickname ?? '访客' }}</span>
      <RouterLink class="primary-link" to="/posts/new">发布帖子</RouterLink>
    </div>
  </header>
  <main class="main"><RouterView :key="$route.meta.errand ? [$route.path, session.user?.userId].join('/') : $route.path" /></main>
</template>
