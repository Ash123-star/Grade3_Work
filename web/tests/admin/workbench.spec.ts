import { test, expect } from '@playwright/test';
import { session, admin, capture } from './workspace';

test('管理员从事项进入只读操作记录，筛选并查看脱敏差异', async ({ page }) => {
  await session(page);
  const record = {
    id: 'a',
    type: 'ADMIN_COMPANY_ITEM_UPDATED',
    target_name: '排班安排',
    actor_name: '林管理员',
    created_at: '2026-12-16T03:00:00Z',
    reason: '调整通知',
    before_value: { pinned: false },
    after_value: { pinned: true, idCardNumber: '不应展示' },
  };
  await page.route('**/api/admin/console/history?*', (r) =>
    r.fulfill({ json: { items: [record], total: 1, nextCursor: '1' } }),
  );
  await page.route('**/api/admin/console/priorities?*', (r) =>
    r.fulfill({
      json: {
        items: [
          {
            id: 'n',
            title: '排班安排',
            body: { text: '请各组确认排班。' },
            pinned: true,
            archived: false,
            version: 2,
            position: 1,
          },
        ],
        total: 1,
        nextCursor: '1',
      },
    }),
  );
  await page.goto('/items');
  await expect(page.getByText('请各组确认排班。')).toBeVisible({ timeout: 15000 });
  await capture(page, 'notices');
  await page.getByRole('button', { name: '编辑事项' }).click();
  await expect(page.getByRole('dialog')).toBeVisible();
  let saved: any;
  await page.route('**/api/admin/console/priorities/revisions', (r) => {
    saved = r.request().postDataJSON();
    return r.fulfill({ json: { id: 'n', version: 3 } });
  });
  await page.getByLabel('修改原因（必填）').fill('调整通知');
  await page.getByText('保存并立即生效').click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  expect(saved).toMatchObject({ version: 2, reason: '调整通知', id: 'n' });
  await page.getByRole('link', { name: '操作记录' }).click();
  await expect(page.getByText('排班安排')).toBeVisible();
  await capture(page, 'audit');
  await page.getByRole('searchbox').fill('找不到');
  await expect(page.getByText('本页没有符合条件的记录')).toBeVisible();
  await page.getByText('重置').click();
  await page.getByText('查看详情').click();
  await expect(page.getByRole('dialog')).toContainText('调整通知');
  await expect(page.getByRole('dialog')).not.toContainText('不应展示');
  await page.keyboard.press('Escape');
  await page.route('**/api/admin/console/history?*', (r) =>
    r.fulfill({ status: 403, json: { message: '失权' } }),
  );
  await page.getByRole('button', { name: '刷新页面数据' }).click();
  await expect(page.getByText('登录潘多拉工作台')).toBeVisible();
  await expect(page.getByText('排班安排')).toHaveCount(0);
});
test('经营统计、会员查询和原表格式检查', async ({ page }) => {
  await session(page);
  await page.route('**/api/customer-operations', (r) =>
    r.fulfill({
      json: {
        counts: { ALL: 12, NEW: 3, MEMBER: 7, NON_MEMBER: 5, INDIVIDUAL: 8, ENTERPRISE: 4, ARCHIVED: 2 },
        wallet: { balance: '200', used: null, unverifiedPeriods: 1 },
        team: [{ name: '张宁', title: '客户经理', followUpCount: 5, late: 1 }],
      },
    }),
  );
  await page.route('**/api/customer-operations/members?*', (r) =>
    r.fulfill({
      json: {
        items: [
          {
            name: '会员甲',
            memberNo: 'A001',
            periodId: 'p',
            balance: '88',
            used: '12',
            endsOn: '2027-01-01',
          },
        ],
        total: 1,
      },
    }),
  );
  await page.goto('/customer-operations');
  await expect(page.getByText('张宁')).toBeVisible();
  await capture(page, 'dashboard');
  await page.getByText('查看会员').click();
  await page.getByText('查看详情').click();
  await expect(page.getByRole('dialog')).toContainText('A001');
  await page.keyboard.press('Escape');
  await page.getByRole('tab', { name: '商城导入' }).click();
  await expect(page.locator('.commerce-upload input[type=file]')).toHaveCount(1);
  await page
    .getByLabel('会员订单原表（必填）')
    .setInputFiles({ name: 'bad.csv', mimeType: 'text/csv', buffer: Buffer.from('x') });
  await expect(page.getByText('请选择 .xlsx 原表')).toBeVisible();
  await page.route('**/api/commerce/imports/member-orders/preview', (r) =>
    r.fulfill({
      json: {
        sourceRows: 1,
        orders: [{}],
        decisions: [{ action: 'OPEN', rows: [2], orderId: 'test' }],
        confirmable: true,
        previewToken: 'preview',
      },
    }),
  );
  let key = '';
  await page.route('**/api/commerce/imports/member-orders/confirm', (r) => {
    key = r.request().headers()['idempotency-key'];
    return r.fulfill({
      json: { batchId: 'test-batch', imported: 1, opened: 1, renewed: 0, skipped: 0, deducted: '0' },
    });
  });
  await page
    .getByLabel('会员订单原表（必填）')
    .setInputFiles({
      name: 'test.xlsx',
      mimeType: 'application/octet-stream',
      buffer: Buffer.from('fixture'),
    });
  await expect(page.getByText('确认导入')).toBeDisabled();
  await page.getByRole('checkbox').click();
  await page.getByText('确认导入').click();
  await expect(page.getByText(/批次 test-batch/)).toBeVisible();
  expect(key).toBeTruthy();
});
test('指定管理员登录使用 Web 入口，名册不再提供手工建号', async ({ page }) => {
  await page.route('**/api/**', (r) => {
    const p = new URL(r.request().url()).pathname;
    return r.fulfill({
      json:
        p === '/api/auth/web-login'
          ? { token: 'test' }
          : p === '/api/auth/me'
            ? admin
            : p === '/api/hr/me'
              ? { admin: true, manage: true }
              : p.endsWith('/employees')
                ? {
                    items: [{ name: '刘宁', account: 'test', status: 'ACTIVE', role: 'EMPLOYEE', id: '1' }],
                    total: 1,
                    nextCursor: '1',
                  }
                : [],
    });
  });
  await page.goto('/employees');
  await page.getByLabel('账号').fill('test');
  await page.getByLabel('登录密码').fill('example');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByText('刘宁')).toBeVisible();
  await expect(page.getByText('手动录入')).toHaveCount(0);
  await capture(page, 'roster');
  await page.getByRole('tab', { name: '组织架构' }).click();
  await expect(page).toHaveURL(/view=tree/);
});
test('合同筛选交给服务端并从第一页查询', async ({ page }) => {
  await session(page);
  await page.route('**/api/hr/employees?*', (r) => r.fulfill({ json: [] }));
  await page.route('**/api/hr/reminders', (r) => r.fulfill({ json: [] }));
  await page.route('**/api/hr/contracts?*', (r) => {
    const filtered = new URL(r.request().url()).searchParams.get('filter') === 'EXPIRING';
    return r.fulfill({
      json: {
        items: filtered
          ? [
              {
                id: 'c',
                employee_name: '陈宁',
                title: '到期合同',
                version: 2,
                status: 'SIGNED',
                starts_on: '2025-01-01',
                ends_on: '2026-12-20',
              },
            ]
          : [],
        total: filtered ? 1 : 0,
      },
    });
  });
  await page.goto('/employees/contracts');
  await page.getByLabel('合同状态（选填）').selectOption('EXPIRING');
  await expect(page.getByText('到期合同', { exact: true })).toBeVisible();
  await capture(page, 'contracts');
});
