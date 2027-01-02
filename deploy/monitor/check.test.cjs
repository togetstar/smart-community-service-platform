const test = require('node:test')
const assert = require('node:assert/strict')
const { createServer } = require('node:http')
const { monitor, alertIssue } = require('./check.cjs')

test('共享环境回归：空列表和访客 401 正常，规则和资料缺失时仅创建一条告警', async t => {
  const responses = {
    '/api/boards': [200, { items: [] }],
    '/api/posts?page=1&pageSize=1': [200, { items: [], hasNext: false }],
    '/api/community-policy': [404, {}],
    '/api/me/profile': [404, {}],
  }
  const server = createServer((req, res) => {
    const [code, body] = responses[req.url] || [500, {}]
    res.writeHead(code, { 'Content-Type': 'application/json' })
    res.end(JSON.stringify(body))
  })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  t.after(() => server.close())
  const base = 'http://127.0.0.1:' + server.address().port + '/api'
  const calls = []
  const open = []
  const api = {
    paginate: async () => open,
    rest: { issues: {
      create: async input => { open.push({ ...input, number: 42 }); calls.push('create') },
      createComment: async input => calls.push('comment ' + input.issue_number),
      update: async input => calls.push(input.state),
    } },
  }
  const result = await monitor(base, 1)
  assert.deepEqual(result.failed, ['/community-policy', '/me/profile'])
  const notify = data => alertIssue(api, {}, data, 'run')
  await notify(result)
  await notify(result)
  await notify({ failed: [], healthy: false })
  assert.deepEqual(calls, ['create'])
  responses['/api/community-policy'] = [200, { publicationRules: 'a', reportingInstructions: 'b', profileUseNotice: 'c' }]
  responses['/api/me/profile'] = [401, { code: 'AUTH_REQUIRED' }]
  const recovered = await monitor(base, 1)
  assert.equal(recovered.healthy, true)
  await notify(recovered)
  assert.deepEqual(calls, ['create', 'comment 42', 'closed'])
})

test('识别 HTML、重定向、缺字段和访客信息泄露，报告不包含响应正文', async t => {
  t.mock.method(global, 'fetch', async (url, options) => {
    assert.equal(options.redirect, 'manual')
    if (url.endsWith('/boards')) return new Response('<html>secret</html>')
    if (url.includes('/posts')) return Response.redirect('https://example.org')
    return Response.json({ name: 'secret' })
  })
  const result = await monitor('http://localhost/api/', 1)
  assert.equal(result.failed.length, 4)
  assert.doesNotMatch(result.report, /secret/)
})
