/**
 * 管理员域密码强度规则——与后端 `@StrongPassword` 同构：
 * 8–32 位，且包含大写 / 小写 / 数字 / 符号中的至少三类。
 *
 * 两边的规则由同一份用例表校验（tests/fixtures/password-strength.json，前端 vitest 与
 * 后端单测各跑一遍）：改任何一边都要同步另一边，否则「前端放行、后端拒绝」。
 */
export const PASSWORD_MIN_LENGTH = 8
export const PASSWORD_MAX_LENGTH = 32
/** 至少几类字符 */
export const PASSWORD_MIN_CLASSES = 3

export function strongEnough(password: string): boolean {
  const length = password.length
  if (length < PASSWORD_MIN_LENGTH || length > PASSWORD_MAX_LENGTH) return false
  let classes = 0
  if (/[a-z]/.test(password)) classes++
  if (/[A-Z]/.test(password)) classes++
  if (/\d/.test(password)) classes++
  if (/[^a-zA-Z0-9]/.test(password)) classes++
  return classes >= PASSWORD_MIN_CLASSES
}
