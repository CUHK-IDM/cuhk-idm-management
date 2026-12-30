import { get, post, put, del } from './http'
// 登录页和退出页可能同时挂载。先等退出完成，复用正在刷新的 CSRF 令牌。
let leaving, refreshing, preparedToken
const browserToken = () => document.cookie.split('; ').find(cookie => cookie.startsWith('XSRF-TOKEN='))
function csrf() {
  refreshing ??= get('/api/csrf', { timeout: 8000 }).finally(() => { refreshing = null })
  return refreshing
}
export const userApi = {
  register: (user) => post('/api/users/register', user),
  search: (filter) => get('/api/users', { params: filter }),
  findProjectMates: (filter) => get('/api/users/mates', { params: filter }),
  getUserInfo: (id) => get(`/api/users/${id}`),
  updateBasics: (userInfo) => put(`/api/users/my/basics`, userInfo),
  updateAvatar: (file) => put('/api/users/my/avatar', file),
  deleteAvatar: () => del('/api/users/my/avatar'),
  updatePreference: (preference) => put(`/api/users/my/preference`, preference),
  updatePassword: (form) => put('/api/users/my/pwd', form),
  prepareLogin: async () => {
    if (leaving) await leaving
    await csrf()
    preparedToken = browserToken()
  },
  login: async (form, params) => {
    if (leaving) await leaving
    // 只复用本次登录页已校验的 Cookie。失败重试、退出或 Cookie 变化都重新获取。
    if (refreshing || !preparedToken || preparedToken !== browserToken()) await csrf()
    preparedToken = null
    return post('/api/login', form, { ...params, timeout: 12000 })
  },
  logout: () => {
    preparedToken = null
    leaving ??= post('/api/logout', null, { timeout: 8000 }).finally(() => { leaving = null })
    return leaving
  },
  csrf,
  isSignupAllowed: () => get('/api/settings/signup', { timeout: 8000 }),

  // OAuth APIs
  getOauthProviders: () => get('/api/users/oauth/providers'),
  getOauthLoginUrl: (provider) => get(`/api/users/oauth/${provider}/login/url`),
  oauthLogin: (oauth, rememberMe) => post('/api/users/oauth/login', oauth, { params: { rememberMe } }),
  oauthRegister: (user, rememberMe) => post('/api/users/oauth/register', user, { params: { rememberMe } }),
  unbindOauth: (bindingId) => del(`/api/users/oauth/bindings/${bindingId}`)
}
