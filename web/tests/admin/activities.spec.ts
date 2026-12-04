import { expect, test, type Page } from '@playwright/test';

const admin = { id: 'admin', name: '管理员', role: 'ADMIN', status: 'ACTIVE', must_change_password: false };
const activity = { id: 'a1', activityCode: 'WINTER', kind: 'SALON', title: '冬季沙龙', businessDate: '2026-12-04', status: 'ACTIVE', version: 1 };
const file = { name: 'activities.csv', mimeType: 'text/csv', buffer: Buffer.from('活动编码,业务类型,活动名称,活动日期,地点,说明\nWINTER,沙龙,冬季沙龙,2026-12-04,上海,') };

async function openActivities(page: Page, duplicatesOnly = false) {
  let imports = 0;
  let previews = 0;
  await page.route('**/api/**', async route => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/auth/login') return route.fulfill({ json: { token: 'activity-session', user: admin } });
    if (path === '/api/auth/me') return route.fulfill({ json: admin });
    if (path === '/api/hr/me') return route.fulfill({ json: { admin: true, manage: true } });
    if (path === '/api/offline-activities') return route.fulfill({ json: { items: imports || duplicatesOnly ? [activity] : [], total: imports || Number(duplicatesOnly), nextCursor: null } });
    if (path === '/api/offline-activities/imports/preview') {
      previews++;
      return route.fulfill({ json: imports ? {
        id: 'preview-' + previews, ready: 0, duplicate: 1, invalid: 1,
        replayed: true, importId: 'original-batch', applied: 1, skipped: 1, rows: [],
      } : duplicatesOnly ? {
        id: 'preview-' + previews, ready: 0, duplicate: 1, invalid: 0, replayed: false,
        rows: [{ row: 2, status: 'DUPLICATE' }],
      } : {
        id: 'preview-' + previews, ready: 1, duplicate: 0, invalid: 1, replayed: false,
        rows: [{ row: 2, status: 'READY' }, { row: 3, status: 'INVALID', reason: '活动日期无效' }],
      } });
    }
    if (/\/offline-activities\/imports\/preview-\d+\/confirm$/.test(path)) {
      expect(route.request().postDataJSON()).toEqual({ skipInvalid: true });
      expect(route.request().headers()['idempotency-key']).toBeTruthy();
      imports++;
      return route.fulfill({ json: { importId: 'original-batch', applied: 1, skipped: 1, replayed: false } });
    }
    return route.fulfill({ status: 404, json: { message: '测试地址不存在' } });
  });
  await page.goto('/activities');
  await page.getByLabel('账号', { exact: true }).fill('admin');
  await page.getByLabel('登录密码').fill('test-password');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('heading', { name: '线下活动管理' })).toBeVisible();
  return { imports: () => imports, previews: () => previews };
}

test('活动正常导入后重传同文件直接显示原批次，不再次确认写入', async ({ page }) => {
  const counts = await openActivities(page);
  await page.getByLabel('活动表格').setInputFiles(file);
  await expect(page.getByText('活动日期无效', { exact: false })).toBeVisible();
  await expect(page.getByRole('button', { name: '确认导入' })).toBeDisabled();
  await page.getByLabel('跳过问题行').check();
  await page.getByRole('button', { name: '确认导入' }).click();
  await expect(page.getByRole('status')).toContainText('导入成功：写入 1，跳过 1，批次 original-batch');
  await page.getByLabel('活动表格').setInputFiles(file);
  await expect(page.getByRole('status')).toContainText('相同文件已导入：写入 1，跳过 1，批次 original-batch');
  await expect(page.getByRole('button', { name: '确认导入' })).toBeDisabled();
  await expect(page.getByLabel('跳过问题行')).toHaveCount(0);
  expect(counts.previews()).toBe(2);
  expect(counts.imports()).toBe(1);
  await expect(page.locator('tbody tr')).toHaveCount(1);
});

test('不同文件全为重复行时提示修改文件，不允许创建空批次', async ({ page }) => {
  const counts = await openActivities(page, true);
  await page.getByLabel('活动表格').setInputFiles({ ...file, name: 'another.csv' });
  await expect(page.getByRole('status')).toContainText('没有可导入的活动');
  await expect(page.getByRole('button', { name: '确认导入' })).toBeDisabled();
  await expect(page.getByText(/相同文件已导入/)).toHaveCount(0);
  expect(counts.imports()).toBe(0);
  await expect(page.locator('tbody tr')).toHaveCount(1);
});
