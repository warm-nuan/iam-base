/**
 * axios 实例的返回类型收窄。
 *
 * `src/api/http.ts` 的响应拦截器已经把 R 拆包：成功时 resolve 的是 `R.data`，
 * 失败时 reject。axios 自带的类型仍然声称返回 `AxiosResponse`，调用处只能到处写
 * `as Xxx` / `as any`。这里按运行时的真实行为补上类型，让 `await http.get<T>(...)`
 * 直接得到 `T`。
 */
import 'axios'

declare module 'axios' {
  interface AxiosInstance {
    get<T = unknown, D = unknown>(url: string, config?: AxiosRequestConfig<D>): Promise<T>
    delete<T = unknown, D = unknown>(url: string, config?: AxiosRequestConfig<D>): Promise<T>
    post<T = unknown, D = unknown>(url: string, data?: D, config?: AxiosRequestConfig<D>): Promise<T>
    put<T = unknown, D = unknown>(url: string, data?: D, config?: AxiosRequestConfig<D>): Promise<T>
    patch<T = unknown, D = unknown>(url: string, data?: D, config?: AxiosRequestConfig<D>): Promise<T>
  }
}
