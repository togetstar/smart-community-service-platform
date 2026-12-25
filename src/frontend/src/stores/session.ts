import { defineStore } from 'pinia'
import { ref } from 'vue'
import { request, ApiError } from '../api/forum'

export const useSession = defineStore('session', () => {
  const user = ref<{ userId: string; nickname: string; isAdmin?: boolean } | null>(null)
  const checked = ref(false)
  async function refresh() {
    try {
      user.value = await request<{ userId: string; nickname: string; isAdmin?: boolean }>('/me/profile')
    } catch (error) {
      user.value = null
      if (!(error instanceof ApiError) || ![401, 404].includes(error.status)) throw error
    } finally {
      checked.value = true
    }
  }
  return { user, checked, refresh }
})
