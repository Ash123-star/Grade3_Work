import { expect, test, type Page } from '@playwright/test';

const receipt = {
  id: 'batch-demo',
  sha256: 'a'.repeat(64),
  importedAt: '2026-11-24T09:30:00+08:00',
  members: { applied: 1, unchanged: 0, stale: 0 },
  orders: { applied: 1, unchanged: 0, stale: 0 },
};
const sample = {
  externalOrderId: 'OVERVIEW-DEMO-20261125-O23',
  externalMemberId: 'OVERVIEW-DEMO-20261125-M01',
  status: 'PAID',
  currency: 'CNY',
  amount: '12345.6789',
  orderedAt: '2026-11-24T09:20:00+08:00',
  sourceUpdatedAt: '2026-11-24T09:30:00+08:00',
  importId: receipt.id,
  sourceRow: 1,
};
const admin = { id: 'admin', name: '管理员', role: 'ADMIN', status: 'ACTIVE', must_change_password: false };

async function fillLogin(page: Page, account: string, password: string, path = '/commerce', overview = true) {
  await page.goto(path);
  await page.getByLabel('账号', { exact: true }).fill(account);
  await page.getByLabel('登录密码').fill(password);
  await page.getByRole('button', { name: '登录' }).click();
  if(overview && path.startsWith('/commerce'))await page.getByRole('button',{name:'经营概览',exact:true}).click();
}

async function mockCommerce(page: Page, forbidden = false) {
  let imported = 0;
  const requests: URL[] = [];
  await page.route('**/api/**', async route => {
    const url = new URL(route.request().url());
    if (url.pathname === '/api/auth/login') {
      await route.fulfill({ json: { token: 'test-session', user: admin } });
    } else if (url.pathname === '/api/auth/me') {
      await route.fulfill({ json: admin });
    } else if (url.pathname === '/api/hr/me') {
      await route.fulfill({json:{admin:true,manage:true}});
    } else if (url.pathname.startsWith('/api/admin/console/')) {
      const list = /\/(?:employees|priorities|history|reviews)$/.test(url.pathname);
      await route.fulfill({ json: list ? { items: [], total: 0, nextCursor: 0 } : [] });
    } else if (forbidden) {
      await route.fulfill({ status: 401, json: { message: '登录已失效', traceId: 'test-scope' } });
    } else if (url.pathname === '/api/commerce/member-value-audit/accounts') {
      await route.fulfill({json:{items:[],total:0,nextCursor:null}});
    } else if (url.pathname === '/api/commerce/overview') {
      await route.fulfill({ json: { orderCount: imported ? 1 : 0, groups: imported
        ? [{ orderCount: 1, status: 'PAID', currency: 'CNY', amount: sample.amount }] : [] } });
    } else if (url.pathname === '/api/commerce/orders') {
      requests.push(url);
      await route.fulfill({ json: { items: imported ? [sample] : [], total: imported ? 1 : 0, nextCursor: null } });
    } else if (url.pathname === '/api/commerce/orders/export') {
      requests.push(url);
      await route.fulfill({ contentType:'text/csv',body:'订单编号,金额\n'+sample.externalOrderId+',12345.6789' });
    } else if (url.pathname === '/api/commerce/members') {
      await route.fulfill({ json: { items: [{ externalMemberId: sample.externalMemberId, customerId:'crm-customer', customerName:'山茶会员客户', level: '金卡',
        status: 'ACTIVE', joinedAt: '2026-11-01', expiresAt: '2027-10-31' }], total: 1, nextCursor: null } });
    } else if (url.pathname === '/api/commerce/imports') {
      if (route.request().postData()?.includes('invalid')) {
        await route.fulfill({ status: 400, json: { message: '金额须为非负十进制字符串', section: 'orders',
          row: 2, field: 'amount', traceId: 'test-row' } });
      } else {
        await route.fulfill({ json: { ...receipt, replayed: imported++ > 0 } });
      }
    } else if (url.pathname === '/api/commerce/imports/' + receipt.id) {
      await route.fulfill({ json: { ...receipt, replayed: false } });
    } else if (url.pathname === '/api/commerce/imports/orders/template') {
      await route.fulfill({ body: 'xlsx fixture', contentType: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' });
    } else if (url.pathname === '/api/commerce/imports/orders/preview') {
      await route.fulfill({ json: { id: 'preview-1', filename: 'orders.csv', ready: imported ? 0 : 1, unchanged: imported ? 1 : 0, stale: 0, replayed: imported > 0, importId: imported ? receipt.id : undefined, invalid: 1, conflict: 0, rows: [
        { row: 2, externalOrderId: sample.externalOrderId, status: 'READY' },
        { row: 3, externalOrderId: 'bad', status: 'INVALID', field: 'amount', reason: '金额无效' },
      ] } });
    } else if (url.pathname === '/api/commerce/imports/orders/preview-1/confirm') {
      expect(route.request().postDataJSON()).toEqual({ skipInvalid: true });
      expect(route.request().headers()['idempotency-key']).toBeTruthy();
      imported++;
      await route.fulfill({ json: { importId: receipt.id, applied: 1, unchanged: 0, stale: 0, skipped: 1 } });
    } else {
      await route.fulfill({ status: 404, json: { message: '测试地址不存在' } });
    }
  });
  return requests;
}

test('默认表格导入：下载模板、预检纠错、确认后查看批次', async ({ page }) => {
  const requests = await mockCommerce(page); await fillLogin(page, 'admin', 'test-password');
  await page.getByRole('button', { name: '文件导入', exact: true }).click();
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: /下载标准订单模板/ }).click();
  expect((await download).suggestedFilename()).toBe('商城订单导入模板.xlsx');
  await page.getByLabel('订单表格').setInputFiles({ name: 'orders.csv', mimeType: 'text/csv', buffer: Buffer.from('externalOrderId\n123') });
  await expect(page.getByText('金额无效', { exact: false })).toBeVisible();
  const confirm = page.getByRole('button', { name: '确认导入' });
  await expect(confirm).toBeDisabled();
  await page.getByRole('checkbox', { name: '跳过问题行并仅导入可用行' }).check();
  await confirm.click();
  await expect(page.getByText(/写入 1.*跳过 1/)).toBeVisible();
  await page.getByRole('button', { name: '查看本批订单' }).click();
  await expect.poll(() => requests.some(url => url.searchParams.get('importId') === receipt.id)).toBe(true);
});

test('会员原表只读核对，同单金额不累加，失权后清除结果', async ({page})=>{
  await mockCommerce(page);
  let allowed=true;
  await page.route('**/api/commerce/imports/member-orders/preview',route=>allowed
    ?route.fulfill({json:{sourceRows:2,orders:[{orderId:'0000123',rows:[2,3],products:['年卡','实物'],userName:'合成用户',
      paidAmount:'10000.00',openingUsed:'2000.00',orderState:'完成',paymentState:'已支付',issues:['多商品订单须确认会员实付分摊']}]}})
    :route.fulfill({status:403,json:{message:'无原表读取权限'}}));
  await fillLogin(page,'admin','test-password');
  await page.getByRole('button',{name:'文件导入',exact:true}).click();
  const mode=page.getByLabel('表格类型');
  await expect(mode).toHaveValue('standard');
  await mode.selectOption('member');
  const input=page.getByLabel('会员订单原表',{exact:true});
  const file={name:'会员.csv',mimeType:'text/csv',buffer:Buffer.from('订单编号\n0000123')};
  await input.setInputFiles(file);
  const table=page.getByRole('region',{name:'会员订单核对'});
  for(const value of ['2、3','0000123','10000.00','2000.00','多商品订单须确认会员实付分摊'])
    await expect(table.getByRole('cell',{name:value,exact:true})).toBeVisible();
  await expect(page.getByRole('button',{name:'确认导入'})).toHaveCount(0);
  allowed=false;
  await input.setInputFiles(file);
  await expect(page.getByRole('alert')).toContainText('无原表读取权限');
  await expect(table).toHaveCount(0);
  await mode.selectOption('standard');
  await expect(page.getByLabel('订单表格')).toBeVisible();
  await expect(page.getByRole('alert')).toHaveCount(0);
});

test('商城导入回执、条件保留和金额来源', async ({ page }) => {
  const requests = await mockCommerce(page);
  await fillLogin(page, 'admin', 'test-password');
  await expect(page.getByText('没有符合条件的订单。')).toBeVisible();

  await page.getByRole('button', { name: '文件导入', exact: true }).click();
  const sheet = {name:'orders.csv',mimeType:'text/csv',buffer:Buffer.from('externalOrderId,amount\nexample,12.34')};
  await page.getByLabel('订单表格').setInputFiles(sheet);
  await page.getByRole('checkbox', {name:'跳过问题行并仅导入可用行'}).check();
  await page.getByRole('button', {name:'确认导入'}).click();
  await expect(page.getByRole('heading', {name:'导入完成'})).toBeVisible();
  await page.getByLabel('订单表格').setInputFiles(sheet);
  await expect(page.getByText(/检测到相同文件重放/)).toBeVisible();
  await expect(page.getByRole('button', {name:'确认导入'})).toBeDisabled();

  await page.getByRole('button', { name: '经营概览', exact: true }).click();
  const from = page.getByRole('combobox', { name: '开始日期' });
  const to = page.getByRole('combobox', { name: '结束日期' });
  await expect(from).toHaveAttribute('placeholder', '选择开始日期');
  await expect(to).toHaveAttribute('placeholder', '选择结束日期');
  await to.fill('2026-11-24');
  await to.press('Enter');
  await from.fill('2026-11-25');
  await from.press('Enter');
  await expect(page.getByRole('alert')).toHaveText('结束日期不能早于开始日期。');
  const previousOrderRequests = requests.length;
  await page.getByRole('button', { name: '查询', exact: true }).click();
  expect(requests).toHaveLength(previousOrderRequests);
  await from.fill('2026-11-24');
  await from.press('Enter');
  await expect(page.getByRole('alert')).toHaveCount(0);
  await page.getByLabel('订单原编号').fill(sample.externalOrderId);
  const beforeSearch = requests.length;
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await expect.poll(() => requests.length).toBeGreaterThan(beforeSearch);
  const detailBtn = page.getByRole('button', { name: '查看 1 笔明细' });
  await expect(detailBtn).toBeEnabled();
  await detailBtn.press('Enter');
  await expect(page.getByRole('heading', { name: '订单明细' })).toBeFocused();
  expect(requests.at(-1)?.searchParams.get('from')).toBe('2026-11-24');
  expect(requests.at(-1)?.searchParams.get('to')).toBe('2026-11-24');
  expect(requests.at(-1)?.searchParams.get('externalOrderId')).toBe(sample.externalOrderId);
  expect(requests.at(-1)?.searchParams.get('status')).toBe('PAID');
  expect(requests.at(-1)?.searchParams.get('currency')).toBe('CNY');
  await page.setViewportSize({width:320,height:844});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);
  await page.getByLabel('导出格式').selectOption('csv');
  // 未点击查询的表单变更不能改变已展示的导出范围。
  await page.getByLabel('订单原编号').fill('unsaved-filter');
  const download=page.waitForEvent('download');
  await page.getByRole('button',{name:'导出当前筛选'}).click();
  expect((await download).suggestedFilename()).toBe('商城订单.csv');
  expect(requests.at(-1)?.pathname).toBe('/api/commerce/orders/export');
  expect(requests.at(-1)?.searchParams.get('externalOrderId')).toBe(sample.externalOrderId);
  expect(requests.at(-1)?.searchParams.get('status')).toBe('PAID');
  expect(requests.at(-1)?.searchParams.get('currency')).toBe('CNY');
  await expect(page.getByRole('cell', { name: /人民币 12,345\.6789/ })).toBeVisible();
  const order = page.getByRole('rowheader').filter({ hasText: '演示订单 20261125-23' });
  await expect(order.getByText(sample.externalOrderId, { exact: true })).not.toBeVisible();
  await order.getByText('演示订单 20261125-23', { exact: true }).press('Enter');
  await expect(order.getByText(sample.externalOrderId, { exact: true })).toBeVisible();
  await page.getByRole('button', { name: '批次 · 第 1 条' }).click();
  await expect(page.getByText(receipt.sha256)).toBeVisible();
});

test('订单切换等待期间保留表格，返回全部订单恢复原页', async ({ page }) => {
  await mockCommerce(page);
  const allOrders = Array.from({ length: 24 }, (_, index) => ({
    ...sample,
    externalOrderId: '商城订单-' + (index + 1),
    status: index >= 22 ? 'CANCELLED' : 'PAID',
    sourceRow: index + 1,
  }));
  let finishDrill!: () => void;
  const waitForDrill = new Promise<void>(resolve => { finishDrill = resolve; });
  let failNextDrill = false;
  await page.route(/\/api\/commerce\/(?:overview|orders)(?:\?|$)/, async route => {
    const url = new URL(route.request().url());
    if (url.pathname.endsWith('/overview')) {
      await route.fulfill({ json: { orderCount: allOrders.length, groups: [
        { orderCount: 2, status: 'CANCELLED', currency: 'CNY', amount: '99.00' },
        { orderCount: 22, status: 'PAID', currency: 'CNY', amount: '690.00' },
      ] } });
      return;
    }
    const status = url.searchParams.get('status');
    if (status) await waitForDrill;
    if (status && failNextDrill) {
      failNextDrill = false;
      await route.fulfill({ status: 503, json: { message: '商城明细暂时无法加载' } });
      return;
    }
    const items = status ? allOrders.filter(order => order.status === status) : allOrders;
    const offset = Number(url.searchParams.get('cursor') ?? 0);
    const end = offset + Number(url.searchParams.get('limit'));
    await route.fulfill({ json: {
      items: items.slice(offset, end), total: items.length, nextCursor: end < items.length ? String(end) : null,
    } });
  });

  await fillLogin(page, 'admin', 'test-password', '/commerce?customerId=crm-customer');
  const pager = page.getByRole('navigation', { name: '订单分页' });
  const rows = page.getByRole('region', { name: '商城订单' }).getByRole('rowheader');
  const heading = page.getByRole('heading', { name: '订单明细' });
  await expect(pager).toContainText('共 24 笔 · 第 1/3 页');
  await expect(rows).toHaveCount(10);
  await expect(pager.getByRole('button', { name: '上一页' })).toBeDisabled();
  await pager.getByRole('button', { name: '下一页' }).click();
  await expect(pager).toContainText('第 2/3 页');
  await expect(rows.first()).toHaveText('商城订单-11');

  const sectionTop = () => heading.evaluate(element => element.getBoundingClientRect().top + window.scrollY);
  const originalTop = await sectionTop();
  const drill = page.getByRole('button', { name: '查看 2 笔明细' });
  const started = page.waitForRequest(request => {
    const url = new URL(request.url());
    return url.pathname === '/api/commerce/orders' && url.searchParams.get('status') === 'CANCELLED';
  });
  try {
    await drill.click();
    const params = new URL((await started).url()).searchParams;
    expect(params.get('currency')).toBe('CNY');
    expect(params.get('customerId')).toBe('crm-customer');
    expect(params.get('limit')).toBe('10');
    await expect(rows).toHaveCount(10);
    await expect(rows.first()).toHaveText('商城订单-11');
    await expect(drill).toHaveAttribute('aria-pressed', 'false');
    expect(await sectionTop()).toBeCloseTo(originalTop, 1);
  } finally {
    finishDrill();
  }

  await expect(rows).toHaveCount(2);
  await expect(heading).toBeFocused();
  await expect(drill).toHaveAttribute('aria-pressed', 'true');
  const back = page.getByRole('button', { name: '返回全部订单' });
  await expect(back).toBeInViewport({ ratio: 0.95 });
  await back.click();
  await expect(pager).toContainText('共 24 笔 · 第 2/3 页');
  await expect(rows.first()).toHaveText('商城订单-11');
  await expect(drill).toHaveAttribute('aria-pressed', 'false');
  await pager.getByRole('button', { name: '下一页' }).click();
  await expect(pager).toContainText('第 3/3 页');
  await expect(rows).toHaveCount(4);
  await expect(pager.getByRole('button', { name: '下一页' })).toBeDisabled();

  failNextDrill = true;
  await drill.click();
  await expect(page.getByRole('alert')).toHaveText('商城明细暂时无法加载');
  await expect(pager).toContainText('第 3/3 页');
  await expect(rows).toHaveCount(4);
  await page.getByRole('button', { name: '重试' }).click();
  await expect(rows).toHaveCount(2);
});

test('商城会员用中文显示示例编号，原号可展开', async ({ page }) => {
  await mockCommerce(page);
  await fillLogin(page, 'admin', 'test-password');
  await page.getByRole('button', { name: '商城会员', exact: true }).click();
  const member = page.getByRole('cell').filter({ hasText: '演示会员 01' });
  await expect(member).toBeVisible();
  await expect(member.getByText(sample.externalMemberId, { exact: true })).not.toBeVisible();
  await member.getByText('演示会员 01', { exact: true }).click();
  await expect(member.getByText(sample.externalMemberId, { exact: true })).toBeVisible();
});

test('商城沿用后台布局与登录，可往返全部既有栏目', async ({ page }) => {
  await mockCommerce(page);
  await fillLogin(page, 'admin', 'test-password', '/');
  await expect(page.getByRole('heading', { name: '公司重要事项', exact: true })).toBeVisible();

  const nav = page.getByRole('navigation', { name: '工作台导航' });
  const commerce = nav.getByRole('link', { name: '商城经营' });
  for (const section of ['公司重要事项', '申请与审核', '员工管理']) {
    await commerce.click();
    await expect(page).toHaveURL(/\/commerce$/);
    await expect(commerce).toHaveAttribute('aria-current', 'page');
    await expect(page.getByRole('heading', { name: '会员金额' })).toBeVisible();
    await nav.getByRole('link', { name: section, exact: true }).click();
    await expect(page.getByRole('heading', { name: section, exact: true })).toBeVisible();
    await expect(nav.getByRole('link', { name: section, exact: true })).toHaveAttribute('aria-current', 'page');
  }
  await page.getByRole('button',{name:'打开账户菜单'}).click();await page.getByRole('button',{name:'修改记录',exact:true}).click();await expect(page.getByRole('heading',{name:'修改记录',exact:true})).toBeVisible();
  expect(await page.evaluate(() => sessionStorage.getItem('workpanel-token'))).toBe('test-session');
});

test('商城导入异常可定位且 320px 页面无横向溢出', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 700 });
  await mockCommerce(page);
  await fillLogin(page, 'admin', 'test-password');
  await page.getByRole('button', { name: '文件导入', exact: true }).click();
  await page.route('**/api/commerce/imports/orders/preview', route => route.fulfill({status:400,json:{message:'金额须为非负十进制字符串',section:'orders',row:2,field:'amount',traceId:'test-row'}}));
  await page.getByLabel('订单表格').setInputFiles({
    name:'invalid.csv',mimeType:'text/csv',buffer:Buffer.from('externalOrderId,amount\nwrong,-1'),
  });
  await expect(page.getByRole('alert')).toContainText('订单列表 · 第 2 条 · 金额');
  await expect(page.getByRole('alert')).toContainText('test-row');
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(320);
});

test('商城授权失效时清理业务界面并回到登录', async ({ page }) => {
  await mockCommerce(page, true);
  await fillLogin(page, 'admin', 'test-password', '/commerce', false);
  await expect(page.getByRole('heading', { name: '登录潘多拉工作台' })).toBeVisible();
  await expect(page.getByRole('alert')).toContainText('登录已失效');
  await expect(page.getByRole('navigation', { name: '商城经营' })).toHaveCount(0);
  await expect(page.getByRole('navigation', { name: '工作台导航' })).toHaveCount(0);
  expect(await page.evaluate(() => sessionStorage.getItem('workpanel-token'))).toBeNull();
});

test('会员原表真实服务核对后经营概览不变 @member-sheet-live', async ({page},testInfo)=>{
  const password=process.env.HR_DRAFT_LIVE_PASSWORD;
  test.skip(!password || !/^http:\/\/127\.0\.0\.1:\d+$/.test(process.env.VITE_API_TARGET??''),'仅在隔离的本机服务运行');
  await fillLogin(page,'draft-smoke-admin',password!);
  await expect(page.getByRole('heading',{name:'经营概览'})).toBeVisible();
  const token=await page.evaluate(()=>sessionStorage.getItem('workpanel-token'));
  const headers={Authorization:`Bearer ${token}`};
  const overview=async()=>{
    const res=await page.request.get('/api/commerce/overview',{headers});
    expect(res.ok()).toBeTruthy();
    return (await res.json()).orderCount;
  };
  const before=await overview();
  await page.getByRole('button',{name:'文件导入',exact:true}).click();
  await page.getByLabel('表格类型').selectOption('member');
  const download=page.waitForEvent('download');
  await page.getByRole('button',{name:'下载会员订单原表'}).click();
  expect((await download).suggestedFilename()).toBe('会员订单原表.xlsx');
  const template=await page.request.get('/api/commerce/imports/member-orders/template?format=csv',{headers});
  expect(template.ok()).toBeTruthy();
  const row='1,合成客户,2026/1/2,,2000,0,0,000000000000000000001,代收人,,合成私有地址,,,,会员,10000,10000,完成,已支付,2026/1/2';
  await page.getByLabel('会员订单原表',{exact:true}).setInputFiles({name:'source.csv',mimeType:'text/csv',
    buffer:Buffer.from((await template.text()).trimEnd()+'\n'+row+'\n'+row.replace(',会员,',',实物,'))});
  const result=page.getByRole('region',{name:'会员订单核对'});
  for(const text of ['2、3','000000000000000000001','10000.00','2000.00','多商品订单须确认会员实付分摊'])
    await expect(result.getByRole('cell',{name:text,exact:true})).toBeVisible();
  await expect(page.getByText('合成私有地址')).toHaveCount(0);
  if(process.env.MEMBER_LEDGER_SEEDED==='1'){
    const id='ledger-'+testInfo.project.name;
    // Replace the preview with a distinct source order for each real customer.
    await page.getByLabel('会员订单原表',{exact:true}).setInputFiles({name:'member.csv',mimeType:'text/csv',
      buffer:Buffer.from((await template.text()).trimEnd()+'\n'+row.replace('000000000000000000001',id).replace(',,2000,',',,,')+'\n'+row.replace('合成客户','其他来源用户').replace('000000000000000000001','other-'+id))});
    await expect(page.getByRole('button',{name:'核对客户并入账'})).toHaveCount(0);
    await page.getByLabel('来源用户组').selectOption('合成客户');
    await page.getByRole('button',{name:'核对客户并入账'}).click();
    await page.getByLabel('客户名称',{exact:true}).fill(id);
    await page.getByRole('button',{name:'查找客户'}).click();
    await page.getByLabel('目标客户').selectOption(id);
    await page.getByRole('combobox',{name:id+' · 会员',exact:true}).selectOption('member');
    await page.getByLabel('人工核对客户累计已省与期限').check();
    await page.getByLabel('核实的累计已省（元）').fill('2000');
    await page.getByLabel('核实的会员到期日（未知留空）').fill('2026-01-02');
    await page.getByLabel('核对依据',{exact:true}).fill('合成完整历史已核对');
    await page.getByLabel('数据截止及核对说明').fill('合成完整历史');
    await page.getByRole('checkbox',{name:/已核对本组/}).check();
    await page.getByRole('button',{name:'确认会员权益入账'}).click();
    await expect(page.getByText(/新增 1 笔；余额 8000.00 元/)).toBeVisible();
    await page.getByLabel('会员订单原表',{exact:true}).setInputFiles({name:'later.csv',mimeType:'text/csv',
      buffer:Buffer.from((await template.text()).trimEnd()+'\n'+row.replace('000000000000000000001',id).replace(',,2000,',',,2050,'))});
    await page.getByRole('button',{name:'核对客户并入账'}).click();
    await page.getByLabel('客户名称',{exact:true}).fill(id);
    await page.getByRole('button',{name:'查找客户'}).click();
    await page.getByLabel('目标客户').selectOption(id);
    await page.getByRole('combobox',{name:id+' · 会员',exact:true}).selectOption('member');
    await page.getByLabel('数据截止及核对说明').fill('合成后续快照');
    await page.getByRole('checkbox',{name:/已核对本组/}).check();
    await page.getByRole('button',{name:'确认会员权益入账'}).click();
    await page.getByLabel('外部逐笔凭据编号').fill('fixture-'+id);
    await page.getByLabel('凭据金额（元）').fill('50');
    await page.getByLabel('发生时间（上海）').fill('2026-01-03T09:00');
    await page.getByLabel('未重复登记的核对依据').fill('合成凭据已逐笔核对');
    await page.getByRole('button',{name:'确认补记外部消费'}).click();
    await expect(page.getByText(/余额 7950.00 元/)).toBeVisible();
    await expect(page.getByText(/已补记，交易编号/)).toBeVisible();
    await page.getByRole('button',{name:'权益流水',exact:true}).click();
    await page.getByLabel('客户编号',{exact:true}).fill(id);
    await page.getByRole('button',{name:'查询流水'}).click();
    await expect(page.getByRole('cell',{name:id,exact:true})).toHaveCount(3);
    await expect(page.getByText('凭据 fixture-'+id,{exact:false})).toBeVisible();
    const ledgerDownload=page.waitForEvent('download');
    await page.getByRole('button',{name:'导出查询结果'}).click();
    expect((await ledgerDownload).suggestedFilename()).toBe('会员权益流水.xlsx');
    await page.screenshot({path:testInfo.outputPath('member-ledger-audit.png')});
  }
  await page.reload();
  await expect(result).toHaveCount(0);
  expect(await overview()).toBe(before);
});

test('商城真实 HTTP 导入、重放、钻取和 CRM 回查 @commerce-live', async ({ page }, testInfo) => {
  const account = process.env.COMMERCE_E2E_ACCOUNT;
  const secret = process.env.COMMERCE_E2E_PASSWORD;
  const founder = process.env.CRM_E2E_FOUNDER;
  const localTarget = /^http:\/\/127\.0\.0\.1:\d+$/.test(process.env.VITE_API_TARGET ?? '');
  test.skip(!account || !secret || !founder || !localTarget, '需要隔离本地 API 的管理员和创始人账号');
  await fillLogin(page, account!, secret!);
  await expect(page.getByRole('heading', { name: '经营概览' })).toBeVisible();
  const orderId = 'live-' + Date.now() + '-' + testInfo.project.name;
  const memberId = 'member-' + orderId;
  const token = await page.evaluate(() => sessionStorage.getItem('workpanel-token'));
  const headers = { Authorization: `Bearer ${token}` };
  const denied = await page.request.post('/api/customers', { headers, data: { kind: 'INDIVIDUAL', name: '不可写入' } });
  expect(denied.status()).toBe(403);
  const login = await page.request.post('/api/auth/login', { data: { account: founder, password: secret } });
  expect(login.ok()).toBe(true);
  const founderHeaders = { Authorization: `Bearer ${(await login.json()).token}` };
  const created = await page.request.post('/api/customers', {
    headers: founderHeaders, data: { kind: 'INDIVIDUAL', name: '商城联调样例 ' + orderId },
  });
  expect(created.status()).toBe(201);
  const customerId = (await created.json()).id as string;
  const binding = await page.request.put('/api/customers/' + customerId + '/membership', {
    headers, data: { mallMemberId: memberId, version: 0 },
  });
  expect(binding.ok()).toBe(true);

  await page.getByRole('button', { name: '文件导入', exact: true }).click();
  const downloaded = page.waitForEvent('download');
  await page.getByRole('button', { name: /下载标准订单模板/ }).click();
  expect((await downloaded).suggestedFilename()).toMatch(/\.xlsx$/);
  await page.getByLabel('订单表格').setInputFiles({
    name: 'orders.csv', mimeType: 'text/csv',
    buffer: Buffer.from('externalOrderId,externalMemberId,status,currency,amount,orderedAt,sourceUpdatedAt\n'
      + `${orderId},${memberId},已完成,CNY,24.68,2026-11-24 00:00:00,2026-11-24 02:00:00\n`
      + 'invalid-order,,已支付,CNY,-1,2026-11-24 00:00:00,\n'),
  });
  await expect(page.getByText('可写入', { exact: true })).toBeVisible();
  await expect(page.getByText('无效', { exact: true })).toBeVisible();
  const confirm = page.getByRole('button', { name: '确认导入' });
  await expect(confirm).toBeDisabled();
  await page.getByRole('checkbox', { name: /跳过问题行/ }).check();
  await confirm.click();
  await expect(page.getByText(/写入 1.*跳过 1/)).toBeVisible();
  await page.getByRole('button', { name: '查看本批订单' }).click();
  await expect(page.getByRole('rowheader', { name: new RegExp(orderId) })).toBeVisible();
  await page.getByRole('button', { name: '文件导入', exact: true }).click();
  await page.getByLabel('订单表格').setInputFiles({
    name:'orders.csv',mimeType:'text/csv',buffer:Buffer.from('externalOrderId,externalMemberId,status,currency,amount,orderedAt,sourceUpdatedAt\n'
      + `${orderId},${memberId},已完成,CNY,24.68,2026-11-24 00:00:00,2026-11-24 02:00:00\n`
      + 'invalid-order,,已支付,CNY,-1,2026-11-24 00:00:00,\n'),
  });
  await expect(page.getByText(/检测到相同文件重放/)).toBeVisible();
  await expect(page.getByRole('button',{name:'确认导入'})).toBeDisabled();
  await page.getByRole('button', { name: '经营概览', exact: true }).click();
  await page.getByLabel('客户编号').fill(customerId);
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await page.getByRole('button', { name: '查看 1 笔明细' }).click();
  await expect(page.getByRole('rowheader', { name: new RegExp(orderId) })).toBeVisible();
  await expect(page.getByRole('cell', { name: /人民币 24\.68/ })).toBeVisible();
  await page.getByRole('button', { name: '批次 · 第 2 条' }).click();
  await expect(page.getByRole('heading', { name: '导入来源' })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(page.viewportSize()?.width);
  await page.screenshot({ path: testInfo.outputPath('commerce-overview.png'), fullPage: true });
  await page.evaluate(() => sessionStorage.removeItem('workpanel-token'));
  await page.goto('/crm/customers/' + customerId + '?tab=orders');
  await page.getByLabel('账号', { exact: true }).fill(founder!);
  await page.getByLabel('登录密码', { exact: true }).fill(secret!);
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('heading', { name: '商城订单', exact: true })).toBeVisible();
  await expect(page.getByRole('cell',{name:orderId,exact:true})).toBeVisible();
  await expect(page.getByRole('cell',{name:/24\.68.*CNY/})).toBeVisible();
});
