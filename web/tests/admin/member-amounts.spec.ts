import {test,expect,type Page} from '@playwright/test';
const rows=[{customerId:'paid',customerName:'山茶会员客户',externalMemberId:'member-1',hasLedger:true,total:'9007199254740993.12',used:'2000.02',balance:'9007199254738993.10'},
 {customerId:'legacy',customerName:'待建账会员',externalMemberId:'member-2',hasLedger:false,total:null,used:null,balance:null},
 {customerId:'zero',customerName:'零余额会员',externalMemberId:null,hasLedger:true,total:'0.00',used:'0.00',balance:'0.00'}];
async function setup(page:Page){
 const state={status:200,paged:false};const requests:URL[]=[];
 await page.route('**/api/**',async route=>{
  const url=new URL(route.request().url());const user={id:'admin',name:'管理员',role:'ADMIN',status:'ACTIVE',must_change_password:false};
  if(url.pathname==='/api/auth/login')return route.fulfill({json:{user,token:'amount-test'}});
  if(url.pathname==='/api/auth/me')return route.fulfill({json:user});
  if(url.pathname==='/api/commerce/member-value-audit/accounts'){
   requests.push(url);if(state.status!==200)return route.fulfill({status:state.status,json:{message:state.status===403?'无金额查看权限':'读取失败'}});
   const search=url.searchParams.get('search'),next=url.searchParams.get('cursor')==='20';
   return route.fulfill({json:{items:search==='没有'?[]:next?[rows[2]]:rows,total:search==='没有'?0:state.paged?21:3,nextCursor:state.paged&&!next?'20':null}});
  }
  return route.fulfill({status:404,json:{message:'not found'}});
 });
 await page.goto('/commerce');await page.getByLabel('账号',{exact:true}).fill('admin');await page.getByLabel('登录密码',{exact:true}).fill('test-password');await page.getByRole('button',{name:'登录',exact:true}).click();
 return {state,requests};
}
test('默认显示会员姓名及三项精确金额，未建账和零值有区别',async({page},info)=>{
 await setup(page);await expect(page.getByRole('heading',{name:'会员金额',exact:true})).toBeVisible();
 const table=page.getByRole('region',{name:'会员金额列表',exact:true});await expect(table.getByRole('columnheader',{name:'购卡金额',exact:true})).toBeAttached();
 await expect(table.getByText('9,007,199,254,740,993.12',{exact:true})).toBeVisible();await expect(table.getByText('9,007,199,254,738,993.10',{exact:true})).toBeVisible();
 const legacy=table.getByRole('row').filter({hasText:'待建账会员'});await expect(legacy).toContainText('未建账');await expect(legacy.locator('td.member-amount').filter({hasText:/^—$/})).toHaveCount(3);
 await expect(table.getByRole('row').filter({hasText:'零余额会员'}).locator('td.member-amount').filter({hasText:/^0\.00$/})).toHaveCount(3);
 await expect(page.getByText(/返还指权益兑现/)).toBeVisible();await expect(table.getByRole('link',{name:'山茶会员客户'})).toHaveAttribute('href','/crm/customers/paid');
 await page.screenshot({path:`../output/frontend-feedback/member-amounts-${info.project.name}.png`,fullPage:true});expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
});
test('分页和查询使用已提交条件，空结果不保留旧金额',async({page})=>{
 const {state,requests}=await setup(page);await expect(page.getByText('共 3 位会员客户')).toBeVisible();state.paged=true;
 await page.getByLabel('搜索会员客户').fill('山茶');await page.getByRole('button',{name:'查询金额'}).click();await expect(page.getByText('共 21 位会员客户')).toBeVisible();
 await page.getByLabel('搜索会员客户').fill('未提交');await page.getByRole('button',{name:'下一页',exact:true}).click();await expect.poll(()=>requests.at(-1)?.searchParams.get('cursor')).toBe('20');expect(requests.at(-1)?.searchParams.get('search')).toBe('山茶');
 await page.getByLabel('搜索会员客户').fill('没有');await page.getByRole('button',{name:'查询金额'}).click();await expect(page.getByText('没有符合条件的会员客户。')).toBeVisible();await expect(page.getByRole('region',{name:'会员金额列表'})).toHaveCount(0);
});
test('读取失败可重试，失去金额权限后清除旧数据',async({page})=>{
 const {state}=await setup(page);await expect(page.getByText('9,007,199,254,740,993.12',{exact:true})).toBeVisible();state.status=500;await page.getByRole('button',{name:'查询金额'}).click();await expect(page.getByRole('alert')).toContainText('读取失败');await expect(page.getByText('9,007,199,254,740,993.12',{exact:true})).toHaveCount(0);
 state.status=200;await page.getByRole('button',{name:'重试',exact:true}).click();await expect(page.getByText('共 3 位会员客户')).toBeVisible();state.status=403;await page.getByRole('button',{name:'查询金额'}).click();await expect(page.getByRole('alert')).toContainText('无金额查看权限');await expect(page.getByRole('region',{name:'会员金额列表'})).toHaveCount(0);
});
test('本地真实商城会员金额与客户姓名 @member-amounts-live',async({page},info)=>{
 const url=process.env.MEMBER_AMOUNTS_LIVE_URL,password=process.env.MEMBER_AMOUNTS_LIVE_PASSWORD;test.skip(!url||!password,'需配置本地真实环境');
 await page.goto(url!+'/commerce');await page.getByLabel('账号',{exact:true}).fill('admin');await page.getByLabel('登录密码',{exact:true}).fill(password!);const response=page.waitForResponse(r=>r.url().includes('/member-value-audit/accounts'));await page.getByRole('button',{name:'登录',exact:true}).click();
 const data=await (await response).json();expect(data.total).toBeGreaterThan(0);await expect(page.getByText(`共 ${data.total} 位会员客户`)).toBeVisible();for(const row of data.items)await expect(page.getByRole('link',{name:row.customerName,exact:true})).toBeVisible();
 await page.getByRole('button',{name:'商城会员',exact:true}).click();const table=page.getByRole('region',{name:'商城会员列表'});await expect(table.getByRole('columnheader',{name:'会员姓名',exact:true})).toBeAttached();await expect(table.getByRole('link').first()).toBeVisible();await page.screenshot({path:`../output/frontend-feedback/member-live-${info.project.name}.png`,fullPage:true});
});
