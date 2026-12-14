import {test,expect,type Page} from '@playwright/test';
import {Document,Packer,Paragraph} from 'docx';
import {session,capture} from './workspace';

const people=[
  {id:'boss',name:'张负责人',role:'FOUNDER',status:'ACTIVE'},
  {id:'person',name:'陈小雨',role:'EMPLOYEE',manager_id:'boss',department:'产品部',department_id:'dept',status:'ACTIVE'},
  {id:'orphan',name:'未配置人员',manager_id:'missing',status:'DISABLED'},
  {id:'cycle1',name:'循环甲',manager_id:'cycle2',status:'ACTIVE'},
  {id:'cycle2',name:'循环乙',manager_id:'cycle1',status:'ACTIVE'},
];
async function setup(page:Page){
  await session(page);
  const state={permitted:true,reads:0,duties:'客户沟通'};
  const files=[{source:'BASIC',id:'basic',title:'员工基本信息表'},{source:'DRAFT',id:'draft',title:'劳动合同'},
    ...['png','pdf','docx'].map(id=>({source:'INTAKE',id,attachmentId:id,title:`归档合同 ${id}`,filename:`陈小雨-原件.${id}`,startsOn:'2026-01-01',endsOn:'2028-12-31'}))];
  await page.addInitScript(()=>{
    const urls=new Set<string>(),create=URL.createObjectURL,revoke=URL.revokeObjectURL;
    URL.createObjectURL=o=>{const url=create(o);urls.add(url);return url};
    URL.revokeObjectURL=url=>{urls.delete(url);revoke(url)};
    Object.assign(window,{activeUrls:urls});
  });
  await page.route('**/api/admin/console/employees**',route=>{
    const url=new URL(route.request().url());
    if(url.pathname.endsWith('/archive')){
      if(!state.permitted)return route.fulfill({status:403,json:{message:'人事权限已撤销'}});
      return route.fulfill({json:{employee:{...people[1],account:'chen',phone:'13912345678',age:31,maskedIdCard:'110***********002X',profile:{secret:'不允许输出'}},duties:state.duties,dutiesVersion:1,files}});
    }
    state.reads++;
    const cursor=Number(url.searchParams.get('cursor'));
    return route.fulfill({json:{items:cursor?people.slice(2):people.slice(0,2),total:people.length,nextCursor:cursor?'5':'2'}});
  });
  await page.route('**/api/profiles/admin',r=>r.fulfill({json:{name:'林管理员',phone:'13900000000'}}));
  await page.route('**/api/hr/employees/person/duties',r=>{
    expect(r.request().postDataJSON().version).toBe(1);
    state.duties=r.request().postDataJSON().duties;
    return r.fulfill({json:{}});
  });
  await page.route('**/api/hr/employees/person/contract-draft',r=>r.fulfill({json:{employee_id:'person',version:1,fields:{employee:'陈小雨',work:'客户沟通',invented:'不允许输出'}}}));
  await page.route('**/api/attachments/*',async r=>{
    expect(r.request().headers().authorization).toBe('Bearer fixture');
    const buffer=r.request().url().endsWith('/docx')?
      await Packer.toBuffer(new Document({sections:[{children:[new Paragraph('保密条款与劳动报酬')]}]})):
      r.request().url().endsWith('/pdf')?Buffer.from('%PDF-1.4\n%%EOF'):
      Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=','base64');
    return r.fulfill({contentType:'application/octet-stream',body:buffer});
  });
  return state;
}

test('默认事项、六项菜单和底部账户入口',async({page})=>{
  await setup(page);await page.goto('/');
  await expect(page).toHaveURL(/\/items$/);
  await expect(page.getByRole('navigation',{name:'工作台导航'}).getByRole('link')).toHaveText(['客户经营','公司重要事项','商城经营','申请与审核','员工管理','线下活动管理']);
  await page.getByRole('button',{name:'打开账户菜单'}).click();
  await page.getByRole('button',{name:'个人信息',exact:true}).click();
  await expect(page.getByRole('dialog')).toContainText('13900000000');
  await page.keyboard.press('Escape');
  await page.getByRole('button',{name:'打开账户菜单'}).click();
  await page.getByRole('button',{name:'修改记录',exact:true}).click();
  await expect(page).toHaveURL(/\/audit$/);
});
test('组织树多页、循环和失联、搜索保留祖先，键盘打开档案并修改职责',async({page})=>{
  const state=await setup(page);await page.goto('/employees');
  await expect(page.getByRole('treeitem',{name:'陈小雨，员工'})).toBeVisible();
  expect(state.reads).toBe(2);
  await expect(page.getByText('上级不在当前目录')).toBeVisible();
  await expect(page.getByText('汇报关系异常').first()).toBeVisible();
  await page.getByRole('button',{name:'全部展开'}).click();
  await expect(page.getByRole('treeitem')).toHaveCount(5);
  await page.getByLabel('搜索员工').fill('陈小雨');
  await expect(page.getByRole('treeitem')).toHaveCount(2);
  await expect(page.getByRole('treeitem').first()).toContainText('上级路径');
  await page.getByRole('treeitem').first().focus();
  await page.keyboard.press('ArrowDown');await page.keyboard.press('Enter');
  const drawer=page.getByRole('dialog',{name:'员工档案'});
  await expect(drawer).toContainText('陈小雨');
  await expect(drawer).toContainText('110***********002X');
  await expect(drawer).not.toContainText('不允许输出');
  await drawer.getByLabel('工作职责').fill('售后跟进');
  await drawer.getByText('保存职责').click();
  await expect(drawer.locator('.sheet')).toContainText('售后跟进');
  await drawer.evaluate(el=>el.scrollTop=el.scrollHeight);
  await expect(drawer.getByRole('button',{name:'下载当前文件'})).toBeInViewport();
  await expect(drawer.getByRole('button',{name:'关闭档案'})).toBeInViewport();
  await drawer.evaluate(el=>el.scrollTop=0);
  await capture(page,'archive');
  await page.keyboard.press('Escape');
  await page.getByRole('button',{name:'列表',exact:true}).click();
  await expect(page.getByRole('button',{name:'查看档案'}).first()).toBeVisible();
});
test('档案深链、草稿、图片缩放和旋转、PDF、Word、文件名和 Blob 生命周期',async({page})=>{
  await setup(page);await page.goto('/employees/person/files');
  const picker=page.getByRole('combobox',{name:'当前文件',exact:true});
  await picker.selectOption('draft');
  await expect(page.locator('.sheet')).toContainText('劳动报酬');
  await expect(page.locator('.sheet')).not.toContainText('不允许输出');
  const count=()=>page.evaluate(()=>(window as any).activeUrls.size);
  await picker.selectOption('png');
  await expect.poll(()=>page.locator('.photo img').evaluate((img:HTMLImageElement)=>img.naturalWidth)).toBe(1);
  await page.getByLabel('放大',{exact:true}).click();await expect(page.getByText('125%')).toBeVisible();
  await page.getByLabel('旋转',{exact:true}).click();
  await expect.poll(count).toBe(1);
  await picker.selectOption('pdf');
  await expect(page.getByTitle('合同 PDF 预览')).toHaveAttribute('src',/^blob:/);
  await expect.poll(count).toBe(1);
  await picker.selectOption('docx');
  await expect(page.locator('.word')).toContainText('保密条款与劳动报酬');
  await expect.poll(count).toBe(0);
  const wait=page.waitForEvent('download');
  await page.getByRole('button',{name:'下载当前文件'}).click();
  expect((await wait).suggestedFilename()).toBe('陈小雨-原件.docx');
  await picker.selectOption('png');
  await expect(page.locator('.photo img')).toBeVisible();
  await page.getByRole('button',{name:'关闭档案'}).click();
  await expect.poll(count).toBe(0);
});
for(const action of ['下载当前文件','打印'])test(`${action}重新校验权限，失权后清除档案`,async({page})=>{
  const state=await setup(page);await page.goto('/employees/person/files');
  await expect(page.locator('.sheet')).toContainText('陈小雨');
  state.permitted=false;
  await page.getByRole('button',{name:action,exact:true}).click();
  await expect(page.getByRole('alert')).toContainText('人事权限已撤销');
  await expect(page.locator('.sheet')).toHaveCount(0);
});
