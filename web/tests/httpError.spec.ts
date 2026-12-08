import { afterEach, describe, expect, it } from 'vitest'
import { classifyHttpError } from '@/api/httpError'

// 纯函数：把 axios 抛出来的各种错误归类成「直接展示的文案」或「待翻译的 i18n key」。
// 要点是绝不让 axios 的原始 message（带状态码、接口名、超时毫秒数）漏到用户面前
describe('classifyHttpError', () => {
  const originalOnLine = Object.getOwnPropertyDescriptor(navigator, 'onLine')

  afterEach(() => {
    if (originalOnLine) Object.defineProperty(navigator, 'onLine', originalOnLine)
    else delete (navigator as { onLine?: boolean }).onLine
  })

  function goOffline() {
    Object.defineProperty(navigator, 'onLine', { value: false, configurable: true })
  }

  it('服务端 / 网关已经给出业务文案时原样透传，优先级最高', () => {
    expect(classifyHttpError({ response: { status: 502, data: { msg: '服务暂不可用' } } }))
      .toEqual({ msg: '服务暂不可用' })
    // nginx 限流的 429 JSON 带固定 msg：也要展示它，而不是通用文案
    expect(classifyHttpError({ response: { status: 429, data: { msg: '请求过于频繁' } } }))
      .toEqual({ msg: '请求过于频繁' })
  })

  it('响应体不是 JSON（如网关的 HTML 页）时 msg 用不上', () => {
    expect(classifyHttpError({ response: { status: 502, data: '<html>Bad Gateway</html>' } }))
      .toEqual({ key: 'http.serverError' })
    expect(classifyHttpError({ response: { status: 400, data: { msg: 12345 } } }))
      .toEqual({ key: 'http.httpError', params: { status: 400 } })
    expect(classifyHttpError({ response: { status: 400, data: { msg: '' } } }))
      .toEqual({ key: 'http.httpError', params: { status: 400 } })
  })

  it('限流与 5xx 各自归类，不暴露状态码之外的细节', () => {
    expect(classifyHttpError({ response: { status: 429 } })).toEqual({ key: 'http.tooMany' })
    for (const status of [500, 502, 503, 504]) {
      expect(classifyHttpError({ response: { status } })).toEqual({ key: 'http.serverError' })
    }
  })

  it('其余带状态码的响应带上状态码', () => {
    expect(classifyHttpError({ response: { status: 403 } }))
      .toEqual({ key: 'http.httpError', params: { status: 403 } })
    expect(classifyHttpError({ response: { status: 404 } }))
      .toEqual({ key: 'http.httpError', params: { status: 404 } })
  })

  it('超时优先于离线与网络错误', () => {
    expect(classifyHttpError({ code: 'ECONNABORTED', message: 'timeout of 15000ms exceeded' }))
      .toEqual({ key: 'http.timeout' })
    expect(classifyHttpError({ message: 'Timeout' })).toEqual({ key: 'http.timeout' })
    goOffline()
    expect(classifyHttpError({ code: 'ECONNABORTED' })).toEqual({ key: 'http.timeout' })
  })

  it('浏览器明确离线时报离线', () => {
    goOffline()
    expect(classifyHttpError({ message: 'Network Error' })).toEqual({ key: 'http.offline' })
  })

  it('其余（断网 / DNS / 连接被重置 / 完全不认识的入参）落到网络错误', () => {
    expect(classifyHttpError({ message: 'Network Error' })).toEqual({ key: 'http.networkError' })
    expect(classifyHttpError({ code: 'ERR_NETWORK' })).toEqual({ key: 'http.networkError' })
    expect(classifyHttpError(new Error('boom'))).toEqual({ key: 'http.networkError' })
    expect(classifyHttpError('a string')).toEqual({ key: 'http.networkError' })
    expect(classifyHttpError(null)).toEqual({ key: 'http.networkError' })
    expect(classifyHttpError(undefined)).toEqual({ key: 'http.networkError' })
  })
})
