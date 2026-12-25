import { expect, test } from '@playwright/test'

test('M8 访客只能看到登录提示', async ({ page }) => {
  await page.goto('/')
  await page.getByRole('button', { name: '签到与成长' }).click()
  await expect(page.getByRole('heading', { name: '登录后查看你的宠物' })).toBeVisible()
  await expect(page.getByRole('button', { name: '每日签到' })).toHaveCount(0)
})

test('M8 首次进入、签到丢响应和刷新', async ({ context, page, baseURL }) => {
  // token3 只由 ForumBrowserFixture 在隔离的 H2 数据库中提供。
  await context.addCookies([{ name: 'community_session', value: 'token3', url: baseURL! }])
  await page.goto('/')
  await page.getByRole('link', { name: '我的宠物' }).click()
  await expect(page.getByTestId('growth')).toHaveText('0')
  await expect(page.getByText('幼年阶段')).toBeVisible()
  let posts = 0
  await page.route('**/api/me/pet/check-ins', async route => {
    posts++
    const result = await route.fetch({ maxRetries: 0 })
    expect(result.status()).toBe(201)
    await route.abort('failed')
  })
  await page.getByRole('button', { name: '每日签到' }).click()
  await expect(page.getByRole('button', { name: '今日已签到' })).toBeDisabled()
  await expect(page.getByTestId('growth')).toHaveText('5')
  await page.reload()
  await expect(page.getByTestId('growth')).toHaveText('5')
  await expect(page.getByRole('button', { name: '今日已签到' })).toBeDisabled()
  expect(posts).toBe(1)
})
