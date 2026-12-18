import { expect, test } from '@playwright/test';

test('品牌图按清单加载，单个对象不可用时保留本地资源', async ({ page }) => {
  const logo = 'web/src/assets/pandora.png';
  const art = 'web/src/assets/collaboration.webp';
  await page.route('**/api/assets/manifest', route => route.fulfill({
    json: { release: 'fixture', items: [{ path: logo }, { path: art }] },
  }));
  await page.route(`**/api/assets/fixture/${logo}`, route =>
    route.fulfill({ path: 'src/assets/pandora.png', contentType: 'image/png' }));
  await page.route(`**/api/assets/fixture/${art}`, route => route.fulfill({ status: 503 }));
  const failedArt = page.waitForResponse(response => response.url().endsWith(`/fixture/${art}`));
  await page.goto('/login');
  expect((await failedArt).status()).toBe(503);
  await expect(page.locator('.mark img')).toHaveAttribute('src', `/api/assets/fixture/${logo}`);
  await expect(page.locator('.art')).toHaveCSS('background-image', /\/src\/assets\/collaboration\.webp/);
  await expect(page.locator('.art')).not.toHaveCSS('background-image', /\/api\/assets\//);
});

test('工作台登录校验、切换密码显示和首次改密', async ({ page }) => {
  let changes = 0;
  await page.route('**/api/auth/web-login', r => r.fulfill({ json: { token: 'fixture' } }));
  await page.route('**/api/auth/me', r => r.fulfill({
    json: { status: 'ACTIVE', role: 'ADMIN', must_change_password: true },
  }));
  await page.route('**/api/auth/password', r => {
    changes++;
    return r.fulfill({ json: { ok: true } });
  });
  await page.goto('/login');
  const login = page.getByRole('button', { name: '登录', exact: true });
  await login.click();
  const account = page.getByLabel('账号', { exact: true });
  await expect(account).toBeFocused();
  await expect(page.getByRole('alert')).toHaveText('请输入管理员账号');
  await account.fill('example');
  await page.getByLabel('登录密码').fill('example-old-password');
  await page.getByRole('button', { name: '显示密码' }).click();
  await expect(page.getByLabel('登录密码')).toHaveAttribute('type', 'text');
  await login.click();
  const old = page.getByLabel('原密码');
  await expect(old).toHaveAttribute('type', 'password');
  await expect(old).toHaveValue('');
  await old.fill('example-old-password');
  const next = page.getByLabel('新密码');
  await next.fill('short');
  const change = page.getByRole('button', { name: '修改并重新登录' });
  await change.click();
  await expect(next).toBeFocused();
  expect(changes).toBe(0);
  await next.fill('example-new-password');
  await change.click();
  await expect(page.getByRole('alert')).toHaveText('密码已更新，请重新登录');
  await expect(login).toBeVisible();
  expect(changes).toBe(1);
});
