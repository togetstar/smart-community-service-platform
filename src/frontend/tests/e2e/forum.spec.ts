import { expect, test, type BrowserContext, type Page } from '@playwright/test'

const base = 'http://127.0.0.1:5173'

async function loginFixture(context: BrowserContext, user: number) {
  await context.addCookies([{ name: 'community_session', value: 'token' + user, url: base }])
}

async function compose(page: Page, title: string) {
  await page.goto('/posts/new')
  await page.locator('.editor .arco-select').click()
  await page.locator('.arco-select-option').getByText('问答', { exact: true }).click()
  await page.locator('#post-title').fill(title)
  await page.locator('#post-body').fill('浏览器验收正文')
}

test('T03：首发响应丢失后复用幂等键，然后访客从板块查看帖子', async ({ page, context, browser }) => {
  await loginFixture(context, 1)
  const title = '响应丢失重试的浏览器帖子'
  await compose(page, title)
  const keys: string[] = []
  const statuses: number[] = []
  await page.route('**/api/posts', async route => {
    if (route.request().method() !== 'POST') { await route.continue(); return }
    keys.push(route.request().headers()['idempotency-key'])
    const result = await route.fetch()
    statuses.push(result.status())
    // The actual Spring Boot server has committed the request before the first response is dropped.
    if (keys.length === 1) await route.abort()
    else await route.fulfill({ response: result })
  })
  await page.getByRole('button', {name: '发布帖子', exact: true}).click()
  await expect(page.getByText(/草稿已保留/)).toBeVisible()
  await expect(page.locator('#post-body')).toHaveValue('浏览器验收正文')
  await page.getByRole('button', {name: '发布帖子', exact: true}).click()
  await expect(page.getByRole('heading', {name: title})).toBeVisible()
  expect(statuses).toEqual([201, 200])
  expect(keys[0]).toBe(keys[1])

  const visitor = await browser.newContext({ baseURL: base })
  try {
    const view = await visitor.newPage()
    await view.goto('/')
    await view.getByRole('button', {name: '问答', exact: true}).click()
    await view.getByPlaceholder('搜索标题或正文').fill(title)
    await view.getByRole('button', {name: '搜索', exact: true}).click()
    await expect(view.getByRole('link', {name: title})).toHaveCount(1)
    await view.getByRole('link', {name: title}).click()
    await expect(view.getByText('浏览器验收正文', {exact: true})).toBeVisible()
    await expect(view.getByRole('button', {name: '点赞 0'})).toBeDisabled()
  } finally { await visitor.close() }
})

test('T05–T09：查看详情、点赞收藏、关评、撤回确认及失效收藏', async ({ page, context, browser }) => {
  await loginFixture(context, 1)
  await compose(page, '互动验收帖子')
  await page.getByRole('button', {name: '发布帖子', exact: true}).click()
  await expect(page.getByRole('heading', {name: '互动验收帖子'})).toBeVisible()
  const postUrl = page.url()
  const peer = await browser.newContext({baseURL:base})
  try {
    await loginFixture(peer, 2)
    const view=await peer.newPage()
    await view.goto(postUrl)
    await view.getByRole('button',{name:'点赞 0'}).click()
    await expect(view.getByRole('button',{name:'已点赞 1'})).toBeVisible()
    await view.getByRole('button',{name:'收藏',exact:true}).click()
    await expect(view.getByRole('button',{name:'取消收藏'})).toBeVisible()
    await view.getByPlaceholder('写下你的评论').fill('用户 2 的评论')
    await view.getByRole('button',{name:'发表评论'}).click()
    await expect(view.getByText('用户 2 的评论',{exact:true})).toBeVisible()
    await page.reload()
    await expect(page.getByText('用户 2 的评论',{exact:true})).toBeVisible()
    await page.getByRole('button',{name:'关闭评论'}).click()
    await expect(page.getByRole('button',{name:'开启评论'})).toBeVisible()
    await view.reload()
    await expect(view.getByText(/历史评论仍可查看/)).toBeVisible()
    await view.getByRole('button',{name:'撤回'}).click()
    await view.locator('.arco-popconfirm').getByRole('button', { name: '取消' }).click()
    await expect(view.getByText('用户 2 的评论',{exact:true})).toBeVisible()
    await view.getByRole('button',{name:'撤回'}).click()
    await view.locator('.arco-popconfirm').getByRole('button', { name: '确定' }).click()
    await expect(view.getByText('用户 2 的评论',{exact:true})).toHaveCount(0)
    await page.getByRole('button',{name:'删除帖子',exact:true}).click()
    await page.locator('.arco-popconfirm').getByRole('button', { name: '确定' }).click()
    await expect(page.getByRole('heading',{name:'我的帖子'})).toBeVisible()
    await view.goto(postUrl)
    await expect(view.getByText('帖子不存在或不可访问',{exact:true}).first()).toBeVisible()
    await view.goto('/me/favorites')
    await expect(view.getByText('原帖已失效')).toBeVisible()
    await view.getByRole('button',{name:'取消收藏'}).click()
    await expect(view.getByText('原帖已失效')).toHaveCount(0)
  } finally { await peer.close() }
})

test('T11：桌面浏览器弱网首屏测量（暂定 3 秒目标）', async ({ page }) => {
  await page.setViewportSize({width:1280,height:800})
  const cdp=await page.context().newCDPSession(page)
  await cdp.send('Network.enable')
  await cdp.send('Network.setCacheDisabled',{cacheDisabled:true})
  await cdp.send('Network.emulateNetworkConditions',{
    offline:false,latency:150,downloadThroughput:200000,uploadThroughput:93750,
  })
  const measurements: number[] = []
  for (let run = 0; run < 3; run++) {
    await page.goto('about:blank')
    const start=Date.now()
    await page.goto('/',{waitUntil:'domcontentloaded'})
    await expect(page.locator('.post-title').first()).toBeVisible()
    measurements.push(Date.now()-start)
    const layout=await page.evaluate(()=>({fits:document.documentElement.scrollWidth<=window.innerWidth,
      scrolls:document.documentElement.scrollHeight>window.innerHeight}))
    expect(layout).toEqual({fits:true,scrolls:true})
  }
  console.log('T11 provisional weak-network first-screen milliseconds:',measurements.join(', '))
  expect(Math.max(...measurements)).toBeLessThanOrEqual(3000)
})

test('T01：板块切换后忽略较早请求的迟到响应', async ({ page }) => {
  await page.goto('/')
  await expect(page.locator('.post-title').first()).toBeVisible()
  let release!: () => void
  let captured!: () => void
  const hold = new Promise<void>(resolve => { release = resolve })
  const started = new Promise<void>(resolve => { captured = resolve })
  let finished!: () => void
  const delivered = new Promise<void>(resolve => { finished = resolve })
  await page.route('**/api/posts?*', async route => {
    if (new URL(route.request().url()).searchParams.get('boardId') !== '12') {
      await route.continue(); return
    }
    const response = await route.fetch()
    captured()
    await hold
    await route.fulfill({ response })
    finished()
  })
  try {
    await page.getByRole('button', {name:'问答', exact:true}).click()
    await started
    await page.getByRole('button', {name:'闲聊', exact:true}).click()
    await expect(page.getByText('暂无符合条件的帖子')).toBeVisible()
    release()
    await delivered
    await page.evaluate(() => new Promise<void>(resolve => requestAnimationFrame(() => requestAnimationFrame(() => resolve()))))
    await expect(page.getByRole('heading', {name:'闲聊'})).toBeVisible()
    await expect(page.locator('.post-title')).toHaveCount(0)
  } finally { release() }
})

test('T03：首次请求未到达服务端，原草稿与幂等键重试成功', async ({ page, context }) => {
  await loginFixture(context, 1)
  const title = '请求未送达的浏览器帖子'
  await compose(page, title)
  const keys: string[] = []
  let delivered = 0
  await page.route('**/api/posts', async route => {
    if (route.request().method() !== 'POST') { await route.continue(); return }
    keys.push(route.request().headers()['idempotency-key'])
    if (keys.length === 1) { await route.abort(); return }
    const response = await route.fetch()
    delivered = response.status()
    await route.fulfill({ response })
  })
  await page.getByRole('button',{name:'发布帖子',exact:true}).click()
  await expect(page.getByText(/草稿已保留/)).toBeVisible()
  await expect(page.locator('#post-title')).toHaveValue(title)
  const before = await page.request.get('/api/posts?q='+encodeURIComponent(title))
  expect((await before.json()).items).toHaveLength(0)
  await page.reload()
  await expect(page.locator('#post-title')).toHaveValue(title)
  await page.getByRole('button',{name:'发布帖子',exact:true}).click()
  await expect(page.getByRole('heading',{name:title})).toBeVisible()
  expect(delivered).toBe(201)
  expect(keys).toHaveLength(2)
  expect(keys[0]).toBe(keys[1])
  const after = await page.request.get('/api/posts?q='+encodeURIComponent(title))
  expect((await after.json()).items).toHaveLength(1)
})

test('T02/T05/T10：匿名帖子公开投影、本人编辑及非作者权限', async ({ page, context, browser }) => {
  await loginFixture(context, 1)
  const title = '匿名验收公开帖子'
  await compose(page,title)
  await page.getByText('匿名发布',{exact:true}).click()
  await page.getByRole('button',{name:'发布帖子',exact:true}).click()
  await expect(page.getByRole('heading',{name:title})).toBeVisible()
  const url = page.url()
  const alias = await page.locator('.detail .meta span').first().innerText()
  expect(alias).not.toContain('小甲')
  await expect(page.getByRole('link',{name:'编辑',exact:true})).toBeVisible()
  await page.getByRole('link',{name:'编辑',exact:true}).click()
  await page.locator('#post-title').fill(title+'修改')
  await page.getByRole('button',{name:'保存修改'}).click()
  await expect(page.getByRole('heading',{name:title+'修改'})).toBeVisible()
  const peer = await browser.newContext({baseURL:base})
  try {
    const view = await peer.newPage()
    await view.goto(url)
    await expect(view.getByRole('button',{name:'点赞 0'})).toBeDisabled()
    await expect(view.getByText(alias,{exact:true})).toBeVisible()
    await loginFixture(peer,2)
    await view.reload()
    await expect(view.getByRole('button',{name:'收藏',exact:true})).toBeEnabled()
    await expect(view.getByRole('link',{name:'编辑',exact:true})).toHaveCount(0)
    await view.getByRole('button',{name:'收藏',exact:true}).click()
    await expect(view.getByRole('button',{name:'取消收藏'})).toBeVisible()
    await view.goto('/me/favorites')
    const row=view.locator('.post-row').filter({hasText:title+'修改'})
    await expect(row.getByText(alias,{exact:true})).toBeVisible()
    await expect(row).not.toContainText('小甲')
    await view.goto('/')
    await view.getByPlaceholder('搜索标题或正文').fill(title)
    await view.getByRole('button',{name:'搜索',exact:true}).click()
    await expect(view.locator('.post-row').filter({hasText:title+'修改'}).getByText(alias,{exact:true})).toBeVisible()
    await view.goto(url+'/edit')
    await expect(view.getByText('帖子不可编辑',{exact:true})).toBeVisible()
  } finally { await peer.close() }
})

test('T07b：评论失败提示保留输入，手动重试后只新增一次', async ({ page, context }) => {
  await loginFixture(context, 1)
  await compose(page, '评论失败重试测试帖')
  await page.getByRole('button',{name:'发布帖子',exact:true}).click()
  await expect(page.getByRole('heading',{name:'评论失败重试测试帖'})).toBeVisible()
  await loginFixture(context, 2)
  await page.reload()
  const input=page.getByPlaceholder('写下你的评论')
  await input.fill('保留的评论草稿')
  let attempts=0
  await page.route('**/api/posts/*/comments', async route => {
    if (route.request().method() !== 'POST') { await route.continue(); return }
    attempts++
    if(attempts===1) {
      // The separate database integration tests inject the corresponding transaction failure.
      await route.fulfill({status:503,json:{code:'SERVICE_UNAVAILABLE',message:'评论未保存，请稍后重试'}})
    } else await route.continue()
  })
  await page.getByRole('button',{name:'发表评论'}).click()
  await expect(page.getByText('评论未保存，请稍后重试',{exact:true})).toBeVisible()
  await expect(input).toHaveValue('保留的评论草稿')
  await page.getByRole('button',{name:'发表评论'}).click()
  await expect(page.getByText('保留的评论草稿',{exact:true})).toBeVisible()
  await expect(input).toHaveValue('')
  await expect(page.getByRole('heading',{name:'评论（1）'})).toBeVisible()
  await expect(page.locator('.comment-body')).toHaveCount(1)
})
