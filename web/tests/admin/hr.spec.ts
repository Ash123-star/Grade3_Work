import {test,expect} from '@playwright/test';
const identity={id:'hr-user',name:'管理员',role:'ADMIN',status:'ACTIVE',must_change_password:false};

test('合同文件失败可重试，待签与签署严格区分，已签只允许新建修订',async({page})=>{
  let version=1,status='DRAFT',generation='NOT_REQUESTED',requests=0;
  const fields=Object.fromEntries(['employee','employer','term','work','hours','pay','benefits','protection','termination'].map(k=>[k,'合成条款 '+k]));
  await page.route('**/api/**',async route=>{
    const req=route.request(),path=new URL(req.url()).pathname;
    if(path==='/api/auth/login')return route.fulfill({json:{token:'test'}});
    if(path==='/api/auth/me')return route.fulfill({json:identity});
    if(path==='/api/hr/me')return route.fulfill({json:{admin:true,manage:true}});
    if(path==='/api/hr/employees')return route.fulfill({json:[{id:'emp',name:'测试员工',status:'ACTIVE',contract_draft_version:version}]});
    if(path==='/api/hr/contracts')return route.fulfill({json:{items:[],total:0}});
    const root='/api/hr/employees/emp/contract-draft';
    if(path===root+'/generation'){
      if(req.method()==='POST'){requests++;generation=requests===1?'FAILED':'READY';}
      return route.fulfill({json:{version,state:generation}});
    }
    if(path.startsWith(root+'/generation/'))return route.fulfill({contentType:'application/pdf',body:'synthetic file'});
    if(path==='/api/attachments')return route.fulfill({json:{id:'signed-proof'}});
    if(path===root+'/status'){
      const body=req.postDataJSON();expect(body.version).toBe(version);
      if(body.status==='SIGNED'){expect(body.confirmSigned).toBe(true);expect(body.attachmentId).toBe('signed-proof');expect(body.signedOn).toBe('2026-01-01');}
      if(status==='ENDED'&&body.status==='DRAFT')expect(body.newAgreement).toBe(true);
      status=body.status;version++;generation='NOT_REQUESTED';
      return route.fulfill({json:{employee_id:'emp',version,status,fields}});
    }
    if(path===root)return route.fulfill({json:{employee_id:'emp',version,status,fields}});
    return route.fulfill({json:[]});
  });
  await page.goto('/hr');await page.getByLabel('账号',{exact:true}).fill('admin');await page.getByLabel('登录密码',{exact:true}).fill('test');
  await page.getByRole('button',{name:'登录'}).click();await page.getByRole('button',{name:'填写合同草稿'}).click();
  await page.getByRole('button',{name:'生成 DOCX／PDF'}).click();await expect(page.getByText('生成失败，可重试',{exact:true})).toBeVisible();
  await page.getByRole('button',{name:'重试生成合同文件'}).click();await expect(page.getByText('文件已生成',{exact:true})).toBeVisible();
  const download=page.waitForEvent('download');await page.getByRole('button',{name:'下载 PDF',exact:true}).click();expect((await download).suggestedFilename()).toBe('contract-v1.pdf');
  await page.getByLabel('合同类型',{exact:true}).selectOption('FIXED');await page.getByLabel('合同开始日期').fill('2026-01-01');await page.getByLabel('合同结束日期').fill('2027-01-01');
  await page.getByLabel('操作原因',{exact:true}).fill('核对完整');await page.getByRole('button',{name:'核对完整性并转为待签'}).click();
  await expect(page.getByRole('button',{name:'确认已签署并归档'})).toBeDisabled();
  await page.getByLabel('双方签署后的附件').setInputFiles({name:'signed.pdf',mimeType:'application/pdf',buffer:Buffer.from('synthetic proof')});
  await page.getByLabel('实际签署日期').fill('2026-01-01');await page.getByLabel('我已人工确认附件是双方签署后的合同').check();
  await page.getByLabel('操作原因',{exact:true}).fill('核对签署附件');await page.getByRole('button',{name:'确认已签署并归档'}).click();
  await expect(page.getByLabel('劳动报酬')).toBeDisabled();
  await page.getByLabel('操作原因',{exact:true}).fill('确认终止');await page.getByRole('button',{name:'确认合同终止'}).click();
  await page.getByLabel('操作原因',{exact:true}).fill('明确新建修订');await page.getByRole('button',{name:'新建修订草稿（保留原归档）'}).click();
  await expect(page.getByLabel('劳动报酬')).toBeEditable();
});
test('管理员可以分次填写未签草稿，不需要上传附件或填写工资',async({page})=>{
 let version=1;
 const fields:Record<string,string>={employee:'测试员工',employer:'测试公司'};
 await page.route('**/api/**',async route=>{
   const req=route.request(),path=new URL(req.url()).pathname;
   if(path==='/api/auth/login')return route.fulfill({json:{token:'test'}});
   if(path==='/api/auth/me')return route.fulfill({json:identity});
   if(path==='/api/hr/me')return route.fulfill({json:{admin:true,manage:true}});
   if(path==='/api/hr/employees')return route.fulfill({json:[{id:'emp',name:'测试员工',status:'ACTIVE',contract_draft_version:version}]});
   if(path==='/api/hr/contracts')return route.fulfill({json:{items:[],total:0}});
   if(path==='/api/hr/employees/emp/contract-draft'){
     if(req.method()==='PUT'){
       const body=req.postDataJSON();
       if(body.version===1){
         expect(body.fields).toEqual({work:'维护设备'});fields.work='维护设备';version++;
       }else if(body.version===2){
         fields.work='服务器修改';fields.hours='白班';version++;
         return route.fulfill({status:409,json:{code:'VERSION_CONFLICT'}});
       }else{
         expect(body).toEqual({version:3,fields:{work:'人工核对后的岗位'}});fields.work=body.fields.work;version++;
       }
     }
     return route.fulfill({json:{employee_id:'emp',version,status:'DRAFT',fields}});
   }
   return route.fulfill({json:[]});
 });
 await page.goto('/hr');await page.getByLabel('账号',{exact:true}).fill('admin');
 await page.getByLabel('登录密码',{exact:true}).fill('test');await page.getByRole('button',{name:'登录'}).click();
 await page.getByRole('button',{name:'填写合同草稿'}).click();
 await expect(page.getByLabel('劳动报酬')).toHaveValue('');
 await page.getByLabel('工作内容及地点').fill('维护设备');await page.getByRole('button',{name:'保存草稿'}).click();
 await expect(page.getByRole('status')).toHaveText('草稿已保存，尚未签署');
 await expect(page.getByText('未签合同草稿 · v2')).toBeVisible();
 await page.getByRole('button',{name:'关闭草稿'}).click();await page.getByRole('button',{name:'填写合同草稿'}).click();
 await expect(page.getByLabel('工作内容及地点')).toHaveValue('维护设备');
 await page.getByLabel('工作内容及地点').fill('本机暂存');
 await page.getByRole('button',{name:'保存草稿'}).click();
 await expect(page.getByLabel('工作内容及地点')).toHaveValue('本机暂存');
 await expect(page.getByText('工作内容及地点（服务器 v3）：服务器修改')).toBeVisible();
 await expect(page.getByRole('button',{name:'保存草稿'})).toBeDisabled();
 await page.getByRole('button',{name:'已核对差异，继续编辑'}).click();
 await expect(page.getByLabel('工作时间与休假')).toHaveValue('白班');
 await page.getByLabel('工作内容及地点').fill('人工核对后的岗位');
 await page.getByRole('button',{name:'保存草稿'}).click();
 await expect(page.getByText('未签合同草稿 · v4')).toBeVisible();
});
test('旧人事入口跳转但不向非指定管理员加载私有数据',async({page})=>{
 const privateRequests:string[]=[];
 await page.route('**/api/**',async route=>{
   const path=new URL(route.request().url()).pathname;
   if(path==='/api/auth/me')return route.fulfill({json:identity});
   if(path==='/api/auth/login')return route.fulfill({json:{token:'test'}});
   if(path==='/api/hr/me')return route.fulfill({json:{admin:false,manage:false}});
   privateRequests.push(path);await route.fulfill({status:403,json:{}});
 });
 await page.goto('/hr');await page.getByLabel('账号',{exact:true}).fill('reader');await page.getByLabel('登录密码',{exact:true}).fill('test-password');await page.getByRole('button',{name:'登录'}).click();
 await expect(page).toHaveURL(/\/employees\/contracts$/);
 await expect(page.getByRole('alert')).toHaveText('仅管理账号可以访问员工档案');
 await expect(page.getByLabel('工作职责')).toHaveCount(0);expect(privateRequests).toEqual([]);
});
test('未授权账号收到拒绝反馈',async({page})=>{await page.route('**/api/**',async route=>{if(route.request().url().endsWith('/auth/me'))await route.fulfill({json:{...identity,role:'EMPLOYEE'}});else if(route.request().url().endsWith('/auth/login'))await route.fulfill({json:{token:'test'}});else await route.fulfill({status:403,json:{message:'无权访问'}});});await page.goto('/hr');await page.getByLabel('账号',{exact:true}).fill('employee');await page.getByLabel('登录密码',{exact:true}).fill('test');await page.getByRole('button',{name:'登录'}).click();await expect(page.getByRole('alert')).toHaveText('无权访问');await expect(page.getByRole('heading',{name:'已归档合同'})).toHaveCount(0);});

test('首次登录可改密，刷新与原密码错误不提前读取人事数据', async ({ page }) => {
  const initialPassword = 'initial-password';
  const updatedPassword = 'updated-password';
  let changed = false;
  const hrRequests: string[] = [];
  await page.route('**/api/**', async route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    const user = { ...identity, must_change_password: !changed };
    if (path === '/api/auth/me') return route.fulfill({ json: user });
    if (path === '/api/auth/login') {
      expect(request.postDataJSON().password).toBe(changed ? updatedPassword : initialPassword);
      return route.fulfill({ json: { token: changed ? 'active' : 'initial', user } });
    }
    if (path === '/api/auth/password') {
      expect(await request.headerValue('authorization')).toBe('Bearer initial');
      const { oldPassword, newPassword } = request.postDataJSON();
      if (oldPassword !== initialPassword) {
        return route.fulfill({ status: 401, json: { code: 'INVALID_CREDENTIALS', message: '原密码错误' } });
      }
      expect(newPassword).toBe(updatedPassword);
      changed = true;
      return route.fulfill({ json: { reloginRequired: true } });
    }
    if (!path.startsWith('/api/hr/')) return route.fulfill({ status: 404, json: {} });
    hrRequests.push(path);
    expect(await request.headerValue('authorization')).toBe('Bearer active');
    const json = path === '/api/hr/me' ? { admin: true, manage: true }
      : path === '/api/hr/contracts' ? { items: [], total: 0 } : [];
    return route.fulfill({ json });
  });

  await page.goto('/hr');
  const account = page.getByLabel('账号', { exact: true });
  const password = page.getByLabel('登录密码', { exact: true });
  const login = page.getByRole('button', { name: '登录' });
  const passwordHeading = page.getByRole('heading', { name: '设置新的登录密码' });
  await account.fill('staff');
  await password.fill(initialPassword);
  await login.click();
  await expect(passwordHeading).toBeVisible();
  await page.reload();
  await expect(passwordHeading).toBeVisible();
  const oldPassword = page.getByLabel('原密码', { exact: true });
  const newPassword = page.getByLabel('新密码', { exact: true });
  const submit = page.getByRole('button', { name: '修改并重新登录' });
  await oldPassword.fill('incorrect');
  await newPassword.fill(updatedPassword);
  await submit.click();
  await expect(page.getByRole('alert')).toHaveText('原密码错误');
  await expect(oldPassword).toBeVisible();
  expect(hrRequests).toEqual([]);
  await oldPassword.fill(initialPassword);
  await newPassword.fill(updatedPassword);
  await submit.click();
  await expect(page.getByRole('alert')).toHaveText('密码已更新，请重新登录');
  await expect(password).toBeVisible();
  expect(hrRequests).toEqual([]);
  await account.fill('staff');
  await password.fill(updatedPassword);
  await login.click();
  await expect(page.getByRole('heading', { name: '员工档案', exact: true })).toBeVisible();
});

test('合同归档与提醒详情保留历史',async({page},info)=>{
 let saved:Record<string,any>|null=null;
 await page.route('**/api/**',async route=>{
  const path=new URL(route.request().url()).pathname;let data:unknown=path==='/api/auth/me'?identity:{};
  if(path==='/api/auth/login')data={token:'test'};
  else if(path==='/api/hr/me')data={admin:true,manage:true};
  else if(path==='/api/hr/employees')data=[
    {id:'a',name:'管理员甲',business_position:'NONE',duties:'',access:'NONE',status:'ACTIVE',is_admin:true},
    {id:'e',name:'员工甲',department_id:'product',department_name:'产品部',team_id:'service',team_name:'客户服务组',business_position:'NONE',duties:'客户服务',access:'MANAGE',status:'ACTIVE',grant_version:1},
  ];
  else if(path==='/api/attachments')data={id:'file'};
  else if(path==='/api/hr/contracts'&&route.request().method()==='POST') {const b=route.request().postDataJSON();expect(b).not.toHaveProperty('recipients');saved={id:'contract',title:b.title,employee_id:b.employeeId,employee_name:'员工甲',starts_on:b.startsOn,ends_on:b.endsOn,attachment_id:b.attachmentId,version:1};data=saved;}
  else if(path==='/api/hr/contracts')data={items:saved?[saved]:[],total:saved?1:0};
  else if(path==='/api/hr/reminders')data=saved?[{id:'notice',object_id:'contract',title:saved.title,ends_on:saved.ends_on}]:[];
  else if(path==='/api/hr/contracts/contract')data=saved;
  else if(path.endsWith('/history'))data=[{version:1,snapshot:saved}];
  await route.fulfill({json:data});
 });
 await page.goto('/hr');await page.getByLabel('账号',{exact:true}).fill('manager');await page.getByLabel('登录密码',{exact:true}).fill('test');await page.getByRole('button',{name:'登录'}).click();
 const adminCard = page.getByRole('article').filter({ has: page.getByRole('heading', { name: '管理员甲' }) });
 await expect(adminCard).toBeVisible();
 await expect(page.getByLabel('合同权限')).toHaveCount(0);
 await page.getByRole('button',{name:'归档合同',exact:true}).click();
 const picker=page.getByRole('group',{name:'合同归属员工组织树',exact:true});
 await expect(picker.getByRole('button',{name:'员工甲',exact:true})).toBeHidden();
 await picker.locator('summary').filter({hasText:'产品部'}).click();
 await picker.locator('summary').filter({hasText:'客户服务组'}).click();
 await picker.getByRole('button',{name:'员工甲',exact:true}).click();
 await page.getByLabel('搜索合同归属员工').fill('不存在的员工');await expect(picker.getByText('暂无匹配员工')).toBeVisible();
 await expect(page.getByText('已选：员工甲',{exact:true})).toBeVisible();
 await page.getByLabel('合同名称').fill('劳动合同测试');await page.getByLabel('开始日期').fill('2026-11-01');await page.getByLabel('到期日期').fill('2027-11-01');
 await page.getByLabel('合同专用附件').setInputFiles({name:'contract.pdf',mimeType:'application/pdf',buffer:Buffer.from('test fixture')});await expect(page.getByText('附件已就绪',{exact:true})).toBeVisible();await expect(page.getByLabel('提醒接收人（可多选）')).toHaveCount(0);await page.getByRole('button',{name:'保存合同',exact:true}).click();await expect(page.getByRole('status')).toHaveText('合同已归档');await expect(page.getByRole('dialog')).toHaveCount(0);
 const reminder = page.getByRole('button',{name:'劳动合同测试 · 到期日 2027-11-01'});
 await reminder.click();
 const details = page.getByRole('heading',{name:'合同详情：劳动合同测试'});
 await expect(details).toBeFocused();
 await expect(details).toBeInViewport();
 await expect(page.getByText('版本 1 · 劳动合同测试 · 2026-11-01 至 2027-11-01')).toBeVisible();
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);await page.screenshot({path:`../output/phase2-hr-${info.project.name}.png`,fullPage:true});
 await page.getByRole('button', { name: '关闭详情' }).click();
 await expect(details).toHaveCount(0);
 await expect(reminder).toBeFocused();
});

test('刷新遇到非JSON失权响应清除合同资料',async({page})=>{
 let denied=false;
 await page.route('**/api/**',async route=>{const path=new URL(route.request().url()).pathname;if(denied){await route.fulfill({status:403,contentType:'text/html',body:'Forbidden'});return;}
 let data:unknown=path==='/api/auth/me'?identity:{};if(path==='/api/auth/login')data={token:'test'};else if(path==='/api/hr/me')data={admin:true,manage:true};else if(path==='/api/hr/employees')data=[];else if(path==='/api/hr/reminders')data=[];else if(path==='/api/hr/contracts')data={items:[{id:'secret',title:'私有合同',starts_on:'2026-01-01',ends_on:'2027-01-01'}],total:1};await route.fulfill({json:data});});
 await page.goto('/hr');await page.getByLabel('账号',{exact:true}).fill('reader');await page.getByLabel('登录密码',{exact:true}).fill('test');await page.getByRole('button',{name:'登录'}).click();await expect(page.getByText('私有合同',{exact:true})).toBeVisible();denied=true;await page.getByRole('button',{name:'刷新',exact:true}).click();await expect(page.getByText('私有合同',{exact:true})).toHaveCount(0);await expect(page.getByRole('alert')).toBeVisible();
});

test('退出中止慢请求，不恢复旧会话合同', async ({ page }) => {
  let notifyRequested!: () => void;
  let release!: () => void;
  const requested = new Promise<void>(resolve => notifyRequested = resolve);
  const paused = new Promise<void>(resolve => release = resolve);
  let logoutAuthorization: string | null = null;
  await page.route('**/api/**', async route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path === '/api/auth/login') {
      return route.fulfill({ json: { token: 'slow-session' } });
    }
    if (path === '/api/auth/me') return route.fulfill({json:identity});
    if (path === '/api/auth/logout') {
      logoutAuthorization = await request.headerValue('authorization');
      return route.fulfill({ json: {} });
    }
    if (path === '/api/hr/me') {
      return route.fulfill({ json: { admin: true, manage: true } });
    }
    if (path === '/api/hr/contracts') {
      notifyRequested();
      await paused;
      await route.fulfill({
        json: { items: [{ id: 'old', title: '旧会话合同' }], total: 1 },
      }).catch(() => {});
      return;
    }
    await route.fulfill({ json: [] });
  });

  await page.goto('/hr');
  await page.getByLabel('账号', { exact: true }).fill('reader');
  await page.getByLabel('登录密码', { exact: true }).fill('test');
  await page.getByRole('button', { name: '登录' }).click();
  try {
    await Promise.race([requested, page.waitForRequest('**/api/hr/contracts?*')]);
    await page.getByRole('button',{name:'打开账户菜单'}).click();await page.getByRole('button', { name: '退出登录', exact: true }).click();
  } finally {
    release();
  }
  await expect.poll(() => logoutAuthorization).toBe('Bearer slow-session');
  await expect(page.getByRole('button', { name: '登录' })).toBeEnabled();
  await expect(page.getByText('旧会话合同')).toHaveCount(0);
  expect(await page.evaluate(() => sessionStorage.getItem('workpanel-token'))).toBeNull();
});

test('合同修订加载期间禁止编辑旧表单', async ({ page }) => {
  let resume!: () => void;
  const paused = new Promise<void>(resolve => resume = resolve);
  const contract = { id: 'contract', title: '已归档合同', employee_id: 'e', starts_on: '2026-01-01',
    ends_on: '2027-01-01', attachment_id: 'file', recipients: ['e'], version: 1 };
  await page.route('**/api/**', async route => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/auth/me') return route.fulfill({json:identity});
    if (path === '/api/auth/login') return route.fulfill({ json: { token: 'test' } });
    if (path === '/api/hr/me') return route.fulfill({ json: { admin:true, manage: true } });
    if (path === '/api/hr/contracts/contract') {
      await paused;
      return route.fulfill({ json: contract });
    }
    if (path === '/api/hr/contracts') return route.fulfill({ json: { items: [contract], total: 1 } });
    return route.fulfill({ json: [] });
  });
  await page.goto('/hr');
  await page.getByLabel('账号', { exact: true }).fill('manager');
  await page.getByLabel('登录密码', { exact: true }).fill('test');
  await page.getByRole('button', { name: '登录' }).click();
  const title = page.getByLabel('合同名称');
  const edit = page.getByRole('button', { name: '修订', exact: true });
  try {
    await edit.click();
    await expect(title).toHaveCount(0);
    await expect(edit).toBeDisabled();
  } finally {
    resume();
  }
  const formTitle = page.getByRole('heading', { name: '修订合同' });
  await expect(formTitle).toBeFocused();
  await expect(formTitle).toBeInViewport();
  await expect(title).toBeEditable();
  await expect(title).toHaveValue(contract.title);
  await page.getByRole('button', { name: '取消', exact: true }).click();
  await expect(edit).toBeFocused();
  await expect(title).toHaveCount(0);
});
