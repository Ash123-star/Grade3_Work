import {test,expect,type Page} from '@playwright/test';
import {session,capture} from './workspace';

async function openStudio(page:Page, empty=false){
  await session(page);
  const files=(empty?['风景.png','快递单.png']:['第一份.png','第二份.png','小票.png'])
    .map((filename,index)=>({filename,itemId:`item${index}`,seqNo:index+1,status:'QUEUED'}));
  const validItems=files.slice(0,empty?0:2).map((file,i)=>({
    ...file,status:'VALID',version:3,matchAction:'CREATE_NEW',warnings:[],evidences:{name:'劳动者姓名'},
    ocrExcerpt:`劳动合同原文 ${i+1}`,fields:{
      name:i?'张明':'陈小雨',phone:'13912345678',gender:'女',idCardNumber:'11010519491231002X',
      departmentId:'dept',teamId:'team',managerId:'admin',contractTitle:'劳动合同',startsOn:'2026-01-01',endsOn:'2028-01-01',
    },
  }));
  const ignoredItems=files.slice(validItems.length).map(file=>({...file,status:'IGNORED',rejectReason:'未发现合同信息'}));
  const submitted:string[]=[];
  let uploads=0;
  await page.route('**/api/admin/console/contracts/**',route=>{
    const req=route.request(),path=new URL(req.url()).pathname;
    expect(req.headers().authorization).toBe('Bearer fixture');
    if(path.endsWith('/intake')){
      if(req.method()==='GET')return route.fulfill({json:uploads?[{batchId:'b',status:'REVIEW_READY',
        createdAt:'2026-12-14T02:00:00Z',totalFiles:3,validCount:2,firstFilename:'第一份.png'}]:[]});
      uploads++;
      expect(req.postDataBuffer()?.toString().match(/name="files\[\]"/g)).toHaveLength(files.length);
      return route.fulfill({status:202,json:{batchId:'b',status:'QUEUED',files}});
    }
    if(path.endsWith('/events'))return empty?route.fulfill({status:503}):
      route.fulfill({contentType:'text/event-stream',body:'event:item_progress\ndata:{"itemId":"item0","status":"PARSING"}\n\n'});
    if(path.endsWith('/commit')){
      expect(req.headers()['idempotency-key']).toBeTruthy();
      const {items}=req.postDataJSON();
      expect(items).toHaveLength(1);
      expect(items[0]).toMatchObject({itemId:'item0',version:3,employee:{name:'陈雨'}});
      submitted.push(items[0].itemId);
      return route.fulfill({json:{status:'COMMITTED'}});
    }
    return route.fulfill({json:{batchId:'b',status:'REVIEW_READY',files:[...validItems,...ignoredItems],
      validItems,ignoredItems,ignoredCount:ignoredItems.length,failedCount:0,failedItems:[]}});
  });
  await page.goto('/employees');
  await page.getByRole('button',{name:'录入合同'}).click();
  const dialog=page.getByRole('dialog',{name:'录入合同'});
  const upload=(names:string[])=>dialog.locator('input[type=file]').setInputFiles(
    names.map(name=>({name,mimeType:'image/png',buffer:Buffer.from('fixture')})));
  return {dialog,submitted,upload,names:files.map(file=>file.filename),uploads:()=>uploads};
}

test('刷新后继续审核同一批，不重复上传或保留勾选及修改',async({page})=>{
  const {dialog,upload,names,uploads,submitted}=await openStudio(page);
  await upload(names);
  await dialog.getByLabel('勾选 第一份.png').check();
  await dialog.getByLabel('姓名').fill('临时编辑');
  await page.reload();
  await page.getByRole('button',{name:'录入合同'}).click();
  const resume=dialog.getByRole('button',{name:/继续审核/});
  await expect(resume).toContainText('第一份.png');
  await capture(page,'intake-resume');
  await resume.click();
  await expect(dialog.getByLabel('姓名')).toHaveValue('陈小雨');
  await expect(dialog.getByRole('button',{name:/确认录入/})).toBeDisabled();
  expect(uploads()).toBe(1);
  expect(submitted).toHaveLength(0);
});

test('独立审核每份合同，校验身份证并仅提交勾选的修改',async({page})=>{
  const {dialog,submitted,upload,names}=await openStudio(page);
  await upload(names);
  const confirm=dialog.getByRole('button',{name:/确认录入/});
  await expect(confirm).toBeDisabled();
  await expect(dialog.getByLabel('姓名')).toHaveValue('陈小雨');
  await dialog.getByLabel('姓名').fill('陈雨');
  await dialog.getByRole('button',{name:/第二份/}).click();
  await expect(dialog.getByLabel('姓名')).toHaveValue('张明');
  await expect(dialog).toContainText('劳动合同原文 2');
  await dialog.getByRole('button',{name:/第一份/}).click();
  await dialog.getByLabel('勾选 第一份.png').check();
  await capture(page,'intake');
  await dialog.getByLabel('身份证号').fill('110105194912310021');
  await confirm.click();
  await expect(dialog.getByRole('alert')).toContainText('身份证号');
  expect(submitted).toHaveLength(0);
  await dialog.getByLabel('身份证号').fill('11010519491231002X');
  await confirm.click();
  await expect(page.getByText('已录入 1 份合同')).toBeVisible();
  expect(submitted).toEqual(['item0']);
});

test('拒绝旧版 doc，事件流不可用时回读全忽略结果并重新上传',async({page})=>{
  const {dialog,upload,names}=await openStudio(page,true);
  await upload(['旧合同.doc']);
  await expect(dialog.getByRole('alert')).toContainText('仅支持');
  await upload(names);
  await expect(dialog.getByText('未解析出有效信息')).toBeVisible();
  await dialog.locator('summary').click();
  await expect(dialog.getByText('快递单.png：未发现合同信息')).toBeVisible();
  await dialog.getByText('重新上传').click();
  await expect(dialog.getByText('选择或拖入合同')).toBeVisible();
});
