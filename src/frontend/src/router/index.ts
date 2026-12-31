import { createRouter, createWebHistory } from 'vue-router'
import Feed from '../modules/forum/Feed.vue'

export default createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: Feed },
    { path: '/me/notifications', component: () => import('../modules/notification/Inbox.vue') },
    { path: '/me/restrictions', component: () => import('../modules/governance/Governance.vue') },
    { path: '/me/reports/:reportId', component: () => import('../modules/governance/Governance.vue') },
    { path: '/me/reports', component: () => import('../modules/governance/Governance.vue') },
    { path: '/admin/governance', component: () => import('../modules/governance/Governance.vue') },
    { path: '/errands', meta: { errand: true }, component: () => import('../modules/errand/ErrandHome.vue') },
    { path: '/me/errands', meta: { errand: true }, component: () => import('../modules/errand/ErrandHome.vue') },
    { path: '/errands/new', meta: { errand: true }, component: () => import('../modules/errand/Publish.vue') },
    { path: '/errands/:id', meta: { errand: true }, component: () => import('../modules/errand/TaskDetail.vue') },
    { path: '/disputes/:id', meta: { errand: true }, component: () => import('../modules/errand/Conversation.vue') },
    { path: '/admin/errand-disputes', meta: { errand: true }, component: () => import('../modules/errand/CaseList.vue') },
    { path: '/admin/errand-disputes/:id', meta: { errand: true }, component: () => import('../modules/errand/Conversation.vue') },
    { path: '/posts/new', component: () => import('../modules/forum/Editor.vue') },
    { path: '/posts/:id/edit', component: () => import('../modules/forum/Editor.vue') },
    { path: '/posts/:id', component: () => import('../modules/forum/Detail.vue') },
    { path: '/me/pet', component: () => import('../modules/pet/PetHome.vue') },
    { path: '/me/posts', component: () => import('../modules/forum/PersonalPosts.vue') },
    { path: '/me/favorites', component: () => import('../modules/forum/Favorites.vue') },
  ],
})
