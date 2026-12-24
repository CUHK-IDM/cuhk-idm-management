export function githubAccountError(value) {
  const raw = value?.trim() || ''
  if (!raw) return '请输入 GitHub 用户名或个人主页地址'
  const prefix = /^https:\/\/github\.com\//i
  const login = prefix.test(raw) ? raw.replace(prefix, '').replace(/\/$/, '') : raw.replace(/^@/, '')
  if (/[/:?#]/.test(login)) return '只支持个人主页 https://github.com/用户名，请勿填写仓库、提交或其他网站链接'
  if (login.includes('@')) return '请填写 GitHub 用户名，不要填写邮箱或多个账号'
  if (login.length > 39 || !/^[a-z0-9]+(?:-[a-z0-9]+)*$/i.test(login))
    return '用户名须为 1 至 39 位英文字母或数字，可在中间使用单个连字符'
  return ''
}
