import { createApp } from 'vue';
import { createRouter, createWebHistory } from 'vue-router';
import AppShell from './AppShell.vue';
import '../console/console.css';
import '../crm/crm.css';

// Lightweight route records; the workspace owns the view and request lifecycle.
const routeView = { render: () => null };
const router = createRouter({ history: createWebHistory(), routes: [
  ...['/', '/employees', '/items', '/audit', '/reviews', '/commerce', '/activities', '/login', '/change-password','/employees/contracts'].map(path=>({path,component:routeView})),
  {path:'/employees/:employeeId/files',name:'employee-files',component:routeView},
  { path:'/hr/:pathMatch(.*)*', redirect: to=>({path:'/employees/contracts',query:to.query,hash:to.hash}) },
  { path: '/crm', name: 'crm-list', component: routeView },
  { path: '/crm/customers/:customerId', name: 'crm-customer', component: routeView },
  { path: '/crm/reviews', name: 'crm-reviews', component: routeView },
  { path: '/crm/import', name: 'crm-import', component: routeView },
  { path: '/crm/:unmatched(.*)*', name: 'crm-missing', component: routeView },
  { path: '/:pathMatch(.*)*', component:routeView },
] });
router.beforeEach(to=>{
  if(to.path==='/'&&typeof to.query.section==='string'){
    const path:Record<string,string>={employees:'/employees',people:'/employees',items:'/items',priorities:'/items',audit:'/audit',history:'/audit',reviews:'/reviews'};
    if(Object.hasOwn(path,to.query.section))return {path:path[to.query.section],query:{...to.query,section:undefined},replace:true};
  }
});
createApp(AppShell).use(router).mount('#app');
