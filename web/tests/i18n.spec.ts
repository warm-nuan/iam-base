import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import zhCN from '@/i18n/zh-CN'
import enUS from '@/i18n/en-US'
import { LOCALES, i18n, menuLabel, setLocale } from '@/i18n'

type Tree = { [key: string]: string | Tree }
type Messages = Record<string, Tree>

const zh = zhCN as unknown as Messages
const en = enUS as unknown as Messages

/** 展平成 a.b.c → 文案；menus 段单独处理（中文包刻意留空，靠数据库里的菜单名） */
function flatten(tree: Tree, prefix = '', out = new Map<string, string>()): Map<string, string> {
  for (const [key, value] of Object.entries(tree)) {
    const path = prefix ? `${prefix}.${key}` : key
    if (typeof value === 'string') out.set(path, value)
    else flatten(value, path, out)
  }
  return out
}

function placeholders(text: string): string[] {
  return [...text.matchAll(/\{(\w+)\}/g)].map((m) => m[1]).sort()
}

function sourceFiles(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const full = join(dir, name)
    return statSync(full).isDirectory() ? sourceFiles(full) : [full]
  })
}

describe('中英语言包', () => {
  it('除 menus 外，两边的词条一一对应', () => {
    const zhKeys = [...flatten(zh).keys()].filter((k) => !k.startsWith('menus.')).sort()
    const enKeys = [...flatten(en).keys()].filter((k) => !k.startsWith('menus.')).sort()
    expect(zhKeys.length).toBeGreaterThan(150)
    expect(enKeys).toEqual(zhKeys)
  })

  it('没有空文案', () => {
    for (const [key, text] of flatten(zh)) {
      expect(text.trim(), `zh-CN ${key}`).not.toBe('')
      const english = flatten(en).get(key)
      if (english !== undefined) expect(english.trim(), `en-US ${key}`).not.toBe('')
    }
  })

  it('同一条词条的插值占位符两边一致', () => {
    for (const [key, text] of flatten(zh)) {
      const english = flatten(en).get(key)
      if (english !== undefined) {
        expect(placeholders(english), key).toEqual(placeholders(text))
      }
    }
  })

  it('英文菜单词条按路由 path 配置，且只出现在英文包里', () => {
    const paths = Object.keys(en.menus as Record<string, string>).sort()
    expect(paths).toEqual([
      '/dashboard', '/system', '/system/audit', '/system/loginlog',
      '/system/member', '/system/menu', '/system/role', '/system/user',
    ])
    for (const path of paths) expect(path.startsWith('/')).toBe(true)
    expect(zh.menus).toEqual({}) // 中文直接用 sys_menu.name，改菜单名立即生效
  })
})

describe('源码里用到的词条都必须存在', () => {
  // 只扫字面量 key；`menus.${path}`、`status.${x}` 这类动态拼接的不在范围内
  const KEY_LITERAL = /\bt\(\s*['"]([a-zA-Z][\w.]*)['"]/g

  it('每个 t(\'key\') 在两个语言包里都有定义', () => {
    const src = resolve('src')
    const used = new Set<string>()
    for (const file of sourceFiles(src).filter((f) => /\.(vue|ts)$/.test(f) && !f.endsWith('.d.ts'))) {
      for (const match of readFileSync(file, 'utf8').matchAll(KEY_LITERAL)) used.add(match[1])
    }
    expect(used.size).toBeGreaterThan(100)

    const zhKeys = flatten(zh)
    const enKeys = flatten(en)
    for (const key of used) {
      expect(zhKeys.has(key), `zh-CN 缺少 ${key}`).toBe(true)
      expect(enKeys.has(key), `en-US 缺少 ${key}`).toBe(true)
    }
  })

  it('语言包里的 key 都能被解析出来（不是拼错后留下的孤儿）', () => {
    for (const key of flatten(zh).keys()) {
      expect(i18n.global.te(key, 'zh-CN'), key).toBe(true)
    }
    for (const key of flatten(en).keys()) {
      expect(i18n.global.te(key, 'en-US'), key).toBe(true)
    }
  })
})

describe('菜单名国际化', () => {
  beforeEach(() => setLocale('en-US'))

  afterEach(() => setLocale('zh-CN'))

  it('英文下按路由 path 取词条', () => {
    expect(menuLabel({ path: '/system/user', name: '用户管理' })).toBe('Users')
    expect(menuLabel({ path: ' /system/role ', name: '角色管理' })).toBe('Roles')
  })

  it('没有词条时回退到数据库里的菜单名——新增菜单不配词条也不会破', () => {
    expect(menuLabel({ path: '/biz/order', name: '订单管理' })).toBe('订单管理')
    expect(menuLabel({ path: '', name: '首页' })).toBe('首页')
  })

  it('中文下始终显示数据库里的菜单名', () => {
    setLocale('zh-CN')
    expect(menuLabel({ path: '/system/user', name: '用户管理' })).toBe('用户管理')
  })
})

describe('语言切换', () => {
  const LOCALE_KEY = 'iam_locale'

  beforeEach(() => {
    localStorage.clear()
    setLocale('zh-CN')
  })

  afterEach(() => {
    setLocale('zh-CN')
    localStorage.clear()
    vi.unstubAllGlobals()
  })

  it('可选语言恰好两种', () => {
    expect(LOCALES.map((l) => l.value)).toEqual(['zh-CN', 'en-US'])
  })

  it('切换后持久化，并同步 <html lang> 与页面标题', () => {
    setLocale('en-US')
    expect(localStorage.getItem(LOCALE_KEY)).toBe('en-US')
    expect(i18n.global.locale.value).toBe('en-US')
    expect(document.documentElement.lang).toBe('en-US')
    expect(document.title).toBe('IAM Admin Console')

    setLocale('zh-CN')
    expect(localStorage.getItem(LOCALE_KEY)).toBe('zh-CN')
    expect(document.documentElement.lang).toBe('zh-CN')
    expect(document.title).not.toBe('IAM Admin Console')
  })

  it('切到当前语言时不重复写存储', () => {
    const spy = vi.spyOn(Storage.prototype, 'setItem')
    setLocale('zh-CN')
    expect(spy).not.toHaveBeenCalled()
  })

  it('localStorage 不可用时切换仍然生效', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('QuotaExceededError')
    })
    expect(() => setLocale('en-US')).not.toThrow()
    expect(i18n.global.locale.value).toBe('en-US')
  })

  it('首次进入：已保存的选择优先，其次按浏览器语言猜测，默认中文', async () => {
    const browser = (language: string) =>
      Object.defineProperty(navigator, 'language', { value: language, configurable: true })

    browser('en-US')
    vi.resetModules()
    expect((await import('@/i18n')).i18n.global.locale.value).toBe('en-US')

    browser('en-US')
    localStorage.setItem(LOCALE_KEY, 'zh-CN')
    vi.resetModules()
    expect((await import('@/i18n')).i18n.global.locale.value).toBe('zh-CN')

    browser('zh-CN')
    localStorage.setItem(LOCALE_KEY, 'not-a-locale') // 存坏了的值按没存处理
    vi.resetModules()
    expect((await import('@/i18n')).i18n.global.locale.value).toBe('zh-CN')

    browser('fr-FR')
    vi.resetModules()
    expect((await import('@/i18n')).i18n.global.locale.value).toBe('en-US')
  })
})
