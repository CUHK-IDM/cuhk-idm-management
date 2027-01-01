import axios from 'axios'
import store from '@/modules/store.js'
import { i18n } from '@/modules/i18n.js'

import { ElMessage } from 'element-plus'

// 旧会话中未完成的请求不能触发新会话跳转或覆盖其返回地址。
let session = 0
export function resetHttpSession() {
  session++
}
function expiredSession(config) {
  return config?.session !== session || ['/logout', '/login'].includes(window.location.pathname)
}

// Request interceptor
axios.interceptors.request.use(
  (config) => {
    config.session = session
    const user = store.get('user') || {}
    const rememberMe = store.get('loginPageRememberMeFlag') || false
    // if rememberMe is false, refresh the user session time on each request
    if (user.id && !rememberMe) {
      store.setx('user', store.get('user'), 60 * 30) // Session valid for 30 minutes, same as the backend
    }
    return config
  },
  (err) => {
    Promise.reject(err)
  }
)

// Response interceptor
let errorMsg = (response) => {
  if (response.data?.errors?.[0]?.message && (response.config?.url?.endsWith('/knowledge/startup/bailian/replace') || /\/(meeting-import|milestones|events)\//.test(response.config?.url || '')))
    return response.data.errors[0].message
  if(response.data?.code?.startsWith?.('delivery') || [409,422].includes(response.status)) return response.data.message || '请核对输入'
  let errorMsgKey = ''
  let msg = null

  if (response.data && response.data.code) {
    errorMsgKey = response.data.code
    msg = i18n.global.t(`errorMessages.${errorMsgKey}`)
  }

  if (!msg || msg.startsWith('errorMessages.')) {
    errorMsgKey = response.status || 'defaultErrorMessage'
    msg = i18n.global.t(`errorMessages.${errorMsgKey}`)
  }

  return msg
}

axios.interceptors.response.use(
  (res) => {
    return res
  },
  (err) => {
    if (err.config?.session != null && err.config.session !== session) return Promise.reject(err.response || err)
    // 登录页显示持久的行内错误，无需重复弹窗。保留超时和网络错误码。
    if (window.location.pathname === '/login' && ['/api/login', '/api/csrf', '/api/settings/signup'].includes(err.config?.url))
      return Promise.reject(err.response || err)
    if (err.response?.status === 401 && expiredSession(err.config)) return Promise.reject(err.response)
    console.error('Request failed', err.response?.status)
    let msgType = null

    if (err?.response?.data && err?.response?.data?.code == 'alreadyInProject') {
      msgType = 'warning'
    } else {
      msgType = 'error'
    }

    let msg = ''

    if (err.code === 'ERR_NETWORK') {
      msg = i18n.global.t('errorMessages.networkError')
    } else if (!err.response) {
      msg = i18n.global.t('errorMessages.defaultErrorMessage')
    } else {
      msg = errorMsg(err.response)
    }

    ElMessage({
      message: msg,
      type: msgType,
      grouping: true
    })

    if (err.response?.status === 401) {
      const lastUrl = window.location.pathname + window.location.search
      console.warn('401 returned by request to ' + lastUrl)

      setTimeout(() => {
        if (expiredSession(err.config)) return
        localStorage.setItem('lastUrl', lastUrl)
        window.location.href = '/login'
      }, 1000)

      return Promise.reject(err.response)
    } else {
      return Promise.reject(err.response || err)
    }
  }
)

// Exporting axios methods
const del = axios.delete
const { get, post, put } = axios
export { get, post, put, del }
