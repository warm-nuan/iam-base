import http from './http'

/** 所有函数的返回值已经是后端 R.data 部分 */

export const authApi = {
  login: (data: { username: string; password: string }) =>
    http.post('/admin/auth/login', data),
  logout: (refreshToken: string) => http.post('/admin/auth/logout', { refreshToken }),
  me: () => http.get('/admin/auth/me'),
  menus: () => http.get('/admin/auth/menus'),
}

export const userApi = {
  page: (params: { page: number; size: number; keyword?: string; status?: number }) =>
    http.get('/admin/users', { params }),
  create: (data: Record<string, unknown>) => http.post('/admin/users', data),
  update: (data: Record<string, unknown>) => http.put('/admin/users', data),
  resetPassword: (id: number, password: string) =>
    http.put(`/admin/users/${id}/password`, { password }),
  assignRoles: (id: number, roleIds: number[]) =>
    http.put(`/admin/users/${id}/roles`, { roleIds }),
  roleIds: (id: number) => http.get(`/admin/users/${id}/roles`),
  remove: (id: number) => http.delete(`/admin/users/${id}`),
}

export const roleApi = {
  page: (params: { page: number; size: number; keyword?: string }) =>
    http.get('/admin/roles', { params }),
  listAll: () => http.get('/admin/roles/all'),
  create: (data: Record<string, unknown>) => http.post('/admin/roles', data),
  update: (data: Record<string, unknown>) => http.put('/admin/roles', data),
  remove: (id: number) => http.delete(`/admin/roles/${id}`),
  menuIds: (id: number) => http.get(`/admin/roles/${id}/menus`),
  assignMenus: (id: number, menuIds: number[]) =>
    http.put(`/admin/roles/${id}/menus`, { menuIds }),
}

export const menuApi = {
  tree: () => http.get('/admin/menus'),
  create: (data: Record<string, unknown>) => http.post('/admin/menus', data),
  update: (data: Record<string, unknown>) => http.put('/admin/menus', data),
  remove: (id: number) => http.delete(`/admin/menus/${id}`),
}

export const memberApi = {
  page: (params: {
    page: number
    size: number
    keyword?: string
    phone?: string
    status?: number
  }) => http.get('/admin/members', { params }),
  updateStatus: (id: number, status: number) =>
    http.put(`/admin/members/${id}/status`, { status }),
  resetPassword: (id: number, password: string) =>
    http.put(`/admin/members/${id}/password`, { password }),
  auths: (id: number) => http.get(`/admin/members/${id}/auths`),
  unbind: (id: number, authId: number) =>
    http.delete(`/admin/members/${id}/auths/${authId}`),
  loginLogs: (id: number, params: { page: number; size: number }) =>
    http.get(`/admin/members/${id}/logs`, { params }),
}
