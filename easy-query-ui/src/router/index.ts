import { createRouter, createWebHistory, createWebHashHistory, type RouteRecordRaw } from 'vue-router';
import Landing from '../views/Landing.vue';
import Login from '../views/Login.vue';
import Home from '../views/Home.vue';
import DataSource from '../views/DataSource.vue';
import DataSourceDetail from '../views/DataSourceDetail.vue';
import ShardingRule from '../views/ShardingRule.vue';
import SqlQuery from '../views/SqlQuery.vue';
import { isLoggedIn } from '../utils/auth';

const routes: RouteRecordRaw[] = [
  {
    // 项目介绍首页（无需登录）
    path: '/',
    name: 'Landing',
    component: Landing
  },
  {
    // 登录注册页（无需登录）
    path: '/login',
    name: 'Login',
    component: Login
  },
  {
    // 以下为工作台，必须登录
    path: '/console',
    name: 'Console',
    component: Home
  },
  {
    path: '/console/data-source',
    name: 'DataSource',
    component: DataSource
  },
  {
    path: '/console/data-source/:id',
    name: 'DataSourceDetail',
    component: DataSourceDetail
  },
  {
    path: '/console/sharding-rule',
    name: 'ShardingRule',
    component: ShardingRule
  },
  {
    path: '/console/sql-query',
    name: 'SqlQuery',
    component: SqlQuery
  },
  {
    // history 模式下的兜底：未匹配路径回到项目介绍页
    path: '/:pathMatch(.*)*',
    redirect: '/'
  }
];

const router = createRouter({
  // 开发环境用 hash 模式（任意静态服务器 / 直开 dev 都能跑，无需回退配置）；
  // 生产环境用 history 模式（URL 不带 /#/，部署需配 SPA 回退，见 docs/deploy/nginx.conf）
  history: import.meta.env.DEV ? createWebHashHistory() : createWebHistory(import.meta.env.BASE_URL),
  routes,
  // 路由切换回到顶部；带 #锚点 时平滑滚动到对应区块（项目介绍页用得到）
  scrollBehavior(to, _from, savedPosition) {
    if (to.hash) {
      return { el: to.hash, behavior: 'smooth' };
    }
    if (savedPosition) {
      return savedPosition;
    }
    return { top: 0 };
  }
});

// 路由守卫：工作台页面必须登录，未登录重定向到登录页
const WHITE_LIST = ['/', '/login'];

router.beforeEach((to) => {
  if (WHITE_LIST.includes(to.path)) {
    // 已登录用户访问登录页时直接进入工作台
    if (to.path === '/login' && isLoggedIn()) {
      return { path: '/console' };
    }
    return true;
  }
  if (!isLoggedIn()) {
    return { path: '/login', query: { redirect: to.fullPath } };
  }
  return true;
});

export default router;
