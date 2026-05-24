import { createRouter, createWebHistory } from 'vue-router';
import AdminLayout from '../layout/AdminLayout.vue';
import DashboardPage from '../pages/DashboardPage.vue';
import LinkPage from '../pages/LinkPage.vue';
import LoginPage from '../pages/LoginPage.vue';
import MapEditorPage from '../pages/MapEditorPage.vue';
import RackPage from '../pages/RackPage.vue';
import ResourcePage from '../pages/ResourcePage.vue';
import { useAuthStore } from '../stores/auth';

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', component: LoginPage },
    {
      path: '/',
      component: AdminLayout,
      redirect: '/dashboard',
      children: [
        { path: 'dashboard', component: DashboardPage, meta: { title: '首页仪表盘' } },
        { path: 'users', component: ResourcePage, meta: { title: '用户管理', resourceKey: 'users' } },
        { path: 'buildings', component: ResourcePage, meta: { title: '楼栋管理', resourceKey: 'buildings' } },
        { path: 'floors', component: ResourcePage, meta: { title: '楼层管理', resourceKey: 'floors' } },
        { path: 'rooms', component: ResourcePage, meta: { title: '房间管理', resourceKey: 'rooms' } },
        { path: 'racks', component: RackPage, meta: { title: '机柜管理' } },
        { path: 'devices', component: ResourcePage, meta: { title: '设备管理', resourceKey: 'devices' } },
        { path: 'ports', component: ResourcePage, meta: { title: '端口管理', resourceKey: 'ports' } },
        { path: 'info-points', component: ResourcePage, meta: { title: '信息点管理', resourceKey: 'infoPoints' } },
        { path: 'links', component: LinkPage, meta: { title: '链路管理' } },
        { path: 'maps', component: MapEditorPage, meta: { title: '地图标注' } }
      ]
    }
  ]
});

router.beforeEach((to) => {
  const auth = useAuthStore();
  if (to.path !== '/login' && !auth.isLoggedIn) {
    return '/login';
  }
  if (to.path === '/login' && auth.isLoggedIn) {
    return '/dashboard';
  }
  return true;
});

export default router;
