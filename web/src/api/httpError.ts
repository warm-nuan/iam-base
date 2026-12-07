/**
 * 网络层 / HTTP 层错误分类（纯函数，无任何依赖，便于单测）。
 *
 * 背景：后台发布或网关异常时，响应体往往是 nginx 的 HTML 而非 JSON，
 * 取不到 data.msg 就会把 axios 原始 message（"Request failed with status
 * code 502" / "timeout of 15000ms exceeded"，甚至带接口名）直接弹给用户。
 * 这里统一归类为 i18n key；服务端明确给出业务文案（如 nginx 限流的 429
 * JSON）时原样透传。
 */

export type HttpErrorKind =
  | { msg: string } // 服务端/网关已给出业务文案，直接展示
  | { key: string; params?: Record<string, unknown> } // 交给 i18n 翻译

export function classifyHttpError(err: unknown): HttpErrorKind {
  const e = err as { response?: { status?: number; data?: unknown }; code?: string; message?: string }
  const status = e?.response?.status
  const data = e?.response?.data as { msg?: unknown } | undefined
  const serverMsg = typeof data?.msg === 'string' ? data.msg : undefined

  // 1) 服务端/网关给出业务口径的文案，优先级最高
  if (serverMsg) return { msg: serverMsg }
  // 2) 限流（nginx 漏桶默认回 R 同构 JSON，但兜底以防万一）
  if (status === 429) return { key: 'http.tooMany' }
  // 3) 5xx：发布中 / 上游挂了 / 网关超时
  if (status !== undefined && status >= 500) return { key: 'http.serverError' }
  // 4) 其余有状态码的（403/404/…）：带上状态码，仍不暴露接口名
  if (status !== undefined) return { key: 'http.httpError', params: { status } }
  // 5) 超时（axios 超时码 ECONNABORTED，或 message 含 timeout）
  if (e?.code === 'ECONNABORTED' || /timeout/i.test(String(e?.message))) {
    return { key: 'http.timeout' }
  }
  // 6) 浏览器明确报离线
  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    return { key: 'http.offline' }
  }
  // 7) 兜底：断网 / DNS / 连接被重置等
  return { key: 'http.networkError' }
}
