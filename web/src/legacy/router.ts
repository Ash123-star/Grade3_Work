import { createRouter, createWebHistory } from 'vue-router';

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/admin/accounts' },
    { path: '/admin/accounts', component: () => import('./management/AccountsView.vue') },
    { path: '/admin/company-items', component: () => import('./management/CompanyItemsView.vue') },
    { path: '/legacy', component: () => import('./ai-workspace/AiWorkspaceApp.vue') },
    { path: '/:pathMatch(.*)*', redirect: '/admin/accounts' },
  ],
});
