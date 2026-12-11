import { expect, test, type Page } from '@playwright/test';

const customer = { id: 'customer-1', name: '山茶文化', kind: 'ENTERPRISE', phone: '13812345678', wechat: 'old-wx', version: 4,
  contacts: [{ id: 'contact-1', name: '梁女士', decisionRole: 'DECISION_MAKER', isPrimary: true, email: 'contact@example.com' }],
};
const entry = { id: 'entry-1', title: '沟通偏好', content: '上午联系', version: 1 };
const review = {
  id: 'review-1', target_id: customer.id, reason: '客户确认换号', applicant_id: 'employee',
  applicant_name: '员工甲', reviewer_id: 'manager', status: 'PENDING', expected_version: 4,
  candidate: { changes: { wechat: 'new-wx' } }, before_value: { changes: { wechat: 'old-wx' } },
  display_references: { customers: { [customer.id]: '客户 #customer-1' } }, steps: [],
};

async function fixture(page: Page, identity: 'founder' | 'employee' | 'manager' | 'admin', mustChange = false) {
  const requests: { url: URL; method: string; body?: any }[] = [];
  const user = { id: identity, name: '测试账号', role: identity === 'founder' ? 'FOUNDER' : identity === 'admin' ? 'ADMIN' : 'EMPLOYEE', status: 'ACTIVE', must_change_password: mustChange };
  const projected = ['founder','admin'].includes(identity) ? customer : { id: customer.id, name: customer.name, wechat: customer.wechat };
  let version = 4, reviewStatus = 'PENDING', progress: object[] = [], entries = [entry];
  const windows: object[] = [];
  await page.route('**/api/**', async route => {
    const request = route.request(), url = new URL(request.url()), method = request.method();
    const body = request.headers()['content-type']?.includes('application/json') ? request.postDataJSON() : undefined;
    requests.push({ url, method, body });
    const respond = (json: unknown, status = 200) => route.fulfill({ json, status });
    if (url.pathname === '/api/auth/login') return respond({ token: 'crm-test', user });
    if (url.pathname === '/api/auth/me') return respond(user);
    if (request.headers().authorization !== 'Bearer crm-test') return respond({}, 401);
    if (url.pathname === '/api/organization/people') return respond({ items: [{ id: 'employee', name: '员工甲', status: 'ACTIVE', department_id:'service',department_name:'客户服务部',team_id:'service-team',team_name:'客户一组' }], total: 1 });
    if (url.pathname === '/api/customers') {
      if (method === 'POST') return body.confirmDuplicate ? respond(customer, 201) : respond({ code: 'CUSTOMER_POSSIBLE_DUPLICATE', message: '疑似重复客户' }, 409);
      return respond({ items: [projected], total: 21, nextCursor: Number(url.searchParams.get('cursor')) ? null : '20' });
    }
    if (url.pathname.endsWith('/export')) return route.fulfill({ contentType: 'text/csv', body: '客户名称\n山茶文化' });
    if (url.pathname.endsWith('/imports/template')) return route.fulfill({ contentType: 'application/octet-stream', body: 'template' });
    if (url.pathname.endsWith('/imports/preview')) return respond({
      id: 'preview', filename: 'customers.csv', invalid: 1,
      rows: [{ row: 2, status: 'READY', body: { name: customer.name } }, { row: 3, status: 'INVALID', message: '名称不能为空' }],
    });
    if (url.pathname.endsWith('/imports/preview/confirm')) return respond({ imported: 1, duplicate: 0, invalid: 1 });
    if (url.pathname === `/api/customers/${customer.id}`) return respond({
      customer: projected, entries, progress, expectedVersion: version, editableFields: identity === 'admin' ? [] : ['wechat'],
      canAppendProgress: identity !== 'admin', editableEntryIds: identity === 'admin' ? [] : [entry.id],
    });
    if (url.pathname === '/api/customers/discovery') return respond({ items: [{ id: 'unshared', name: '未分享客户' }], total: 1 });
    if (url.pathname.endsWith('/access-requests')) return respond({ reviewId: 'access', reviewerConfigured: false }, 202);
    if (url.pathname.endsWith('/service-team')) return respond({ version: 0 });
    if (url.pathname.endsWith('/entries') && method === 'POST') {
      entries = [...entries, { id: 'new-entry', version: 1, ...body }];
      return respond(entries.at(-1), 201);
    }
    if (url.pathname.endsWith('/grants')) return respond([]);
    if (url.pathname.endsWith('/sharing')) {
      if (method === 'GET') return respond(windows);
      if (body.version !== version) return respond({ code: 'VERSION_CONFLICT' }, 409);
      windows.push({ ...body, id: String(++version), recipientName: '员工甲' });
      return respond({ version }, 201);
    }
    if (url.pathname.endsWith('/progress')) { progress = [{ ...body, id: 'progress-1' }]; return respond({ id: 'progress-1' }, 201); }
    if (url.pathname.endsWith('/change-requests')) return respond({ reviewId: review.id }, 202);
    if (url.pathname === '/api/reviews') return respond({ items: [{ ...review, status: reviewStatus }], total: 1 });
    if (url.pathname.endsWith('/decision')) { reviewStatus = body.approve ? 'APPROVED' : 'REJECTED'; return respond({}); }
    if (url.pathname === `/api/reviews/${review.id}`) return respond({ ...review, status: reviewStatus });
    return respond({}, 404);
  });
  return requests;
}

async function logIn(page: Page, path = '/crm', account = 'fixture.account', password = 'Fixture-password') {
  await page.goto(path);
  await page.getByLabel('账号', { exact: true }).fill(account);
  await page.getByLabel('登录密码', { exact: true }).fill(password);
  await page.getByRole('button', { name: '登录', exact: true }).click();
}

test('标签被并发更新后必须重新选择，以服务器版本提交绑定',async({page})=>{
  await fixture(page,'founder');
  let version=2,bound=false;
  const writes:unknown[]=[];
  await page.route('**/api/customers/customer-1/task-labels',r=>r.fulfill({json:[{id:'label',category:'项目',name:'接待',version,bound}]}));
  await page.route('**/api/customers/customer-1/task-labels/label',r=>{
    writes.push(r.request().postDataJSON());version++;
    if(writes.length===1)return r.fulfill({status:409,json:{code:'VERSION_CONFLICT'}});
    bound=true;return r.fulfill({json:{version}});
  });
  await logIn(page);
  await page.getByRole('button',{name:'管理任务标签绑定'}).click();
  await page.getByLabel('当前结果中的客户').selectOption(customer.id);
  const choice=page.getByLabel('公司任务标签'),save=page.getByRole('button',{name:'绑定标签',exact:true});
  await choice.selectOption('label');await save.click();
  await expect(page.getByRole('alert')).toContainText('请重新选择');
  await expect(save).toBeDisabled();
  await choice.selectOption('label');await save.click();
  await expect(page.getByRole('status')).toHaveText('已绑定');
  expect(writes).toEqual([{version:2,bound:true},{version:3,bound:true}]);
});

test('员工关联任务分页入口只读并从原任务接口读取内容', async ({page})=>{
  await fixture(page,'employee');
  await page.route('**/api/customers/customer-1/tasks?*',r=>r.fulfill({json:{items:[{id:'t1',title:'合成接待任务',phase:'RECEIVED',ownerName:'员工甲',deadline:'2026-12-10T10:00:00Z'}],total:1,nextCursor:null}}));
  await page.route('**/api/tasks/t1',r=>r.fulfill({json:{id:'t1',title:'合成接待任务',participants:[{name:'员工甲'}],fields:{content:'核对接待名单'},deadline:'2026-12-10T10:00:00Z'}}));
  await logIn(page,`/crm/customers/${customer.id}?tab=tasks`);
  await expect(page.getByRole('cell',{name:'进行中'})).toBeVisible();
  await page.getByRole('button',{name:'合成接待任务'}).click();
  await expect(page.getByText('核对接待名单')).toBeVisible();
  await expect(page.getByRole('button',{name:/派发任务|绑定标签|新建任务/})).toHaveCount(0);
});

test('创始人确认疑似重复建档，新分享保留同一员工已有范围', async ({ page }) => {
  const calls = await fixture(page, 'founder'); await logIn(page);
  await page.getByRole('button', { name: '新建客户' }).click();
  await page.getByLabel('客户名称', { exact: true }).fill(customer.name);
  await page.getByRole('button', { name: '保存客户' }).click();
  await expect(page.getByRole('link', { name: /查看已有客户/ })).toBeVisible();
  await page.getByRole('button', { name: '确认仍新建' }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(customer.name);
  await page.getByRole('link', { name: '补充条目' }).click();
  await page.getByRole('button', { name: '新增条目' }).click();
  await page.getByLabel('标题').fill('服务偏好');
  await page.getByLabel('内容').fill('预约前电话确认');
  await page.getByRole('button', { name: '保存条目' }).click();
  await expect(page.getByText('预约前电话确认')).toBeVisible();
  await page.getByRole('link', { name: '逐项授权' }).click();
  const sharing = page.getByRole('region', { name: '资料分享' });
  const peopleTree=sharing.getByRole('group',{name:'选择人员组织树',exact:true});
  await expect(peopleTree.getByRole('button',{name:'员工甲',exact:true})).toBeHidden();
  await peopleTree.locator('summary').filter({hasText:'客户服务部'}).click();
  await peopleTree.locator('summary').filter({hasText:'客户一组'}).click();
  await peopleTree.getByRole('button',{name:'员工甲',exact:true}).click();
  await sharing.getByLabel('搜索人员').fill('不存在的同事');
  await expect(sharing.getByText('已选：员工甲',{exact:true})).toBeVisible();
  await sharing.getByLabel('搜索人员').fill('');
  await expect(sharing.getByRole('combobox',{name:'选择人员'})).toHaveCount(0);
  await sharing.getByRole('button', { name: '基础联络预设' }).click();
  await sharing.getByLabel('共享原因').fill('联系客户');
  await sharing.getByRole('button', { name: '保存授权' }).click();
  await expect(page.getByRole('status')).toContainText('授权已保存');
  await sharing.getByRole('checkbox', { name: entry.title }).check();
  await sharing.getByLabel('共享原因').fill('了解沟通偏好');
  await sharing.getByRole('button', { name: '保存授权' }).click();
  await expect.poll(() => calls.filter(r => r.url.pathname.endsWith('/sharing') && r.method === 'POST').map(r => r.body.resources)).toEqual([
    ['field:name', 'field:phone', 'field:email'], ['entry:entry-1'],
  ]);
  await expect(page.getByRole('button', { name: '撤销全部授权' })).toHaveCount(0);
});

test('并发修改保留草稿，显式核对后才按新版本提交', async ({page})=>{
  await fixture(page,'employee');
  let version=4;
  const writes:unknown[]=[];
  await page.route('**/api/customers/customer-1',route=>route.fulfill({json:{
    customer:{id:customer.id,name:customer.name,wechat:version===4?'原微信':'同事更新的微信'},
    expectedVersion:version,editableFields:['wechat'],entries:[],progress:[],
  }}));
  await page.route('**/api/customers/customer-1/change-requests',route=>{
    writes.push(route.request().postDataJSON());
    if(writes.length===1){version=5;return route.fulfill({status:409,json:{code:'VERSION_CONFLICT'}})}
    return route.fulfill({status:202,json:{reviewId:'review-2'}});
  });
  await logIn(page,'/crm/customers/customer-1');
  await page.getByRole('button',{name:'申请修改资料'}).click();
  const dialog=page.getByRole('dialog');
  await dialog.getByLabel('微信号').fill('我的草稿');
  await dialog.getByLabel('修改理由').fill('客户确认');
  await dialog.getByRole('button',{name:'提交审核'}).click();
  await expect(dialog.getByText('服务器：同事更新的微信')).toBeVisible();
  await expect(dialog.getByLabel('微信号')).toHaveValue('我的草稿');
  await expect(dialog.getByRole('button',{name:'提交审核'})).toBeDisabled();
  await dialog.getByRole('button',{name:'已核对，继续编辑'}).click();
  await dialog.getByRole('button',{name:'提交审核'}).click();
  await expect(dialog).toHaveCount(0);
  expect(writes).toEqual([4,5].map(expectedVersion=>({expectedVersion,changeType:'PROFILE',reason:'客户确认',changes:{wechat:'我的草稿'}})));
});

test('授权到期立即关闭编辑并在重查未返回时清理资料',async({page})=>{
  await fixture(page,'employee');
  await page.clock.install();
  let loaded=false;
  let release!:()=>void;
  const pending=new Promise<void>(resolve=>{release=resolve});
  await page.route('**/api/customers/customer-1',async route=>{
    if(loaded){await pending;await route.fulfill({status:404,json:{message:'无权限'}});return}
    loaded=true;
    await route.fulfill({json:{customer:{id:customer.id,name:customer.name,wechat:'到期后不可见'},editableFields:['wechat'],expectedVersion:4,entries:[],progress:[],accessCheckedAt:'2026-12-06T00:00:00Z',nextAccessChangeAt:'2026-12-06T00:10:00Z'}});
  });
  try{
    await logIn(page,'/crm/customers/customer-1');
    await page.getByRole('button',{name:'申请修改资料'}).click();
    await expect(page.getByRole('dialog').getByLabel('微信号')).toHaveValue('到期后不可见');
    await page.clock.fastForward('10:01');
    await expect(page.getByRole('dialog')).toHaveCount(0);
    await expect(page.getByText('到期后不可见')).toHaveCount(0);
  }finally{release()}
  await expect(page.getByText('无权限',{exact:true})).toBeVisible();
});

test('从名称目录申请只读权限，无需打开客户详情', async ({ page }) => {
  const calls = await fixture(page, 'employee'); await logIn(page);
  await page.getByRole('button', { name: '申请访问客户' }).click();
  await page.getByRole('button', { name: /未分享客户/ }).click();
  await page.getByRole('checkbox', { name: '微信号', exact: true }).check();
  await page.getByLabel('申请原因').fill('准备客户回访');
  await page.getByRole('button', { name: '提交读取申请' }).click();
  await expect(page.getByRole('status')).toContainText('等待配置审核人');
  expect(calls.find(r => r.url.pathname.endsWith('/access-requests'))?.body).toEqual({
    resources: ['field:wechat'], endsAt: null, reason: '准备客户回访',
  });
  expect(calls.some(r => r.url.pathname.endsWith('/customers/unshared'))).toBe(false);
});

test('客户表格预检、确认和当前筛选导出', async ({ page }) => {
  const calls = await fixture(page, 'founder'); await logIn(page, '/crm/import');
  const template = page.waitForEvent('download');
  await page.getByRole('button', { name: '下载标准模板' }).click();
  expect((await template).suggestedFilename()).toBe('客户导入模板.xlsx');
  await page.getByLabel('客户表格').setInputFiles({
    name: 'customers.csv', mimeType: 'text/csv', buffer: Buffer.from('客户名称\n山茶文化'),
  });
  await expect(page.getByRole('cell', { name: '可导入', exact: true })).toBeVisible();
  await expect(page.getByRole('cell', { name: '无效', exact: true })).toBeVisible();
  await expect(page.getByText('名称不能为空')).toBeVisible();
  await expect(page.getByRole('button', { name: '确认导入' })).toBeDisabled();
  await page.getByRole('checkbox', { name: '跳过无效行仅导入可用行' }).check();
  await page.getByRole('button', { name: '确认导入' }).click();
  await expect(page.getByRole('status')).toContainText('已导入 1 位');
  await page.getByRole('link', { name: '客户管理', exact: true }).click();
  await page.getByLabel('关键词').fill('山茶');
  await page.getByRole('button', { name: '查询' }).click();
  await page.getByLabel('导出格式').selectOption('csv');
  const exported = page.waitForEvent('download');
  await page.getByRole('button', { name: '导出当前筛选' }).click();
  expect((await exported).suggestedFilename()).toBe('客户资料.csv');
  expect(calls.find(r => r.url.pathname.endsWith('/export'))?.url.searchParams.get('search')).toBe('山茶');
});

test('目录翻页与详情返回保留已应用筛选', async ({ page }) => {
  const calls = await fixture(page, 'founder'); await logIn(page, '/crm?search=山茶');
  await expect(page.getByLabel('等级')).toBeVisible();
  await page.getByLabel('等级').selectOption('GOLD');
  await page.getByRole('button', { name: '查询' }).click();
  await page.getByLabel('关键词').fill('未提交');
  await page.getByRole('button', { name: '下一页' }).click();
  await expect(page.getByLabel('关键词')).toHaveValue('山茶');
  await expect.poll(() => calls.some(({url}) => url.pathname === '/api/customers'
    && url.searchParams.get('cursor') === '20' && url.searchParams.get('search') === '山茶'
    && url.searchParams.get('tier') === 'GOLD')).toBe(true);
  await page.getByRole('link', { name: /山茶文化/ }).click();
  const contact = page.getByRole('article').filter({ has: page.getByRole('heading', { name: '梁女士' }) });
  await expect(contact).toContainText('主联系人');
  await expect(contact).toContainText('决策人');
  await page.getByRole('link', { name: '跟进记录' }).click();
  await page.getByRole('link', { name: '客户目录', exact: true }).click();
  await expect(page.getByLabel('关键词')).toHaveValue('山茶');
  await expect(page.getByLabel('等级')).toHaveValue('GOLD');
  await expect(page.getByRole('button', { name: '上一页' })).toBeVisible();
});

test('客户资料抽屉实时检查格式并聚焦首个无效字段', async ({ page }) => {
  const calls = await fixture(page, 'founder'); await logIn(page);
  await page.getByRole('button', { name: '新建客户' }).click();
  const dialog = page.getByRole('dialog', { name: '新建客户' });
  await dialog.getByLabel('联系电话').fill('123');
  await expect(dialog.getByLabel('联系电话')).toHaveJSProperty('validationMessage', '请输入有效的电话');
  await dialog.getByRole('button', { name: '保存客户' }).click();
  await expect(dialog.getByLabel('客户名称')).toBeFocused();
  await dialog.getByLabel('客户名称').fill(customer.name);
  await dialog.getByRole('button', { name: '保存客户' }).click();
  await expect(dialog.getByLabel('联系电话')).toBeFocused();
  expect(calls.filter(r => r.url.pathname === '/api/customers' && r.method === 'POST')).toHaveLength(0);
  page.once('dialog', d => d.dismiss());
  await page.keyboard.press('Escape');
  await expect(dialog).toBeVisible();
  page.once('dialog', d => d.accept());
  await dialog.getByRole('button', { name: '取消' }).click();
  await expect(dialog).toBeHidden();
});

test('员工仅见授权字段，记录跟进与提交最小修改', async ({ page }) => {
  const calls = await fixture(page, 'employee'); await logIn(page, `/crm/customers/${customer.id}`);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(customer.name);
  await expect(page.getByText(customer.phone)).toHaveCount(0);
  await expect(page.getByText('contact@example.com')).toHaveCount(0);
  await expect(page.getByRole('button', { name: '编辑资料' })).toHaveCount(0);
  await page.getByRole('button', { name: '申请修改资料' }).click();
  await page.getByLabel('微信号').fill('new-wx');
  await page.getByLabel('修改理由').fill(review.reason);
  await page.getByRole('button', { name: '提交审核' }).click();
  await expect(page.getByText('申请已提交，正式资料尚未改变')).toBeVisible();
  expect(calls.find(r => r.url.pathname.endsWith('/change-requests'))?.body.changes).toEqual({ wechat: 'new-wx' });
  await page.getByRole('link', { name: '跟进记录' }).click();
  await page.getByLabel('跟进方式').selectOption('PHONE');
  await page.getByLabel('阶段').fill('服务回访');
  await page.getByLabel('跟进内容').fill('已回访');
  await page.getByRole('button', { name: '保存跟进' }).click();
  await expect(page.getByText('已回访')).toBeVisible();
  expect(calls.find(r => r.url.pathname.endsWith('/progress'))?.body.followUpType).toBe('PHONE');
});

test('分派的客户审核人只看审核差异，驳回须填原因', async ({ page }) => {
  const calls = await fixture(page, 'manager'); await logIn(page, '/crm/reviews');
  await page.getByRole('button', { name: /客户确认换号/ }).click();
  await expect(page.getByText('old-wx')).toBeVisible();
  await expect(page.getByText('new-wx')).toBeVisible();
  await expect(page.getByText(customer.name)).toHaveCount(0);
  await expect(page.getByText(customer.phone)).toHaveCount(0);
  await page.getByRole('button', { name: '驳回', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('驳回须填写原因');
  await page.getByLabel('审核意见').fill('请核对号码');
  await page.getByRole('button', { name: '驳回', exact: true }).click();
  await expect(page.getByRole('button', { name: /已驳回/ })).toBeVisible();
  expect(calls.find(r => r.url.pathname.endsWith('/decision'))?.body).toMatchObject({ approve: false, expectedVersion: 4, reason: '请核对号码' });
});

test('首次改密前不读取客户资料', async ({ page }) => {
  const calls = await fixture(page, 'employee', true); await logIn(page);
  await expect(page.getByRole('heading', { name: '设置新的登录密码' })).toBeVisible();
  expect(calls.filter(r => r.url.pathname.startsWith('/api/customers'))).toEqual([]);
});

for (const width of [390, 320]) test(`${width}px 目录和客户详情无横向溢出`, async ({ page }) => {
  await page.setViewportSize({ width, height: 850 });
  await fixture(page, 'founder'); await logIn(page);
  const fit = async () => expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await expect(page.getByRole('heading', { name: '客户目录' })).toBeVisible();
  await page.getByLabel('关键词').fill('山茶');
  await page.getByRole('button', { name: '查询' }).click();
  await fit();
  await page.getByRole('link', { name: /山茶文化/ }).scrollIntoViewIfNeeded();
  await expect(page.getByRole('link', { name: /山茶文化/ })).toBeInViewport();
  await page.screenshot({ path: `../output/crm-evidence/目录-${width}.png`, fullPage: true });
  await page.getByRole('link', { name: /山茶文化/ }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(customer.name);
  await fit();
  await page.screenshot({ path: `../output/crm-evidence/详情-${width}.png`, fullPage: true });
});

test('真实 HTTP 员工提审、客户主负责人批准和档案回读 @crm-live', async ({ page }) => {
  const founder = process.env.CRM_E2E_FOUNDER;
  const employee = process.env.CRM_E2E_EMPLOYEE;
  const manager = process.env.CRM_E2E_MANAGER;
  const password = process.env.COMMERCE_E2E_PASSWORD;
  const localTarget = /^http:\/\/127\.0\.0\.1:\d+$/.test(process.env.VITE_API_TARGET ?? '');
  test.skip(!founder || !employee || !manager || !password || !localTarget, '需要隔离本地 API 的三种 CRM 角色账号');

  const suffix = Date.now().toString();
  const name = 'CRM 联调客户 ' + suffix;
  const oldWechat = 'before-' + suffix;
  const newWechat = 'after-' + suffix;
  const reason = '客户确认更新微信 ' + suffix;
  const hiddenPhone = '13812345678';
  const signIn = async (account: string, path = '/crm') => {
    if (page.url() !== 'about:blank') {
      await page.getByRole('button',{name:'打开账户菜单'}).click();await page.getByRole('button', { name: '退出登录', exact: true }).click();
    }
    await logIn(page, path, account, password!);
  };

  await signIn(founder!);
  await page.getByRole('button', { name: '新建客户' }).click();
  await page.getByLabel('客户名称', { exact: true }).fill(name);
  await page.getByLabel('联系电话', { exact: true }).fill(hiddenPhone);
  await page.getByLabel('微信号', { exact: true }).fill(oldWechat);
  await page.getByRole('button', { name: '保存客户' }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name);
  const detail = new URL(page.url()).pathname;
  await page.getByRole('link', { name: '逐项授权' }).click();
  async function identity(account: string) {
    const res = await page.request.post('/api/auth/login', { data: { account, password } });
    expect(res.ok()).toBe(true);
    return (await res.json()).user;
  }
  const lead = await identity(manager!), bound = await identity(founder!), recipient = await identity(employee!);
  const choosePerson = async (group: ReturnType<Page['getByRole']>, user: {id:string; name:string}) => {
    await group.getByLabel('搜索人员').fill(user.name);
    await group.getByRole('group',{name:'选择人员组织树',exact:true}).getByRole('button',{name:user.name,exact:true}).click();
  };
  await choosePerson(page.getByRole('group', {name:'主负责人', exact:true}), lead);
  await choosePerson(page.getByRole('group', {name:'授权创始人', exact:true}), bound);
  await page.getByLabel('配置原因').fill('配置客户审核责任人');
  await page.getByRole('button', {name:'保存服务团队'}).click();
  await expect(page.getByText('服务团队已保存')).toBeVisible();
  const sharing = page.getByRole('region', {name:'资料分享'});
  for (const user of [lead, recipient]) {
    await choosePerson(sharing, user);
    await sharing.getByRole('checkbox', { name: '客户名称', exact: true }).check();
    await sharing.getByRole('checkbox', { name: '微信号', exact: true }).check();
    await sharing.getByLabel('共享原因').fill('回访客户');
    const granted = page.waitForResponse(r => r.url().endsWith('/sharing') && r.request().method() === 'POST');
    await sharing.getByRole('button', { name: '保存授权' }).click();
    expect((await granted).ok()).toBe(true);
  }

  await signIn(employee!, detail);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name);
  await expect(page.getByText(hiddenPhone)).toHaveCount(0);
  await page.getByRole('button', { name: '申请修改资料' }).click();
  await page.getByLabel('微信号').fill(newWechat);
  await page.getByLabel('修改理由').fill(reason);
  const submission = page.waitForResponse(r => r.url().endsWith('/change-requests') && r.request().method() === 'POST');
  await page.getByRole('button', { name: '提交审核' }).click();
  const {reviewId} = await (await submission).json();
  expect(typeof reviewId).toBe('string');
  await expect(page.getByText('申请已提交，正式资料尚未改变')).toBeVisible();
  await expect(page.getByText(oldWechat, { exact: true })).toBeVisible();

  await signIn(manager!, '/crm/reviews');
  await page.getByRole('button', { name: new RegExp(reason) }).click();
  await expect(page.getByText(oldWechat, { exact: true })).toBeVisible();
  await expect(page.getByText(newWechat, { exact: true })).toBeVisible();
  await expect(page.getByText(hiddenPhone)).toHaveCount(0);
  const approved = page.waitForResponse(r => r.url().endsWith('/decision') && r.request().method() === 'POST');
  await page.getByRole('button', { name: '通过并更新客户' }).click();
  expect((await approved).ok()).toBe(true);
  await expect(page.getByRole('button', { name: new RegExp(reason) })).toHaveCount(0);

  await signIn(employee!, detail);
  await expect(page.getByText(newWechat, { exact: true })).toBeVisible();
  await expect(page.getByText(oldWechat, { exact: true })).toHaveCount(0);
  await expect(page.getByText(hiddenPhone)).toHaveCount(0);
  const history = page.waitForResponse(r => r.url().endsWith('/change-requests') && r.request().method() === 'GET');
  await page.getByRole('link', { name: '修改申请' }).click();
  const record = (await (await history).json()).find((row: {id:string}) => row.id === reviewId);
  expect(record).toMatchObject({id: reviewId, status:'APPROVED'});
  expect(JSON.stringify(record)).not.toContain(hiddenPhone);
  await expect(page.getByRole('button', { name: /已通过.*资料修改申请/ })).toBeVisible();
});


for(const width of [1440,390])test(`会员金额按已确认实付和权益兑现展示，精确保留小数及流水失权清除 ${width}`,async({page})=>{
 await page.setViewportSize({width,height:900});await fixture(page,'employee');let permitted=true;
 const payload=()=>({customer:{...customer,source:'SALON'},entries:[],progress:[],expectedVersion:4,memberValueEnabled:true,
  ...(permitted?{memberValue:{total:'9007199254740993.12',used:'200.01',balance:'9007199254740793.11'},canReadMemberHistory:true}:{})});
 await page.route('**/api/customers/customer-1',route=>route.fulfill({json:payload()}));
 await page.route('**/api/commerce/member-value/customer-1/entries?*',route=>permitted?route.fulfill({json:[{id:'entry',kind:'DEBIT',amount:'200.01',businessAt:'2026-12-01T00:00:00Z',actorName:'经办人',balanceAfter:'9007199254740793.11',detail:{content:'沙龙权益兑现'}}]}):route.fulfill({status:403,json:{message:'授权已失效'}}));
 await logIn(page,'/crm/customers/customer-1');
 await expect(page.getByText('9,007,199,254,740,993.12 元',{exact:true})).toBeVisible();await expect(page.getByText('累计已兑现权益金额',{exact:true})).toBeVisible();
 await expect(page.getByText('获客渠道',{exact:true})).toBeVisible();
 await page.getByRole('button',{name:'查看权益流水'}).click();await expect(page.getByRole('dialog',{name:'会员权益流水'})).toContainText('沙龙权益兑现');
 await page.screenshot({path:`../output/frontend-feedback/member-value-${width}.png`});
 await page.keyboard.press('Escape');permitted=false;await page.getByRole('button',{name:'查看权益流水'}).click();
 await expect(page.getByRole('dialog')).toHaveCount(0);await expect(page.getByText('9,007,199,254,740,993.12 元',{exact:true})).toHaveCount(0);
 await expect(page.getByText(/暂无可展示的金额/)).toBeVisible();
});

test('只有流水授权时不展示余额且读取申请在弹层内提交',async({page})=>{
 await fixture(page,'employee');
 await page.route('**/api/customers/customer-1',r=>r.fulfill({json:{customer,entries:[],progress:[],memberValueEnabled:true,canReadMemberHistory:true}}));
 await page.route('**/api/commerce/member-value/customer-1/entries?*',r=>r.fulfill({json:[{id:'entry',kind:'DEBIT',amount:'20.00',businessAt:'2026-12-01T00:00:00Z',detail:{content:'已兑现服务'}}]}));
 await logIn(page,'/crm/customers/customer-1');await expect(page.getByText('累计确认会员实付',{exact:true})).toHaveCount(0);
 await page.getByRole('button',{name:'查看权益流水'}).click();await expect(page.getByText('已兑现服务',{exact:true})).toBeVisible();await expect(page.getByText(/变动后余额/)).toHaveCount(0);
 await page.keyboard.press('Escape');await page.getByRole('link',{name:'客户目录',exact:true}).click();await page.getByRole('button',{name:'申请访问客户',exact:true}).click();
 await page.getByRole('button',{name:'未分享客户 · unshared'}).click();const panel=page.getByRole('dialog',{name:'未分享客户 · 申请只读资料'});await expect(panel).toBeInViewport();
 await panel.getByRole('checkbox',{name:'客户名称',exact:true}).check();await panel.getByLabel('申请原因').fill('核对资料');await panel.getByRole('button',{name:'提交读取申请'}).click();await expect(panel).toHaveCount(0);
});


for(const width of [1440,390])test(`管理员客户管理不显示员工申请入口且沿用服务端可见结果 ${width}`,async({page})=>{
 await page.setViewportSize({width,height:1000});const requests=await fixture(page,'admin');await logIn(page);
 await expect(page.getByRole('heading',{name:'客户管理',exact:true})).toBeVisible();await expect(page.getByRole('heading',{name:'我跟踪的客户',exact:true})).toHaveCount(0);
 await expect(page.getByRole('button',{name:'申请访问客户',exact:true})).toHaveCount(0);await expect(page.getByRole('link',{name:'山茶文化'})).toBeVisible();
 await page.getByLabel('关键词',{exact:true}).fill('山茶');await page.getByRole('button',{name:'查询',exact:true}).click();await page.getByRole('button',{name:'下一页',exact:true}).click();
 await expect.poll(()=>requests.filter(r=>r.url.pathname==='/api/customers'&&r.url.searchParams.get('cursor')==='20').length).toBe(1);
 const calls=requests.filter(r=>r.url.pathname==='/api/customers');expect(calls.at(-1)!.url.searchParams.get('search')).toBe('山茶');expect(calls.every(r=>!r.url.searchParams.has('ownerId'))).toBe(true);
 expect(requests.filter(r=>r.url.pathname.includes('/discovery')||r.url.pathname.includes('/access-requests')||r.url.pathname.endsWith('/sharing'))).toHaveLength(0);
 await page.screenshot({path:`../output/frontend-feedback/admin-customers-${width}.png`,fullPage:true});expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
});

for(const width of [1440,390])test(`管理员全量客户可筛选导出及查看详情但不新增写入口 ${width}`,async({page})=>{
 await page.setViewportSize({width,height:1000});const requests=await fixture(page,'admin');await logIn(page);
 await expect(page.getByRole('button',{name:/新建客户|管理任务标签绑定/})).toHaveCount(0);
 await page.getByRole('combobox',{name:'选择人员',exact:true}).selectOption('employee');await page.getByRole('button',{name:'查询',exact:true}).click();
 await expect.poll(()=>requests.filter(r=>r.url.pathname==='/api/customers').at(-1)?.url.searchParams.get('ownerId')).toBe('employee');
 const download=page.waitForEvent('download');await page.getByRole('button',{name:'导出当前筛选'}).click();await download;
 expect(requests.find(r=>r.url.pathname==='/api/customers/export')?.url.searchParams.get('ownerId')).toBe('employee');
 await page.getByRole('link',{name:/山茶文化/}).click();await expect(page.getByText('13812345678',{exact:true})).toBeVisible();await expect(page.getByText('梁女士',{exact:true})).toBeVisible();
 await expect(page.getByRole('button',{name:/编辑资料|申请修改资料/})).toHaveCount(0);await expect(page.getByRole('link',{name:/记录跟进|逐项授权/})).toHaveCount(0);
 await page.getByRole('link',{name:/^补充条目/}).click();await expect(page.getByText('上午联系',{exact:true})).toBeVisible();await expect(page.getByRole('button',{name:/新增条目|提议新增|修改条目/})).toHaveCount(0);
 await page.screenshot({path:`../output/frontend-feedback/admin-all-customers-${width}.png`,fullPage:true});expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
 expect(requests.filter(r=>r.method!=='GET'&&!r.url.pathname.startsWith('/api/auth/'))).toHaveLength(0);
});
