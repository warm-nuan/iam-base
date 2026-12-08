import { describe, expect, it } from 'vitest'
import { PASSWORD_MAX_LENGTH, PASSWORD_MIN_LENGTH, strongEnough } from '@/utils/password'
import cases from '@tests/fixtures/password-strength.json'

// 用例表是前后端共用的：后端 @StrongPassword 的单测读的是同一份文件。
// 改规则时两边一起改，任何一边跑红都说明「前端放行、后端拒绝」或反之类的不一致出现了
describe('管理员密码强度（与后端 @StrongPassword 同构）', () => {
  it.each(cases.cases)('$password → $strong（$why）', ({ password, strong }) => {
    expect(strongEnough(password)).toBe(strong)
  })

  it('用例表本身覆盖了长度与字符类别的边界', () => {
    const lengths = cases.cases.map((c) => c.password.length)
    expect(lengths).toContain(PASSWORD_MIN_LENGTH - 1)
    expect(lengths).toContain(PASSWORD_MIN_LENGTH)
    expect(lengths).toContain(PASSWORD_MAX_LENGTH)
    expect(lengths).toContain(PASSWORD_MAX_LENGTH + 1)
    expect(cases.cases.filter((c) => c.strong).length).toBeGreaterThanOrEqual(5)
    expect(cases.cases.filter((c) => !c.strong).length).toBeGreaterThanOrEqual(10)
  })
})
