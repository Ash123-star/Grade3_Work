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

test('名单按客户和员工分组，关联冲突后清除过期选择且不自动重试', async ({ page }) => {
  await openActivities(page, true);
  let writes = 0;
  await page.route('**/api/offline-activities/a1/participation**', route => {
    const req = route.request();
    if (req.method() === 'POST') {
      expect(req.postDataJSON()).toEqual({ reason: '核对名单', version: 1, records: { d1: 3 } });
      expect(req.headers()['idempotency-key']).toBeTruthy();
      writes++;
      return route.fulfill({ status: 409, json: { message: '版本冲突' } });
    }
    const group = new URL(req.url()).searchParams.get('group');
    const row = group === 'customers' ? { id: 'c1', name: '甲方', recordCount: 2 }
      : group === 'employees' ? { id: 'u1', name: '王经理', responsible: true, recordCount: 2 }
      : { id: 'd1', name: '甲方', title: '原始活动', businessDate: '2026-11-29', version: 3 };
    return route.fulfill({ json: { items: [row], total: 1, nextCursor: null } });
  });
  await page.getByRole('button', { name: '参与名单' }).click();
  await expect(page.getByText('甲方 · 2 条记录')).toBeVisible();
  await page.getByRole('button', { name: '负责与协作员工' }).click();
  await expect(page.getByText(/王经理 · 2 条记录.*负责/)).toBeVisible();
  await page.getByRole('button', { name: '待关联记录' }).click();
  await page.getByRole('checkbox', { name: /原始活动/ }).check();
  await expect(page.getByRole('button', { name: /确认关联/ })).toBeDisabled();
  await page.getByLabel('关联原因').fill('核对名单');
  await page.getByRole('button', { name: /确认关联/ }).click();
  await expect(page.getByRole('status')).toContainText('请重新打开名单核对');
  await expect(page.getByRole('region', { name: '活动参与历史' })).toHaveCount(0);
  expect(writes).toBe(1);
});


test('参与名单在当前视野钻取当前活动记录并保留编辑返回状态',async({page},info)=>{
 await openActivities(page,true);
 await page.route('**/api/offline-activities/a1/participation**',route=>route.fulfill({json:{items:[{id:'c1',name:'合作客户',recordCount:6}],total:1}}));
 const queried:URL[]=[];
 await page.route('**/api/offline-deliveries?*',route=>{const url=new URL(route.request().url());queried.push(url);return route.fulfill({json:{items:[{id:'d1',title:'客户参访记录',businessDate:'2026-12-04',ownerName:'负责人',deliveryStatus:'PENDING'}],total:1}})});
 await page.route('**/api/offline-deliveries/d1',route=>route.fulfill({json:{id:'d1',activityId:'a1',title:'客户参访记录',customerName:'合作客户',ownerName:'负责人',businessDate:'2026-12-04',activityStatus:'ENDED',deliveryStatus:'PENDING',participantDetails:[{id:'e1',name:'协作员工'}]}}));
 const trigger=page.getByRole('button',{name:'参与名单',exact:true});await trigger.click();
 await expect(page.getByRole('dialog',{name:'冬季沙龙 · 参与名单'})).toBeInViewport();
 await page.getByRole('button',{name:'编辑活动',exact:true}).click();
 await expect(page.getByRole('dialog',{name:'编辑活动',exact:true})).toBeInViewport();
 await page.getByLabel('活动名称',{exact:true}).fill('未保存草稿');await page.keyboard.press('Escape');
 await expect(page.getByRole('button',{name:'合作客户 · 6 条记录'})).toBeVisible();
 await page.getByRole('button',{name:'合作客户 · 6 条记录'}).click();
 await page.getByRole('button',{name:'客户参访记录 · 2026-12-04'}).click();
 await expect(page.getByRole('dialog',{name:'客户参访记录',exact:true})).toContainText('协作员工');
 expect(queried[0].searchParams.get('activityId')).toBe('a1');expect(queried[0].searchParams.get('customerId')).toBe('c1');
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
 await page.screenshot({path:`../output/frontend-feedback/activity-${info.project.name}.png`});
 await page.keyboard.press('Escape');await page.keyboard.press('Escape');await page.keyboard.press('Escape');await expect(trigger).toBeFocused();
});
