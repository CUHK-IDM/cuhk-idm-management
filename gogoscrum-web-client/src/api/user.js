import { get, post, put, del } from './http'
// 登录页和退出页可能同时挂载。先等退出完成，复用正在刷新的 CSRF 令牌。
let leaving, refreshing
function csrf() {
  refreshing ??= get('/api/csrf').finally(() => { refreshing = null })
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
  login: async (form, params) => {
    if (leaving) await leaving
    await csrf()
    return post('/api/login', form, params)
  },
  logout: () => {
    leaving ??= post('/api/logout').finally(() => { leaving = null })
    return leaving
  },
  csrf,
  isSignupAllowed: () => get('/api/settings/signup'),

  // OAuth APIs
  getOauthProviders: () => get('/api/users/oauth/providers'),
  getOauthLoginUrl: (provider) => get(`/api/users/oauth/${provider}/login/url`),
  oauthLogin: (oauth, rememberMe) => post('/api/users/oauth/login', oauth, { params: { rememberMe } }),
  oauthRegister: (user, rememberMe) => post('/api/users/oauth/register', user, { params: { rememberMe } }),
  unbindOauth: (bindingId) => del(`/api/users/oauth/bindings/${bindingId}`)
}
