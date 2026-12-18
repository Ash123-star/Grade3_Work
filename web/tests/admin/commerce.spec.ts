import {test,expect} from '@playwright/test';
import {session,capture} from './workspace';

test('商城订单模板下载，问题行导出、按客户累加和确认',async({page})=>{
  await session(page);
  let valid=2,confirmed=0;
  await page.route('**/api/commerce/imports/**',route=>{
    const req=route.request(),path=new URL(req.url()).pathname;
    if(path.endsWith('/template')||path.endsWith('/skipped-export'))return route.fulfill({body:'sheet'});
    if(path.endsWith('/confirm')){
      expect(req.headers()['idempotency-key']).toBeTruthy();
      expect(req.postDataJSON()).toEqual({skipInvalid:true});
      confirmed++;
    }else{
      expect(path).toMatch(/\/sheets\/preview$/);
      expect(req.headers()['content-type']).toContain('multipart/form-data');
    }
    return route.fulfill({json:{id:'batch',applied:valid,
      summary:{validRows:valid,totalRows:valid+3,skippedRows:3,unchangedRows:0,affectedCustomers:valid?1:0},
      customerAccumulations:[{customerName:'林墨轩',customerId:'lin',orderCount:2,addedAmount:'200',previousQuota:'20',newQuota:'220',orderIds:['A','B']}],
      skippedDetails:['未找到客户','缺少订单号','金额无效'].map((reason,i)=>({row:i+4,reason,fields:[['B','A','D'][i]],rawCustomerRef:'001',externalOrderId:`C${i}`}))}});
  });
  await page.goto('/commerce');
  const segment=page.getByRole('navigation',{name:'商城经营'});
  await expect(segment.getByRole('button')).toHaveText(['会员金额','文件导入']);
  await segment.getByText('文件导入').click();
  const download=async (name:string,filename:string)=>{
    const wait=page.waitForEvent('download');
    await page.getByRole('button',{name}).click();
    expect((await wait).suggestedFilename()).toBe(filename);
  };
  await download('下载商城订单导入模板','商城订单导入模板.xlsx');
  await expect(page.getByText(/会员编号留空的订单/)).toBeVisible();
  await capture(page,'order-template');
  const upload=(name:string)=>page.locator('input[type=file]').setInputFiles({name,mimeType:'text/csv',buffer:Buffer.from('资料')});
  await upload('资料.doc');
  await expect(page.getByRole('alert')).toContainText('XLSX 或 CSV');
  await upload('资料.csv');
  await expect(page.locator('article.record')).toHaveCount(3);
  await expect(page.locator('article.record').first()).toContainText('第 4 行 · B');
  await download('导出问题行','问题行.xlsx');
  await capture(page,'import');
  await page.getByRole('button',{name:'额度累加'}).click();
  await expect(page.locator('article.record')).toContainText('林墨轩 · 2 笔');
  await expect(page.locator('article.record')).toContainText('¥20.00 → ¥220.00');
  await page.getByRole('button',{name:/确认录入/}).click();
  await expect(page.getByRole('status')).toContainText('新增 2 笔');
  expect(confirmed).toBe(1);
  valid=0;
  await upload('空.csv');
  await expect(page.getByText('没有可导入的订单')).toBeVisible();
  await expect(page.getByRole('button',{name:/确认录入/})).toHaveCount(0);
});
