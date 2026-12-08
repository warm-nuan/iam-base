import http from './http'

/** 所有函数的返回值已经是后端 R.data 部分 */

/** 业务错误码（与后端 ApiCodes 对应） */
export const BizCode = {
  /** 需要先完成滑块图形验证 */
  CAPTCHA_REQUIRED: 4001,
  /** 滑块验证未通过或已过期 */
  CAPTCHA_INVALID: 4002,
  /** 登录失败次数过多，账号临时锁定 */
  ACCOUNT_LOCKED: 423,
  /** 管理员密码由他人发放、尚未修改：除改密流程外的管理端接口都返回它 */
  PASSWORD_CHANGE_REQUIRED: 4003,
} as const

/** 滑块验证结果：随登录 / 短信发送请求一并提交 */
export interface SlideCaptchaPayload {
  captchaId: string
  /** 拖动终点（画布 x 坐标，px） */
  offset: number
  /** 拖动耗时（ms） */
  costMillis: number
}

export const captchaApi = {
  slide: () => http.get('/captcha/slide'),
}

export const authApi = {
  login: (data: { username: string; password: string; captcha?: SlideCaptchaPayload }) =>
    http.post('/admin/auth/login', data),
  logout: (refreshToken: string) => http.post('/admin/auth/logout', { refreshToken }),
  me: () => http.get('/admin/auth/me'),
  menus: () => http.get('/admin/auth/menus'),
  /** 修改个人信息（昵称/邮箱/手机号，只动本人账号） */
  updateProfile: (data: { nickname: string; email: string; phone: string }) =>
    http.put('/admin/auth/profile', data),
  /** 本人改密：需校验旧密码；成功返回新 token 对（其他会话已被吊销） */
  changePassword: (data: { oldPassword: string; newPassword: string }) =>
    http.put('/admin/auth/password', data),
}

export const userApi = {
  page: (params: { page: number; size: number; keyword?: string; status?: number }) =>
    http.get('/admin/users', { params }),
  create: (data: Record<string, unknown>) => http.post('/admin/users', data),
  update: (data: Record<string, unknown>) => http.put('/admin/users', data),
  resetPassword: (id: string, password: string) =>
    http.put(`/admin/users/${id}/password`, { password }),
  assignRoles: (id: string, roleIds: string[]) =>
    http.put(`/admin/users/${id}/roles`, { roleIds }),
  roleIds: (id: string) => http.get(`/admin/users/${id}/roles`),
  remove: (id: string) => http.delete(`/admin/users/${id}`),
  unlock: (id: string) => http.put(`/admin/users/${id}/unlock`),
}

export const roleApi = {
  page: (params: { page: number; size: number; keyword?: string }) =>
    http.get('/admin/roles', { params }),
  listAll: () => http.get('/admin/roles/all'),
  create: (data: Record<string, unknown>) => http.post('/admin/roles', data),
  update: (data: Record<string, unknown>) => http.put('/admin/roles', data),
  remove: (id: string) => http.delete(`/admin/roles/${id}`),
  menuIds: (id: string) => http.get(`/admin/roles/${id}/menus`),
  assignMenus: (id: string, menuIds: string[]) =>
    http.put(`/admin/roles/${id}/menus`, { menuIds }),
}

export const menuApi = {
  tree: () => http.get('/admin/menus'),
  create: (data: Record<string, unknown>) => http.post('/admin/menus', data),
  update: (data: Record<string, unknown>) => http.put('/admin/menus', data),
  remove: (id: string) => http.delete(`/admin/menus/${id}`),
}

export const memberApi = {
  page: (params: {
    page: number
    size: number
    keyword?: string
    phone?: string
    status?: number
  }) => http.get('/admin/members', { params }),
  updateStatus: (id: string, status: number) =>
    http.put(`/admin/members/${id}/status`, { status }),
  resetPassword: (id: string, password: string) =>
    http.put(`/admin/members/${id}/password`, { password }),
  auths: (id: string) => http.get(`/admin/members/${id}/auths`),
  unbind: (id: string, authId: string) =>
    http.delete(`/admin/members/${id}/auths/${authId}`),
  loginLogs: (id: string, params: { page: number; size: number }) =>
    http.get(`/admin/members/${id}/logs`, { params }),
  unlock: (id: string) => http.put(`/admin/members/${id}/unlock`),
}

export const logApi = {
  /** 操作审计日志 */
  auditPage: (params: {
    page: number
    size: number
    username?: string
    module?: string
    status?: number
  }) => http.get('/admin/logs/audit', { params }),
  /** 管理员登录日志 */
  loginPage: (params: {
    page: number
    size: number
    username?: string
    success?: number
  }) => http.get('/admin/logs/login', { params }),
}
