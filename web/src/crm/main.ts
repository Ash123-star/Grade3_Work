import { createApp } from 'vue';
import { createRouter, createWebHistory } from 'vue-router';
import CrmWorkspace from './CrmWorkspace.vue';
import './crm.css';

// Lightweight route records; the workspace owns the view and request lifecycle.
const routeView = { render: () => null };
const router = createRouter({ history: createWebHistory(), routes: [
  { path: '/crm', name: 'crm-list', component: routeView },
  { path: '/crm/customers/:customerId', name: 'crm-customer', component: routeView },
  { path: '/crm/reviews', name: 'crm-reviews', component: routeView },
  { path: '/crm/import', name: 'crm-import', component: routeView },
  { path: '/crm/:unmatched(.*)*', name: 'crm-missing', component: routeView },
] });
createApp(CrmWorkspace).use(router).mount('#app');
