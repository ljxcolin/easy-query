/**
 * 路由模式适配
 *
 * 开发环境使用 hash 路由（/#/console），生产环境使用 history 路由（/console）。
 * 涉及「记录当前地址并跳转登录页」的逻辑必须同时兼容两种模式，故统一收敛到这里。
 */

/** 当前是否为 hash 路由模式（开发环境） */
export const isHashMode: boolean = import.meta.env.DEV;

/** 站点基础路径（vite 的 base，默认 '/'） */
const BASE: string = import.meta.env.BASE_URL || '/';

/**
 * 获取当前页面地址（用于登录后回跳）
 * @returns hash 模式返回 '#/xxx'，history 模式返回 '/xxx?query'
 */
export function currentPath(): string {
  if (isHashMode) {
    return window.location.hash.slice(1) || '/';
  }
  return `${window.location.pathname}${window.location.search}`;
}

/**
 * 构造登录页地址，带上登录成功后的回跳参数
 * @param redirect 登录成功后要回跳的地址
 * @returns 完整可跳转的 URL
 */
export function buildLoginUrl(redirect: string): string {
  const url = `login?redirect=${encodeURIComponent(redirect)}`;
  return isHashMode ? `${BASE}#/${url}` : `${BASE}${url}`;
}
