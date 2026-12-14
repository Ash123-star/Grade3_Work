import { test,expect } from '@playwright/test';
import {session} from '../admin/workspace';

for(const role of ['ADMIN','FOUNDER','EMPLOYEE']){
  test(`旧客户深链不加载客户数据 ${role}`,async({page})=>{
    await session(page,role);
    const reads:string[]=[];
    page.on('request',r=>{if(/\/api\/(customers|commerce|crm)/.test(r.url()))reads.push(r.url())});
    for(const path of ['/crm','/crm/customers/person?tab=tasks','/crm/import','/crm/reviews']){
      await page.goto(path);
      await expect(page).toHaveURL(/\/items(?:\?|$)/);
      await expect(page.getByRole('heading',{name:role==='ADMIN'?'公司重要事项':'请使用移动端访问'})).toBeVisible();
      await expect(page.getByRole('link',{name:'客户管理'})).toHaveCount(0);
    }
    expect(reads).toEqual([]);
  });
}
