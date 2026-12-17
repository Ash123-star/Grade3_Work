import { createApp } from 'vue';
import { createRouter, createWebHistory } from 'vue-router';
import AppShell from './AppShell.vue';
import './workbench.css';
import './detail.css';

// Lightweight route records; the workspace owns the view and request lifecycle.
const routeView = { render: () => null };
const router = createRouter({
  history: createWebHistory(),
  routes: [
    ...[
      '/',
      '/customer-operations',
      '/customer-operations/members',
      '/customer-operations/imports',
      '/employees',
      '/items',
      '/audit',
      '/login',
      '/change-password',
      '/employees/contracts',
    ].map((path) => ({ path, component: routeView })),
    { path: '/admin/accounts', redirect: '/employees' },
    { path: '/admin/company-items', redirect: '/items' },
    {
      path: '/employees/:employeeId/files',
      redirect: (to) => ({ path: '/employees', query: { ...to.query, archive: to.params.employeeId } }),
    },
    {
      path: '/hr/:pathMatch(.*)*',
      redirect: (to) => ({ path: '/employees/contracts', query: to.query, hash: to.hash }),
    },
    { path: '/crm/:pathMatch(.*)*', redirect: '/customer-operations' },
    { path: '/:pathMatch(.*)*', component: routeView },
  ],
});
router.beforeEach((to) => {
  if (to.path === '/' && typeof to.query.section === 'string') {
    const path: Record<string, string> = {
      employees: '/employees',
      people: '/employees',
      items: '/items',
      priorities: '/items',
      audit: '/audit',
      history: '/audit',
    };
    if (Object.hasOwn(path, to.query.section))
      return { path: path[to.query.section], query: { ...to.query, section: undefined }, replace: true };
  }
});
createApp(AppShell).use(router).mount('#app');
