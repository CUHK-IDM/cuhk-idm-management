import assert from 'node:assert/strict'
import { randomBytes } from 'node:crypto'
import { spawnSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { client } from '../integration/client.mjs'

// INTEGRATION_TESTS=fixtures/mall BROWSER_TEST=0 bash scripts/test-fresh.sh
const env = process.env
const db = env.SPRING_DATASOURCE_URL?.match(/^jdbc:mysql:\/\/127\.0\.0\.1:13306\/(delivery_test_\d+)\?/u)?.[1]
assert(env.DELIVERY_FIXTURE === 'isolated' && db && env.DELIVERY_HOST === 'http://127.0.0.1:18090')
const runtime = env.LOCAL_RUNTIME_DIR || new URL('../../.local', import.meta.url).pathname
const mysql = (input) => spawnSync('mysql', [`--defaults-file=${runtime}/mysql.cnf`, '--default-character-set=utf8mb4', '-BN', db], { input, encoding: 'utf8' })
const data = readFileSync(new URL('../../demo/mall/mall.sql', import.meta.url))
const first = mysql(data)
assert.equal(first.status, 0, first.stderr)
const second = mysql(data)
assert.notEqual(second.status, 0)
assert.match(second.stderr, /mall_requires_fresh_demo_db/)
assert.equal(mysql(`SELECT (SELECT COUNT(*) FROM user WHERE password IS NULL),
  (SELECT COUNT(*) FROM issue_case), (SELECT COUNT(*) FROM issue_test_round),
  (SELECT COUNT(*) FROM issue_case_result r JOIN issue_case c ON c.id=r.case_id
   JOIN issue_test_round t ON t.id=r.round_id AND t.issue_id=c.issue_id),
  (SELECT COUNT(*) FROM release_issue ri JOIN project_release p ON p.id=ri.release_id
   JOIN issue i ON i.id=ri.issue_id AND i.project_id=p.project_id)`).stdout.trim(), '10\t24\t11\t20\t7')

const c = client()
const initial = env.BOOTSTRAP_PASSWORD
await c.login('deliveryadmin', initial)
const password = randomBytes(16).toString('hex')
await c.call('/users/my/pwd', { oldPassword: initial, newPassword: password }, 'PUT')
const admin = client()
await admin.login('deliveryadmin', password)
const root = '/projects/1584393067295756288'
assert.equal((await admin.call(root)).code, 'MALL')
assert.equal((await admin.call(root + '/teams')).teams.length, 3)
assert.equal((await admin.call(root + '/requirements')).length, 8)
assert.equal((await admin.call(root + '/tasks')).tasks.length, 15)
const temporary = randomBytes(16).toString('hex')
await admin.call('/users/1584393068184948736/pwd', { newPassword: temporary }, 'PUT')
const pm = client()
await pm.login('zhangsan', temporary)
await pm.call('/users/my/pwd', { oldPassword: temporary, newPassword: randomBytes(16).toString('hex') }, 'PUT')
console.log('MALL 快照导入、重复导入拦截、关联记录、管理员访问与演示成员改密通过')
