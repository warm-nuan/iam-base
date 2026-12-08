import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

// 跨层一致性：前端按权限点隐藏的按钮，引用的权限标识必须是后端真的会校验的。
// 写错了标识（例如 user:delete 拼成 user:remove），按钮对非超管永远不出现，而且没有任何报错

const WEB_SRC = resolve('src')
const BACKEND_MAIN = resolve('../server/src/main/java')

function sourceFiles(dir: string, extensions: string[]): string[] {
  return readdirSync(dir).flatMap((name) => {
    const full = join(dir, name)
    return statSync(full).isDirectory() ? sourceFiles(full, extensions) : [full]
  })
}

function matchesIn(files: string[], pattern: RegExp): string[] {
  const found: string[] = []
  for (const file of files) {
    for (const match of readFileSync(file, 'utf8').matchAll(pattern)) found.push(match[1])
  }
  return found
}

describe.skipIf(!existsSync(BACKEND_MAIN))('前端引用的权限标识与后端一致', () => {
  const vueAndTs = sourceFiles(WEB_SRC, ['.vue', '.ts'])
  const java = sourceFiles(BACKEND_MAIN, ['.java'])

  // v-perm="'user:create'" 与 authStore.hasPerm('user:list') 里的字面量
  const frontendPerms = new Set(matchesIn(vueAndTs, /\bv-perm\s*=\s*"['"]([a-z]+:[a-zA-Z]+)['"]"/g))
  const checkedInFrontend = new Set(matchesIn(vueAndTs, /\bhasPerm\(\s*['"]([a-z]+:[a-zA-Z]+)['"]/g))
  const backendPerms = new Set(matchesIn(java, /@RequiresPermission\(\s*"([a-z]+:[a-zA-Z]+)"/g))

  it('两端都扫到了权限标识（否则是路径或正则失效，后面的断言会变成空转）', () => {
    expect(backendPerms.size).toBeGreaterThanOrEqual(20)
    expect(frontendPerms.size).toBeGreaterThanOrEqual(10)
    expect(checkedInFrontend.size).toBeGreaterThanOrEqual(2)
  })

  it('每个 v-perm 都对应后端的一个 @RequiresPermission', () => {
    const unknown = [...frontendPerms].filter((perm) => !backendPerms.has(perm))
    expect(unknown).toEqual([])
  })

  it('每个 hasPerm(...) 预判引用的权限点都真实存在', () => {
    // AGENTS：跨权限数据要先 hasPerm 预判再发请求——预判用了不存在的标识，请求永远不会发出
    const unknown = [...checkedInFrontend].filter((perm) => !backendPerms.has(perm))
    expect(unknown).toEqual([])
  })
})
