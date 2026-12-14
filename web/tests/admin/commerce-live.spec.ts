import {expect,test} from '@playwright/test';
import {randomUUID} from 'node:crypto';
import {capture} from './workspace';

test('七列订单预检、重传与超额活动真实回读 @feedback-live',async({page})=>{
  const password=process.env.FEEDBACK_LIVE_PASSWORD;
  test.skip(!password||!/^http:\/\/127\.0\.0\.1:\d+$/.test(process.env.VITE_API_TARGET??''),'仅在隔离本机服务运行');
  test.setTimeout(60000);
  async function headers(account:string){
    const r=await page.request.post('/api/auth/login',{data:{account,password}});
    expect(r.status()).toBe(200);
    return {Authorization:'Bearer '+(await r.json()).token,'Idempotency-Key':randomUUID()};
  }
  const suffix=randomUUID().slice(0,8);
  const created=await page.request.post('/api/customers',{headers:await headers('feedback-founder'),
    data:{kind:'ENTERPRISE',name:'联调客户'+suffix,source:'SALON'}});
  expect(created.status()).toBe(201);
  const customer=await created.json();
  const template=await page.request.get('/api/commerce/imports/template?format=csv',{headers:await headers('feedback-admin')});
  expect(template.status()).toBe(200);
  const row=(no:string,id:string,amount:string)=>`${no},${id},已支付,CNY,${amount},2026-01-01 10:00:00,`;
  const csv=[(await template.text()).split(/\r?\n/)[0],row('A'+suffix,customer.id,'100.00'),
    row('B'+suffix,customer.name,'50.00'),row('C'+suffix,'不存在'+suffix,'5'),
    row('',customer.id,'2'),row('E'+suffix,customer.id,'-10')].join('\r\n');
  await page.goto('/commerce');
  await page.getByLabel('账号',{exact:true}).fill('feedback-admin');
  await page.getByLabel('登录密码',{exact:true}).fill(password!);
  await page.getByRole('button',{name:'登录',exact:true}).click();
  const button=(name:string)=>page.getByRole('button',{name,exact:true});
  await button('文件导入').click();
  const upload=()=>page.locator('input[type=file]').setInputFiles({name:'资料.csv',mimeType:'text/csv',buffer:Buffer.from(csv)});
  await upload();
  await expect(page.locator('article.record')).toHaveCount(3);
  await expect(page.locator('.totals b')).toHaveText(['2','1','3']);
  await capture(page,'live-import');
  await button('额度累加').click();
  await expect(page.locator('article.record')).toContainText('+¥150.00');
  await button('跳过问题行并确认录入').click();
  await expect(page.getByText('已完成录入 · 新增 2 笔')).toBeVisible();
  await upload();
  await expect(page.getByText('共 5 行 · 未变化 2 行')).toBeVisible();
  await button('跳过问题行并确认录入').click();
  await expect(page.getByText('已完成录入 · 新增 0 笔')).toBeVisible();
  await button('会员金额').click();
  const lookup=async()=>{
    await page.getByRole('combobox').fill(customer.name);
    await page.getByRole('option',{name:new RegExp(customer.name)}).click();
    await expect(page.locator('.quota')).toContainText('¥150.00');
  };
  await lookup();
  for(const [name,amount,exceeded] of [['首次反馈','155','5.00'],['再次反馈','8.55','13.55']]){
    await page.getByLabel('活动名称').fill(name);
    await page.getByLabel('金额（元）').fill(amount);
    await button('追加活动').click();
    await expect(page.locator('.quota')).toContainText('超额返还 ¥'+exceeded);
    await expect(page.getByText(name,{exact:true})).toBeVisible();
  }
  await page.reload();
  await lookup();
  await expect(page.locator('.quota')).toContainText('已全部返还');
  await expect(page.locator('.quota')).toContainText('超额返还 ¥13.55');
  await expect(page.locator('article.record')).toHaveCount(2);
  await capture(page,'live-amount');
});
