import {test,expect,type Page} from '@playwright/test';
import {session,capture} from './workspace';

const rows=[
  {customerId:'lin',customerName:'林墨轩',externalMemberId:'M001',phone:'13800000001',hasLedger:true,remaining:'6150.00'},
  {customerId:'full',customerName:'林小雨',externalMemberId:'M002',phone:'13800000002',hasLedger:true,fullyReturned:true},
  {customerId:'new',customerName:'林凡',hasLedger:false},
];
async function setup(page:Page){
  await session(page);
  const searches:URL[]=[],writes:Record<string,unknown>[]=[];
  const state={denied:false};
  await page.route('**/api/commerce/**',route=>{
    const req=route.request(),url=new URL(req.url());
    if(state.denied)return route.fulfill({status:403,json:{message:'无金额查看权限'}});
    if(url.pathname.endsWith('/accounts')){
      searches.push(url);
      return route.fulfill({json:{items:url.searchParams.get('search')==='没有'?[]:rows}});
    }
    const customer=rows.find(c=>url.pathname.includes('/'+c.customerId+'/'))!;
    if(req.method()==='POST'){
      expect(req.headers()['idempotency-key']).toBeTruthy();
      writes.push(req.postDataJSON());
    }
    const full=customer.customerId==='full';
    const ledger={...customer,quota:'8000',orderCount:2,progressPercent:full?100:23,
      returned:full?(writes.length?'8020':'8010'):'1850',exceeded:full?(writes.length?'20':'10'):'0'};
    const activities=Array.from({length:4},(_,i)=>({id:i,title:`到店回访 ${i}`,amount:'462.50',businessAt:'2026-12-01T12:00:00Z',actorName:'林管理员'}));
    if(writes.length)activities.unshift({...activities[0],id:5,title:String(writes[0].title),amount:'10'});
    return route.fulfill({status:req.method()==='POST'?201:200,json:{customer,ledger,activities,totalActivities:activities.length,nextCursor:null}});
  });
  await page.goto('/commerce');
  await expect(page.getByRole('combobox')).toBeVisible();
  return {searches,writes,state};
}
test('仅按需检索、键盘选人、清空和未建账',async({page})=>{
  const {searches,state}=await setup(page);
  const input=page.getByRole('combobox');
  expect(searches).toHaveLength(0);
  await input.fill('林');
  await expect(page.getByRole('option')).toHaveCount(3);
  expect(searches[0].searchParams.get('limit')).toBe('8');
  await input.press('Escape');
  await expect(page.getByRole('listbox')).toHaveCount(0);
  await input.fill('林墨');
  await expect(page.getByRole('option')).toHaveCount(3);
  await input.press('ArrowDown');await input.press('ArrowUp');await input.press('Enter');
  await expect(page.locator('.quota strong')).toHaveText('¥6,150.00');
  await expect(page.locator('.record')).toHaveCount(4);
  await capture(page,'amount');
  await input.fill('没有');
  await expect(page.getByText('没有匹配的会员')).toBeVisible();
  await expect(page.locator('.quota')).toHaveCount(0);
  await input.fill('林');
  await page.getByRole('option',{name:/林凡/}).click();
  await expect(page.getByText(/尚未建账，/)).toBeVisible();
  await expect(page.getByRole('button',{name:'追加活动'})).toHaveCount(0);
  state.denied=true;
  await input.fill('林墨轩');
  await expect(page.getByRole('alert')).toContainText('无金额查看权限');
  await expect(page.locator('.quota')).toHaveCount(0);
});
test('已全部返还后仍可追加，无分类，拒绝三位小数',async({page})=>{
  await page.emulateMedia({reducedMotion:'reduce'});
  const {writes}=await setup(page);
  await page.getByRole('combobox').fill('林');
  await page.getByRole('option',{name:/林小雨/}).click();
  await expect(page.locator('.quota strong')).toHaveText('已全部返还');
  await page.getByLabel('活动名称').fill('追加关怀');
  await page.getByLabel('金额（元）').fill('10.123');
  await page.getByRole('button',{name:'追加活动'}).click();
  await expect(page.getByRole('alert')).toContainText('最多两位小数');
  expect(writes).toHaveLength(0);
  await page.getByLabel('金额（元）').fill('10');
  await page.getByRole('button',{name:'追加活动'}).click();
  await expect(page.locator('.record').first()).toContainText('追加关怀');
  expect(writes).toHaveLength(1);
  expect(writes[0]).not.toHaveProperty('category');
  await expect(page.locator('.quota')).toContainText('超额返还 ¥20.00');
});
