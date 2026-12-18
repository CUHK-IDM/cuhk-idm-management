import assert from 'node:assert/strict'
export function client(base = process.env.DELIVERY_HOST || 'http://127.0.0.1:18080') {
  const cookies = new Map()
  const cookie = () => [...cookies].map(([k, v]) => k + '=' + v).join('; ')
  async function call(path, body, method, expected) {
    let form = body instanceof URLSearchParams,
      multi = body instanceof FormData
    const res = await fetch(base + path, {
      method: method || (body === undefined ? 'GET' : 'POST'),
      headers: {
        cookie: cookie(),
        'X-XSRF-TOKEN': cookies.get('XSRF-TOKEN') || '',
        ...(!form && !multi ? { 'content-type': 'application/json' } : {})
      },
      body: form || multi ? body : JSON.stringify(body)
    })
    for (const c of res.headers.getSetCookie()) {
      const [k, ...a] = c.split(';')[0].split('=')
      cookies.set(k, a.join('='))
    }
    const str = await res.text()
    if (expected ? res.status !== expected : !res.ok) throw Error(path + ' ' + res.status + ' ' + str.slice(0, 250))
    if (!str) return
    try {
      return JSON.parse(str)
    } catch {
      return str
    }
  }
  async function login(username, password) {
    await call('/csrf')
    const { user } = await call('/login', new URLSearchParams({ username, password }))
    assert(user, 'login failed for ' + username)
    await call('/csrf')
    return user
  }
  return { call, login, cookie }
}
