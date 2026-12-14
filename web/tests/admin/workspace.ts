import { expect, type Page } from '@playwright/test';

export const admin = {id:'admin',name:'林管理员',role:'ADMIN',status:'ACTIVE',must_change_password:false};
export async function session(page:Page, role='ADMIN') {
  await page.addInitScript(()=>sessionStorage.setItem('workpanel-token','fixture'));
  await page.route('**/api/**',route=>{
    const path=new URL(route.request().url()).pathname;
    if(path==='/api/auth/me')return route.fulfill({json:{...admin,role}});
    if(path==='/api/hr/me')return route.fulfill({json:{admin:true,manage:true}});
    if(path.endsWith('/departments'))return route.fulfill({json:[{id:'dept',name:'产品部'}]});
    if(path.endsWith('/teams'))return route.fulfill({json:[{id:'team',department_id:'dept',name:'一组'}]});
    if(path.endsWith('/managers'))return route.fulfill({json:[{...admin,department_id:'dept',business_position:'GENERAL_MANAGER'}]});
    return route.fulfill({json:{items:[],nextCursor:'0',total:0}});
  });
}
export async function capture(page:Page,name:string) {
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
  await page.screenshot({path:`../output/web-redesign/${name}-${page.viewportSize()!.width}.png`,animations:'disabled',
    fullPage:!(await page.locator('dialog[open]').count())});
}
