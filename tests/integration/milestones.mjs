import assert from 'node:assert/strict'
import fs from 'node:fs'
import { client } from './client.mjs'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
const { pid } = JSON.parse(fs.readFileSync('.local/baseline.json'))
const users = JSON.parse(fs.readFileSync('.local/accounts.json'))
const [pm, dev, assistant, guest] = await Promise.all(
  [0, 1, 6, users.length - 2].map(async (i) => {
    const c = client()
    await c.login(users[i].username, users[i].password)
    return c
  })
)
const root = '/projects/' + pid,
  board = root + '/milestones'
const revision = async () => (await pm.call(root + '/me')).settings.permission_revision
const member = (await pm.call(root + '/people')).find((x) => x.user_id === String(users[6].id))
const visitor = (await pm.call(root + '/people')).find((x) => x.user_id === String(users.at(-2).id))
const set = async (roles, target = member) =>
  pm.call(root + '/members/' + target.member_id + '/roles', { roles, revision: await revision() }, 'PUT')
const restrict = async (enabled) => pm.call(root + '/role-restriction', { enabled, revision: await revision() }, 'PUT')
const was = (await pm.call(root + '/me')).restricted
await restrict(true)
await set(['ASSISTANT'])
try {
  await set(['GUEST'], visitor)
  const help = await assistant.call(root + '/help-scope')
  assert(help.can.curateMilestones && !help.can.manageSprints && !help.can.pm && !help.reviews)
  assert(!help.menus.includes('requirements'))
  assert(!(await dev.call(root + '/help-scope')).can.curateMilestones)
  await guest.call(board, undefined, 'GET', 403)
  const sprint = await pm.call('/sprints', {
    name: '里程碑 ' + Date.now(),
    goal: '提前交付',
    startDate: Date.now() - 86400000,
    endDate: Date.now() + 604800000,
    project: { id: pid }
  })
  const end = '/sprints/' + sprint.id + '/close'
  const { today, nodes } = await assistant.call(board)
  const plan = nodes.find((n) => n.id === sprint.id).plan_day
  assert(plan > today)
  const e = await assistant.call(root + '/events', {
    name: '项目签约',
    plannedDate: today,
    eventType: 'SIGNING',
    sprintId: sprint.id
  })
  const preview = root + '/sprints/' + sprint.id + '/deletion-blockers'
  await assistant.call(preview, undefined, 'GET', 403)
  assert((await pm.call(preview)).some(x => x.kind === 'EVENT' && x.id === e.id))
  const node = board + '/event/' + e.id
  function image(
    revision = 0,
    bytes = Buffer.from(
      'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=',
      'base64'
    )
  ) {
    const data = new FormData()
    data.append('summary', '签约现场')
    data.append('demoUrl', 'https://example.org/demo')
    data.append('revision', String(revision))
    data.append('images', new Blob([bytes], { type: 'image/png' }), 'test.png')
    return data
  }
  await dev.call(node, image(), 'POST', 403)
  await assistant.call(node, image(0, 'not an image'), 'POST', 422)
  await assistant.call(node, image())
  await pm.call(node, image(), 'POST', 409)
  const story = (await dev.call(board)).stories.find((s) => s.event_id === e.id)
  assert.equal(story.summary, '签约现场')
  const photo = board + '/photos/' + story.photo_ids
  const res = await fetch(process.env.DELIVERY_HOST + photo, { headers: { cookie: dev.cookie() } })
  assert.equal(res.headers.get('content-type'), 'image/png')
  assert((await res.arrayBuffer()).byteLength > 0)
  await guest.call(photo, undefined, 'GET', 403)
  const edit = (revision, hidden) =>
    new URLSearchParams({ revision, hidden, keep: story.photo_ids, summary: story.summary })
  await assistant.call(node, edit(1, true))
  assert(!(await dev.call(board)).nodes.some((n) => n.id === e.id))
  assert(!(await dev.call(board)).stories.some((s) => s.event_id === e.id))
  await dev.call(photo, undefined, 'GET', 422)
  assert((await pm.call(board)).nodes.some((n) => n.id === e.id))
  await pm.call(node, edit(2, false))
  assert.equal((await dev.call(board)).stories.find((s) => s.event_id === e.id).photo_ids, story.photo_ids)
  const form = image()
  form.append(
    'event',
    new Blob([JSON.stringify({ name: '图文新事件', plannedDate: today, actualDate: today, eventType: 'MEETING' })], {
      type: 'application/json'
    })
  )
  const created = await assistant.call(board + '/event/0', form)
  assert((await dev.call(board)).stories.some((s) => s.event_id === created.id))
  form.set(
    'event',
    new Blob([JSON.stringify({ name: '更新事件', plannedDate: today, clearActual: true, eventType: 'REVIEW' })], {
      type: 'application/json'
    })
  )
  const createdPath = board + '/event/' + created.id
  await assistant.call(createdPath, form, 'POST', 409)
  assert.equal((await dev.call(board)).nodes.find((n) => n.id === created.id).name, '图文新事件')
  form.set('revision', '1')
  await assistant.call(createdPath, form)
  assert.equal((await dev.call(board)).nodes.find((n) => n.id === created.id).actual_day, null)
  const document = new FormData()
  document.append('revision', '2')
  document.append(
    'event',
    new Blob(
      [
        JSON.stringify({
          name: '会议资料',
          eventType: 'REVIEW',
          notes: '结论与跟进',
          plannedDate: today,
          sprintId: sprint.id
        })
      ],
      { type: 'application/json' }
    )
  )
  document.append('files', new Blob(['会议记录']), '会议纪要.md')
  await dev.call(createdPath, document, 'POST', 403)
  await assistant.call(createdPath, document)
  const published = await dev.call(board)
  const doc = published.attachments.find((f) => f.event_id === created.id)
  assert.equal(doc.name, '会议纪要.md')
  assert.equal(published.nodes.find((n) => n.id === created.id).notes, '结论与跟进')
  assert.equal(
    (await pm.call(root + '/timeline?sprintId=' + sprint.id)).events.find((n) => n.id === created.id).sprint_id,
    sprint.id
  )
  const path = board + '/attachments/' + doc.id
  assert.equal(await dev.call(path), '会议记录')
  await guest.call(path, undefined, 'GET', 403)
  const change = (revision, hidden, keepFiles) => new URLSearchParams({ revision, hidden, keepFiles })
  await pm.call(createdPath, change(3, true, doc.id))
  await dev.call(path, undefined, 'GET', 422)
  assert(!(await dev.call(board)).attachments.some((f) => f.id === doc.id))
  await pm.call(createdPath, change(4, false, doc.id))
  await pm.call(node, change(3, false, doc.id), 'POST', 422)
  document.set('revision', '5')
  document.set('files', new Blob(['not a pdf']), 'invalid.pdf')
  await pm.call(createdPath, document, 'POST', 422)
  assert.equal(await dev.call(path), '会议记录')
  await pm.call(createdPath, change(5, false, ''))
  await dev.call(path, undefined, 'GET', 422)
  const dates = image()
  dates.append('plan', new Blob([JSON.stringify({ start: today, end: plan })], { type: 'application/json' }))
  await assistant.call(board + '/sprint/' + sprint.id, dates, 'POST', 403)
  await pm.call(board + '/sprint/' + sprint.id, dates)
  assert.equal((await dev.call(board)).nodes.find((n) => n.id === sprint.id).start_day, today)
  await assistant.call(root + '/events/' + e.id, undefined, 'DELETE', 403)
  await assistant.call(root + '/events/' + e.id + '/done', {})
  const past = await assistant.call(root + '/events', {
    name: '补录会议',
    plannedDate: '2020-01-01',
    eventType: 'MEETING',
    actualDate: '2020-01-02'
  })
  assert.equal((await dev.call(board)).nodes.find((n) => n.id === past.id).actual_day, '2020-01-02')
  await assistant.call(
    root + '/events',
    { name: '无效日期', plannedDate: today, actualDate: '2099-01-01' },
    'POST',
    422
  )
  await restrict(false)
  await assistant.call(end, {}, 'POST', 403)
  await dev.call(node, image(1), 'POST', 403)
  await pm.call(end, {})
  await pm.call(end, {}, 'POST', 409)
  await pm.call(preview, undefined, 'GET', 422)
  await pm.call(board + '/sprint/' + sprint.id, image(1))
  const result = await dev.call(board)
  const closed = result.nodes.find((n) => n.id === sprint.id)
  assert.equal(closed.plan_day, plan)
  assert.equal(closed.actual_day, today)
  assert.equal(result.nodes.find((n) => n.id === e.id).actual_day, today)
  console.log('项目助理、帮助范围、提前结束、事件和图片权限、冲突保护 OK')
} finally {
  await set(member.roles.split(','))
  await set(visitor.roles.split(','), visitor)
  await restrict(was)
}
