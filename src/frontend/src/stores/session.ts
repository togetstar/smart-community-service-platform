import { defineStore } from 'pinia'
import { ref } from 'vue'
import { request, ApiError } from '../api/request'

type Profile = { userId: string; nickname: string; avatarUrl: string | null; bio: string; updatedAt: string; isAdmin?: boolean }

export const useSession = defineStore('session', () => {
  const user = ref<Profile | null>(null)
  const checked = ref(false)
  let version = 0
  function clear() {
    version++
    user.value = null
    checked.value = true
  }
  async function refresh() {
    const current = ++version
    try {
      const profile = await request<Profile>('/me/profile')
      if (current === version) user.value = profile
    } catch (error) {
      if (current === version) user.value = null
      if (!(error instanceof ApiError) || error.status !== 401) throw error
    } finally {
      if (current === version) checked.value = true
    }
  }
  async function login(email: string, password: string) {
    await request('/auth/login', { method: 'POST', body: JSON.stringify({ email, password }) })
    await refresh()
    if (!user.value) throw new Error('登录状态无法保存，请检查浏览器是否允许 Cookie')
  }
  async function logout() {
    await request('/auth/logout', { method: 'POST' })
    clear()
  }
  return { user, checked, refresh, clear, login, logout }
})
