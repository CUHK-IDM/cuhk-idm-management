// V3 前端公共模块：接口、当前身份、成员、下拉选项、实时刷新、显示常量。
import { reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { useRoute } from 'vue-router'
import ReconnectingWebSocket from 'reconnecting-websocket'
import emitter from 'tiny-emitter/instance'
import { get as g, post as p, put as u, del as d, resetHttpSession } from '@/api/http'

// ---------- 接口 ----------
export const api = {
  get: (url, params) => g('/api' + url, { params }).then((r) => r.data),
  post: (url, body) => p('/api' + url, body ?? {}).then((r) => r.data),
  put: (url, body) => u('/api' + url, body ?? {}).then((r) => r.data),
  del: (url, params) => d('/api' + url, { params }).then((r) => r.data)
}

// ---------- 当前项目与身份 ----------
export const projectId = () => useRoute().params.projectId
const meCache = reactive({})
let generation = 0
const identityRequests = new Map()
export function resetProjectSession() {
  resetHttpSession()
  generation++
  identityRequests.clear()
  for (const cache of [meCache, peopleCache, optionCache])
    for (const key of Object.keys(cache)) delete cache[key]
  for (const [id, socket] of Object.entries(sockets)) {
    clearInterval(socket.ping)
    socket.ws.close()
    delete sockets[id]
  }
}
export function enterProjectIdentity(p) {
  delete meCache[p]
  return loadMe(p, true)
}
export async function loadMe(p, force = false) {
  if (!p) return null
  if (!force && identityRequests.has(p)) return identityRequests.get(p)
  if (!force && meCache[p]) return meCache[p]
  const session = generation
  const request = g('/api/projects/' + p + '/me', { timeout: 10000 })
    .then(({ data }) => {
      if (session !== generation) return null
      if (identityRequests.get(p) !== request) return identityRequests.get(p) || meCache[p] || null
      meCache[p] = data
      return data
    })
    .finally(() => {
      if (identityRequests.get(p) === request) identityRequests.delete(p)
    })
  identityRequests.set(p, request)
  return request
}
export function useMe() {
  const route = useRoute()
  const me = computed(() => meCache[route.params.projectId] || { can: {}, menus: [], roles: [] })
  onMounted(() => loadMe(route.params.projectId).catch(() => {}))
  return me
}

const peopleCache = reactive({})
export async function loadPeople(p, force = false) {
  if (!peopleCache[p] || force) {
    const session = generation
    const rows = await api.get('/projects/' + p + '/people')
    if (session !== generation) return []
    peopleCache[p] = rows.map((x) => ({
      ...x,
      roles: x.roles ? x.roles.split(',') : [],
      team_ids: x.team_ids ? String(x.team_ids).split(',') : [],
      lead_teams: x.lead_teams ? String(x.lead_teams).split(',') : []
    }))
  }
  return peopleCache[p]
}
export function usePeople() {
  const route = useRoute()
  const list = computed(() => peopleCache[route.params.projectId] || [])
  onMounted(() => loadPeople(route.params.projectId))
  return list
}

const optionCache = reactive({})
export async function loadOptions(p, force = true) {
  if (!optionCache[p] || force) {
    const session = generation
    const options = await api.get('/projects/' + p + '/options')
    if (session !== generation) return {}
    optionCache[p] = options
  }
  return optionCache[p]
}

// ---------- 实时刷新：任何成员的修改在提交后推送 ----------
export const bus = {
  on: (...a) => emitter.on(...a),
  off: (...a) => emitter.off(...a),
  emit: (...a) => emitter.emit(...a)
}
const sockets = {}
function socketOf(p) {
  if (sockets[p]) return sockets[p]
  const base = import.meta.env.VITE_WEBSOCKET_URL || '/ws'
  const url = /^wss?:/.test(base) ? base : (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + base
  const ws = new ReconnectingWebSocket(url + '/' + p + '/0')
  const connectingAt = Date.now()
  let reconnecting = false
  ws.addEventListener('close', () => { reconnecting = true })
  ws.addEventListener('message', (e) => {
    if (sockets[p]?.ws !== ws) return
    try {
      const m = JSON.parse(e.data)
      if (m.eventType !== 'DELIVERY') return
      // 正常首连的 READY 是握手确认。迟到的握手和掉线重连仍需补拉离线期间的变更。
      if (m.kind === 'READY' && !reconnecting && Date.now() - connectingAt < 1500) return
      if (m.kind === 'PERMISSION') {
        loadMe(p, true)
        loadPeople(p, true)
      }
      emitter.emit('v3:remote', m)
    } catch {
      /* 非业务消息 */
    }
  })
  const ping = setInterval(() => ws.readyState === 1 && ws.send(JSON.stringify({ type: 'PING' })), 30000)
  sockets[p] = { ws, ping, users: 0 }
  return sockets[p]
}
/** 页面数据刷新：其他成员修改（推送）或本人在抽屉里操作后都会调用 reload。 */
export function useLive(reload) {
  const route = useRoute()
  const p = route.params.projectId
  let timer
  const handler = () => {
    clearTimeout(timer)
    timer = setTimeout(reload, 250)
  }
  onMounted(() => {
    const s = socketOf(p)
    s.users++
    emitter.on('v3:remote', handler)
    emitter.on('v3:changed', handler)
  })
  onBeforeUnmount(() => {
    clearTimeout(timer)
    emitter.off('v3:remote', handler)
    emitter.off('v3:changed', handler)
    const s = sockets[p]
    if (s && --s.users <= 0) {
      clearInterval(s.ping)
      s.ws.close()
      delete sockets[p]
    }
  })
}
export const changed = () => emitter.emit('v3:changed')

// ---------- 显示常量（见 display.js） ----------
export * from './display.js'
