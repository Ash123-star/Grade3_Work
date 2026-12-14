import { createApp } from 'vue';
import { createRouter, createWebHistory } from 'vue-router';
import AppShell from './AppShell.vue';
import '../console/console.css';
import '../shared/workspace.css';

// Lightweight route records; the workspace owns the view and request lifecycle.
const routeView = { render: () => null };
const router = createRouter({ history: createWebHistory(), routes: [
  ...['/', '/customer-operations', '/employees', '/items', '/audit', '/reviews', '/commerce', '/activities', '/login', '/change-password','/employees/contracts'].map(path=>({path,component:routeView})),
  {path:'/employees/:employeeId/files',redirect:to=>({path:'/employees',query:{...to.query,archive:to.params.employeeId}})},
  { path:'/hr/:pathMatch(.*)*', redirect: to=>({path:'/employees/contracts',query:to.query,hash:to.hash}) },
  { path: '/crm/:pathMatch(.*)*', redirect: '/items' },
  { path: '/:pathMatch(.*)*', component:routeView },
] });
router.beforeEach(to=>{
  if(to.path==='/'&&typeof to.query.section==='string'){
    const path:Record<string,string>={employees:'/employees',people:'/employees',items:'/items',priorities:'/items',audit:'/audit',history:'/audit',reviews:'/reviews'};
    if(Object.hasOwn(path,to.query.section))return {path:path[to.query.section],query:{...to.query,section:undefined},replace:true};
  }
});
createApp(AppShell).use(router).mount('#app');
