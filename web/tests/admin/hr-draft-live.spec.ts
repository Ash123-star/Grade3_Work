import {test,expect} from '@playwright/test';

test('管理账号从员工档案填写未签草稿并回读 @hr-draft-live',async({page},info)=>{
  const target=process.env.VITE_API_TARGET;
  test.skip(!process.env.HR_DRAFT_LIVE_PASSWORD || !/^http:\/\/127\.0\.0\.1:\d+$/.test(target??''),'仅在临时本机服务运行');
  await page.goto('/hr');
  await page.getByLabel('账号',{exact:true}).fill('draft-smoke-admin');
  await page.getByLabel('登录密码',{exact:true}).fill(process.env.HR_DRAFT_LIVE_PASSWORD!);
  await page.getByRole('button',{name:'登录'}).click();
  await page.getByRole('button',{name:'填写合同草稿'}).first().click();
  const legend=page.locator('form[aria-label="未签合同草稿"] legend');
  const text='本地验收 '+info.project.name;
  await page.getByLabel('工作内容及地点').fill(text);
  await page.getByRole('button',{name:'保存草稿'}).click();
  await expect(page.getByRole('status')).toHaveText('草稿已保存，尚未签署');
  const savedVersion=await legend.textContent();
  await page.getByRole('button',{name:'关闭草稿'}).click();
  await page.getByRole('button',{name:'填写合同草稿'}).first().click();
  await expect(legend).toHaveText(savedVersion!);
  await expect(page.getByLabel('工作内容及地点')).toHaveValue(text);
  await expect(page.getByLabel('劳动报酬')).toHaveValue('');
  await expect(page.getByRole('heading',{name:'已归档合同（0）'})).toBeVisible();
});
