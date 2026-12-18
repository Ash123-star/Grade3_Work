import {test,expect} from '@playwright/test';
import {session} from './workspace';

test('客户经营隐藏于非管理员，深链不发业务请求',async({page})=>{
  await session(page,'FOUNDER');
  let reads=0;
  page.on('request',r=>{if(r.url().includes('/api/customer-operations'))reads++});
  await page.goto('/customer-operations');
  await expect(page.getByText('请使用移动端访问')).toBeVisible();
  await expect(page.getByRole('link',{name:'客户经营'})).toHaveCount(0);
  expect(reads).toBe(0);
});

test('提醒失败重试沿用命令键，事件变化重查，失权清屏',async({page})=>{
  await session(page);
  const keys:string[]=[];
  let allowed=true;
  await page.route('**/api/customer-operations**',async r=>{
    const req=r.request();
    if(!allowed)return r.fulfill({status:403,json:{}});
    if(req.method()==='POST'){
      keys.push(req.headers()['idempotency-key']);
      expect(req.postDataJSON()).toEqual({id:'a',category:'FOLLOW',occurrence:'event',version:0,handled:true});
      return r.fulfill({status:keys.length===1?503:409,json:{message:'提交失败'}});
    }
    if(req.url().includes('customers?'))return r.fulfill({json:{total:1,items:[{
      id:'a',name:'合成客户',phase:'LEAD',tier:'VIP',kind:'INDIVIDUAL',dueDays:-1,occurrence:'event',revision:0
    }]}});
    return r.fulfill({json:{wallet:{total:'123456789012345678.12',balance:'0',used:'0',today:'2026-12-14'},
      counts:{ALL:1,NEW:0,VIP:1,DUE:0,LATE:1,LEAD:1,PROSPECT:0,ACTIVE_CUSTOMER:0,AT_RISK:0,ARCHIVED:0},
      team:[],trend:Array(14).fill({added:0,vip:0,due:0})}});
  });
  await page.goto('/customer-operations');
  await expect(page.getByText('￥123,456,789,012,345,678.12')).toBeVisible();
  await page.getByRole('button',{name:/合成客户/}).click();
  await page.getByText('标记已处理').click();
  await expect(page.getByRole('alert')).toContainText('提交失败');
  await page.getByText('标记已处理').click();
  await expect(page.getByText(/提醒已有变化/)).toBeVisible();
  expect(keys[0]).toBeTruthy();expect(keys[1]).toBe(keys[0]);
  allowed=false;
  await page.getByRole('button',{name:'刷新数据'}).click();
  await expect(page).toHaveURL(/\/login/);
  await expect(page.getByText('合成客户')).toHaveCount(0);
  expect(await page.evaluate(()=>sessionStorage.getItem('workpanel-token'))).toBeNull();
});
