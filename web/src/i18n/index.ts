import { createI18n } from 'vue-i18n'
import zhCN from './zh-CN'
import enUS from './en-US'

export type AppLocale = 'zh-CN' | 'en-US'

/** 语言偏好持久化 key，与 token 的 localStorage 约定一致放 iam_ 前缀 */
const LOCALE_KEY = 'iam_locale'

/** 可选语言列表（label 用各自语言原文展示，不进语言包） */
export const LOCALES: { value: AppLocale; label: string }[] = [
  { value: 'zh-CN', label: '简体中文' },
  { value: 'en-US', label: 'English' },
]

/** 已保存的选择优先，其次按浏览器语言猜测，默认中文 */
function detectLocale(): AppLocale {
  try {
    const saved = localStorage.getItem(LOCALE_KEY)
    if (saved === 'zh-CN' || saved === 'en-US') return saved
  } catch {
    /* localStorage 不可用（隐私模式等）时直接按浏览器语言 */
  }
  return navigator.language?.toLowerCase().startsWith('zh') ? 'zh-CN' : 'en-US'
}

export const i18n = createI18n({
  legacy: false,
  globalInjection: true,
  locale: detectLocale(),
  fallbackLocale: 'zh-CN',
  messages: {
    'zh-CN': zhCN,
    'en-US': enUS,
  },
})

/** 语言切换后需要跟随的 document 状态（lang 属性 + 标题） */
function syncDocument() {
  document.documentElement.lang = i18n.global.locale.value
  document.title = i18n.global.t('app.title')
}

/** 切换语言：更新实例、持久化、同步 <html lang> 与页面标题 */
export function setLocale(locale: AppLocale) {
  if (i18n.global.locale.value === locale) return
  i18n.global.locale.value = locale
  try {
    localStorage.setItem(LOCALE_KEY, locale)
  } catch {
    /* 持久化失败只影响下次进入的默认语言，不阻断切换 */
  }
  syncDocument()
}

/**
 * 菜单名国际化：按路由 path 查语言包 menus 段（如 menus['/system/user']），
 * 查不到回退 sys_menu.name 原文——新增菜单即使不配词条也不会破。
 * 中文包刻意不配 menus（DB 名即中文）；英文包按 path 配一条即自动生效。
 * 首行读一次 locale.value：让模板/computed 里的调用建立响应依赖，切语言自动重算。
 */
export function menuLabel(menu: { path?: string; name: string }): string {
  i18n.global.locale.value
  const path = menu.path?.trim()
  if (!path) return menu.name
  const key = `menus.${path}`
  return i18n.global.te(key) ? i18n.global.t(key) : menu.name
}

syncDocument()
