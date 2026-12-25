import { ApiError, request } from './request'

export type Pet = {
  id: string
  stage: string
  growthValue: number
  ruleVersion: string
  ruleDescription: string
  dailyGrowth: number
  checkedInToday: boolean
}

export type CheckIn = {
  businessDate: string
  duplicate: boolean
  growthDelta: number
  pet: Pet
}

export async function loadPet(): Promise<Pet> {
  try {
    return await request<Pet>('/me/pet')
  } catch (error) {
    if (!(error instanceof ApiError) || error.status !== 404 || error.code !== 'PET_NOT_FOUND') throw error
    return request<Pet>('/me/pet', { method: 'PUT' })
  }
}

export function checkIn() {
  return request<CheckIn>('/me/pet/check-ins', { method: 'POST' })
}

// 只用于页面过夜时触发刷新，奖励日期由服务端决定。
const shanghai = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
})
export function displayDay(now = new Date()) {
  return shanghai.format(now)
}
