// Node.js 24. The CLI accepts the token via stdin only; no token in arguments or logs.
import { randomUUID } from 'node:crypto'
import { readFile } from 'node:fs/promises'
import { pathToFileURL } from 'node:url'

const sites = {
  local: 'http://127.0.0.1:18081/api/developer/v1',
  production: 'https://management.cuhkidm.com/api/developer/v1'
}
export async function designExample({ base, token, projectId, code, content, changeNote }) {
  if (!Object.values(sites).includes(base) && base !== 'http://127.0.0.1:18090/developer/v1')
    throw Error('未知服务地址')
  if (!/^\d+$/.test(projectId) || typeof projectId !== 'string' || !/^[A-Z]{3,6}-R?[1-9]\d*$/.test(code))
    throw Error('请使用字符串项目 ID 和完整需求编号')
  if (!token || /\s/.test(token)) throw Error('缺少个人令牌或格式错误')
  async function call(path, data, key) {
    const res = await fetch(base + path, {
      method: data ? 'PUT' : 'GET',
      redirect: 'error',
      signal: AbortSignal.timeout(20000),
      headers: {
        Authorization: 'Bearer ' + token,
        ...(data ? { 'Content-Type': 'application/json', 'Idempotency-Key': key } : {})
      },
      body: data ? JSON.stringify(data) : undefined
    })
    const result = await res.json()
    if (!res.ok) {
      const failure = result.errors?.[0]?.code
      const reason = failure === 'TOKEN_EXPIRED' ? '请到个人设置重新生成令牌' : failure || '请检查接口版本'
      throw Error(res.status + ' ' + reason)
    }
    return result
  }
  const me = await call('/me')
  const project = me.projects.find(x => x.projectId === projectId && x.projectCode === code.split('-')[0])
  if (!project || !me.scopes.includes('requirements:read')) throw Error('项目、编号或读取权限不匹配')
  const root = '/projects/' + projectId
  const path = root + '/requirements/' + encodeURIComponent(code)
  const req = await call(path + '?view=design')
  if (req.projectId !== projectId) throw Error('项目不匹配')
  if (content === undefined) return { userId: me.userId, projectId, code: req.code, revision: req.revision, status: req.status, actions: req.actions }
  if (!req.actions.includes('saveDraft') || !me.scopes.includes('design:write')) throw Error('当前账号或状态不允许保存')
  if (req.draft) throw Error('已有草稿，示例不会覆盖')
  if (!content.trim() || (req.nextDesignVersion > 1 && !changeNote?.trim())) throw Error('请提供正文，第二版起需填写修改说明')
  const key = randomUUID()
  console.error('请求编号 ' + key + '，写入结果未知时查询 GET ' + base + root + '/receipts/' + key)
  const saved = await call(path + '/design/draft', { revision: req.revision, content, changeNote }, key)
  const receipt = await call(root + '/receipts/' + key)
  if (receipt.result !== 'DRAFT_SAVED' || saved.requestId !== receipt.requestId || receipt.projectId !== projectId)
    throw Error('请核对写入回执，勿重复提交')
  return receipt
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    const [site, projectId, code, file, changeNote] = process.argv.slice(2)
    if (!Object.hasOwn(sites, site) || !code || process.stdin.isTTY) throw Error('请按开发者手册用安全输入管道提供令牌')
    let value = ''
    for await (const chunk of process.stdin) value += chunk
    const content = file ? await readFile(file, 'utf8') : undefined
    console.log(await designExample({ base: sites[site], projectId, code, token: value.trim(), content, changeNote }))
  } catch (error) {
    console.error(error.message)
    process.exitCode = 1
  }
}
