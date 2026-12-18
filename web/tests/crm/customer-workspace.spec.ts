import { test,expect } from '@playwright/test';
import {session} from '../admin/workspace';

test('客户等级仅两档，多选负责人保留顺序和首位兼容字段',async({page})=>{
  await session(page);
  await page.route('**/api/organization/people?**',r=>r.fulfill({json:{total:2,items:[
    {id:'a',name:'林一',positionLabel:'资深顾问'},{id:'b',name:'林二',positionLabel:'团队负责人'},
  ]}}));
  await page.goto('/items');
  await page.addScriptTag({type:'module',url:'/tests/crm/profile.fixture.ts'});
  const form=page.getByRole('dialog',{name:'新建客户'});
  await form.getByLabel('客户名称').fill('测试客户');
  const tier=form.getByLabel('等级');
  await expect(tier.locator('option')).toHaveText(['普通客户','VIP客户']);
  await expect(tier).toHaveValue('NORMAL');
  await tier.selectOption('VIP');
  const people=form.getByLabel('选择人员');
  await people.selectOption({label:'林一 · 资深顾问'});
  await people.selectOption({label:'林二 · 团队负责人'});
  await form.getByRole('button',{name:'移除林一'}).click();
  await people.selectOption('a');
  const saved=page.waitForRequest('**/api/customers');
  await form.getByRole('button',{name:'保存客户'}).click();
  expect((await saved).postDataJSON()).toMatchObject({tier:'VIP',ownerIds:['b','a'],ownerId:'b'});
});

test('管理员从申请与审核检查跟进附件，驳回必填，通过携带版本',async({page})=>{
  await session(page);
  const title='测试客户 · 电话回访';
  const review={id:'review',kind:'CUSTOMER_FOLLOWUP',status:'PENDING',title,applicant_id:'staff',
    applicant_name:'林一',reviewer_configured:true,reviewer_name:'林管理员',expected_version:3,
    steps:[{id:'step',state:'PENDING',reviewer_id:'admin'}],
    candidate:{title,stage:'电话回访',followUpType:'PHONE',note:'已确认到访时间',attachments:[{id:'photo',filename:'现场.png'}]}};
  const decisions:unknown[]=[];
  await page.route('**/api/admin/console/reviews**',r=>{
    const path=new URL(r.request().url()).pathname;
    if(path.endsWith('/decision')){
      decisions.push(r.request().postDataJSON());
      return r.fulfill({json:{...review,status:'APPROVED'}});
    }
    return r.fulfill({json:path.endsWith('/review')?review:{items:decisions.length?[]:[review],total:decisions.length?0:1,nextCursor:'1'}});
  });
  await page.route('**/api/attachments/photo',r=>r.fulfill({contentType:'image/png',
    body:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=','base64')}));
  await page.goto('/items');
  await page.getByRole('link',{name:'申请与审核',exact:true}).click();
  await expect(page.getByText(title)).toBeVisible();
  await page.getByRole('button',{name:'查看详情'}).click();
  const dialog=page.getByRole('dialog');
  await expect(dialog).toContainText('已确认到访时间');
  await dialog.getByRole('button',{name:'预览'}).click();
  await expect(dialog.getByAltText('现场.png')).toHaveJSProperty('naturalWidth',1);
  await page.screenshot({path:'../output/web-e2e/crm/followup.png'});
  await dialog.getByRole('button',{name:'驳回申请'}).click();
  await expect(page.getByText('请填写驳回原因').first()).toBeVisible();
  expect(decisions).toEqual([]);
  await dialog.getByRole('button',{name:'通过审核'}).click();
  await expect(dialog.getByRole('button',{name:'通过审核'})).toHaveCount(0);
  expect(decisions).toEqual([{approve:true,reason:'',expectedVersion:3}]);
});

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
