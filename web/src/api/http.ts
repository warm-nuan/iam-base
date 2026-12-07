import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'
import { i18n } from '@/i18n'
import { classifyHttpError } from './httpError'

const STORAGE_KEY = 'iam_admin_token'

export interface TokenPair {
  accessToken: string
  refreshToken: string
}

export function loadTokens(): TokenPair | null {
  try {
    return JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null')
  } catch {
    return null
  }
}

export function saveTokens(t: TokenPair) {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(t))
}

export function clearTokens() {
  localStorage.removeItem(STORAGE_KEY)
}

const http = axios.create({ baseURL: '/api', timeout: 15000 })

http.interceptors.request.use((config) => {
  const t = loadTokens()
  if (t) {
    config.headers.Authorization = `Bearer ${t.accessToken}`
  }
  // 后端按 Accept-Language 解析业务消息词条：跟随 SPA 当前语言，
  // 而非浏览器系统语言（否则界面切到英文、后端提示仍是中文）
  config.headers['Accept-Language'] = i18n.global.locale.value
  return config
})

let refreshing: Promise<boolean> | null = null

async function tryRefresh(): Promise<boolean> {
  if (!refreshing) {
    refreshing = (async () => {
      const t = loadTokens()
      if (!t?.refreshToken) return false
      try {
        // 用裸 axios，避免递归走拦截器
        const { data } = await axios.post('/api/admin/auth/refresh', {
          refreshToken: t.refreshToken,
        })
        if (data.code === 0) {
          saveTokens(data.data)
          return true
        }
      } catch {
        /* refresh 失效，走重新登录 */
      }
      return false
    })()
    refreshing.finally(() => {
      refreshing = null
    })
  }
  return refreshing
}

function gotoLogin() {
  clearTokens()
  if (router.currentRoute.value.path !== '/login') {
    router.push('/login')
  }
}

/** 网络/HTTP 层错误 → 统一的用户可读文案（发布、断网等不再透出接口名/原始报错） */
export function friendlyHttpError(err: unknown): string {
  const r = classifyHttpError(err)
  return 'msg' in r ? r.msg : i18n.global.t(r.key, (r.params ?? {}) as Record<string, never>)
}

/* 发布/断网期间往往多个请求同时失败：同一文案 3 秒内只弹一次，避免提示风暴 */
let lastErrorToast = { msg: '', at: 0 }
function toastHttpError(msg: string) {
  const now = Date.now()
  if (msg === lastErrorToast.msg && now - lastErrorToast.at < 3000) return
  lastErrorToast = { msg, at: now }
  ElMessage.error(msg)
}

http.interceptors.response.use(
  async (res) => {
    const body = res.data
    if (body.code === 0) {
      // 直接把 data 透传给调用方
      return body.data
    }
    if (body.code === 401) {
      if (await tryRefresh()) {
        return http(res.config)
      }
      gotoLogin()
      return Promise.reject(new Error(body.msg))
    }
    ElMessage.error(body.msg || i18n.global.t('http.requestFail'))
    // 业务错误：把 code 挂到 Error 上，调用方可按 code 分支（如 4001 需要滑块验证）
    const error = new Error(body.msg || i18n.global.t('http.requestFail')) as Error & { code?: number }
    error.code = body.code
    return Promise.reject(error)
  },
  async (err) => {
    const status = err.response?.status
    if (status === 401) {
      const cfg = err.config
      if ((await tryRefresh()) && cfg && !cfg._retried) {
        cfg._retried = true
        return http(cfg)
      }
      gotoLogin()
    } else {
      // 统一封装：按状态码/错误类型归类翻译，不透出 axios 原始 message
      toastHttpError(friendlyHttpError(err))
    }
    return Promise.reject(err)
  },
)

export default http
