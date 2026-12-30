import { test, expect } from '@playwright/test'

test('M7：两名学生发布、接单、交付并确认，交接内容仅按需显示', async ({ browser }) => {
  const publisher = await browser.newContext()
  const runner = await browser.newContext()
  try {
    for (const [index, context] of [publisher, runner].entries()) {
      await context.addCookies([{ name: 'community_session', value: 'token' + (index + 1), url: 'http://127.0.0.1:5173' }])
    }
    const a = await publisher.newPage(), b = await runner.newPage()
    await a.goto('/')
    await a.getByRole('button', { name: '进入跑腿大厅' }).click()
    await a.getByRole('button', { name: '发布任务' }).click()
    await a.getByLabel('任务概要').fill('代取预约书')
    await a.getByLabel('公开内容').fill('从图书馆取书')
    await a.getByLabel(/报酬/).fill('5.00')
    await a.getByLabel(/接单截止时间/).fill('2099-05-01T14:30')
    await a.getByLabel(/私密交接/).fill('测试交接编号 412')
    await a.getByRole('button', { name: '发布任务' }).click()
    await expect(a.getByRole('heading', { name: '代取预约书' })).toBeVisible()
    await b.goto(a.url())
    await expect(b.getByRole('button', { name: '接下任务' })).toBeVisible()
    await expect(b.getByText('测试交接编号 412')).toHaveCount(0)
    await b.getByRole('button', { name: '接下任务' }).click()
    await b.getByRole('button', { name: '查看私密交接' }).click()
    await expect(b.getByText('测试交接编号 412')).toBeVisible()
    await b.getByRole('button', { name: '提交完成' }).click()
    await expect(b.getByText('待确认', { exact: true })).toBeVisible()
    await a.getByRole('button', { name: '刷新进度' }).click()
    await a.getByRole('button', { name: '确认完成', exact: true }).click()
    await expect(a.getByText('已完成', { exact: true })).toBeVisible()
  } finally { await publisher.close(); await runner.close() }
})

test('M7：从首页进入跑腿大厅、筛选报酬并切换到我的任务', async ({ page }) => {
  await page.goto('/')
  await page.getByRole('button', { name: '进入跑腿大厅' }).click()
  await expect(page).toHaveURL(/\/errands$/)
  await page.getByLabel('最低报酬').fill('10')
  await page.getByLabel('最高报酬').fill('5')
  await page.getByRole('button', { name: '筛选' }).click()
  await expect(page.getByText('最低报酬不能高于最高报酬')).toBeVisible()
  await page.getByRole('button', { name: '发布任务' }).click()
  await expect(page.getByLabel('接单截止时间（北京时间）')).toHaveAttribute('type', 'datetime-local')
  await page.locator('nav').getByText('我的任务', { exact: true }).click()
  await expect(page).toHaveURL(/\/me\/errands$/)
  await expect(page.getByRole('button', { name: '我发布的' })).toHaveAttribute('aria-pressed', 'true')
})
