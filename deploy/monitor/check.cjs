const { performance } = require('node:perf_hooks')

const checks = [
  ['/boards', 200, data => Array.isArray(data.items) && data.items.every(b => b?.id && b.name)],
  ['/posts?page=1&pageSize=1', 200, data => Array.isArray(data.items) &&
    typeof data.hasNext === 'boolean' && data.items.every(p => p?.id && p.title)],
  ['/community-policy', 200, data => ['publicationRules', 'reportingInstructions', 'profileUseNotice']
    .every(key => typeof data[key] === 'string' && data[key].trim())],
  ['/me/profile', 401, data => data.code === 'AUTH_REQUIRED'],
]

async function probe(base, [path, expected, valid]) {
  const start = performance.now()
  let status = '连接失败'
  let ok = false
  try {
    const response = await fetch(base + path, {
      redirect: 'manual', signal: AbortSignal.timeout(8000), headers: { Accept: 'application/json' },
    })
    status = String(response.status)
    if (response.status === expected && response.headers.get('content-type')?.includes('application/json')) {
      const data = await response.json()
      ok = Boolean(data && valid(data))
      if (!ok) status += ' 字段异常'
    } else {
      await response.body?.cancel()
      if (response.status === expected) status += ' 格式异常'
    }
  } catch (error) {
    if (error.name === 'TimeoutError') status = '超时'
    else if (error instanceof SyntaxError) status += ' JSON 无效'
  }
  return { path, expected, status, ok, ms: Math.round(performance.now() - start) }
}

async function monitor(base, retryDelay = 30000) {
  const url = new URL(base)
  if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || url.search || url.hash)
    throw Error('请配置不含凭据和查询参数的 API 根地址')
  const root = url.href.replace(/\/$/, '')
  const run = () => Promise.all(checks.map(check => probe(root, check)))
  const first = await run()
  const retry = first.some(row => !row.ok) ? await new Promise(resolve => setTimeout(resolve, retryDelay)).then(run) : []
  const failed = first.filter((row, i) => !row.ok && !retry[i].ok).map(row => row.path)
  const rows = first.map(({path, expected, status, ms}, i) =>
    '| ' + [path, expected, status, ms, retry[i]?.status ?? '—', retry[i]?.ms ?? '—'].join(' | ') + ' |')
  const report = ['| API | 预期 | 首次 | ms | 复查 | ms |', '|---|---|---|---|---|---|', ...rows].join('\n')
  return { failed, report, healthy: [...first, ...retry].every(row => row.ok) }
}

async function alertIssue(api, repo, result, evidence) {
  const title = '[可用性监控] 校园社区 API 异常'
  const marker = '<!-- community-availability-v1 -->'
  const issues = await api.paginate(api.rest.issues.listForRepo, { ...repo, state: 'open', creator: 'github-actions[bot]', per_page: 100 })
  const issue = issues.find(i => !i.pull_request && i.body?.startsWith(marker))
  if (result.failed.length && !issue) {
    await api.rest.issues.create({ ...repo, title, body: [marker, '连续两次异常：' + result.failed.join('、'), result.report, evidence].join('\n\n') })
  } else if (issue && result.healthy) {
    await api.rest.issues.createComment({ ...repo, issue_number: issue.number, body: '全部接口恢复。\n\n' + result.report + '\n\n' + evidence })
    await api.rest.issues.update({ ...repo, issue_number: issue.number, state: 'closed' })
  }
}

module.exports = { monitor, alertIssue }
