import { test, expect } from '@playwright/test';

// Read-only local deployment check. No page.route interception and no saved login state.
const base = process.env.PANDORA_LIVE_URL;
const account = process.env.PANDORA_LIVE_ACCOUNT;
const password = process.env.PANDORA_LIVE_PASSWORD;

test('本地 Web 通过同源反代读取真实工作台并退出 @workbench-live', async ({ page }) => {
  test.skip(!base || !account || !password, '需要本地工作台地址和演示管理员');
  expect(base).toMatch(/^http:\/\/(localhost|127\.0\.0\.1):\d+$/);
  test.setTimeout(90000);
  const failures: string[] = [];
  page.on('pageerror', e => failures.push(e.name));
  page.on('response', r => {
    const url = new URL(r.url());
    if (url.pathname.startsWith('/api/') && (url.origin !== base || r.status() >= 400))
      failures.push(`${r.status()} ${url.pathname}`);
  });
  const button = (name: string) => page.getByRole('button', { name, exact: true }).first();
  const response = (endpoint: string) => page.waitForResponse(r => new URL(r.url()).pathname === '/api/' + endpoint);
  const open = async (route: string, endpoint: string) => {
    const ready = response(endpoint);
    await page.goto(base + route);
    expect((await ready).status()).toBe(200);
    await page.waitForLoadState('networkidle');
    await expect(page.getByRole('alert')).toHaveCount(0);
  };
  await page.goto(`${base}/customer-operations`);
  await expect(page).toHaveURL(new RegExp('^' + base + '/login'));
  await page.locator('[autocomplete=username]').fill(account!);
  await page.locator('[autocomplete=current-password]').fill(password!);
  const login = response('auth/web-login');
  await button('登录').click();
  expect((await login).status()).toBe(200);
  await expect(page.getByText('客户档案状态')).toBeVisible();
  await open('/customer-operations/members', 'customer-operations/members');
  await page.getByPlaceholder('搜索会员姓名或编号').fill('联调空结果检查_872904');
  const search = response('customer-operations/members');
  await button('查询').click();
  expect((await search).status()).toBe(200);
  await expect(page.getByText('暂无匹配的会员')).toBeVisible();
  await open('/customer-operations/imports', 'hr/me');
  const download = page.waitForEvent('download');
  await button('下载会员订单原表').click();
  const template = await download;
  expect(await template.failure()).toBeNull();
  const preview = response('commerce/imports/member-orders/preview');
  await page.locator('input[type=file]').first().setInputFiles({
    name: 'template.xlsx', mimeType: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    buffer: await (await import('node:fs/promises')).readFile(await template.path()),
  });
  expect(await (await preview).json()).toMatchObject({ sourceRows: 0, confirmable: false });
  await open('/items', 'admin/console/priorities');
  await open('/items?view=archive', 'admin/console/priorities');
  await open('/employees', 'admin/console/employees');
  await button('查看档案').click();
  await expect(page.getByRole('dialog', { name: '员工档案' })).toBeVisible();
  await button('关闭档案').click();
  const intake = response('admin/console/contracts/intake');
  await button('员工入职').click();
  expect((await intake).status()).toBe(200);
  await open('/employees?view=tree', 'admin/console/employees');
  await open('/employees/contracts', 'hr/contracts');
  await button('查看详情').click();
  await expect(page.getByText('版本信息', { exact: true })).toBeVisible();
  await page.keyboard.press('Escape');
  const history = page.waitForResponse(r=>new URL(r.url()).pathname==='/api/hr/contracts'&&new URL(r.url()).searchParams.get('filter')==='HISTORY');
  await page.getByLabel('合同状态（选填）').selectOption('HISTORY');
  expect(new URL((await history).url()).searchParams.get('filter')).toBe('HISTORY');
  await open('/audit', 'admin/console/history');
  await button('打开账户菜单').click();
  await button('个人信息').click();
  await expect(page.locator('.personal-fields')).toBeVisible();
  await page.keyboard.press('Escape');
  await button('打开账户菜单').click();
  const logout = response('auth/logout');
  await button('退出登录').click();
  expect((await logout).ok()).toBe(true);
  await page.reload();
  await expect(button('登录')).toBeVisible();
  expect(failures).toEqual([]);
});
