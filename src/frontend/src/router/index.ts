import { createRouter, createWebHistory } from 'vue-router'
import BoardList from '../modules/post/BoardList.vue'

export const router = createRouter({
  history: createWebHistory(),
  routes: [{ path: '/', component: BoardList }],
})
