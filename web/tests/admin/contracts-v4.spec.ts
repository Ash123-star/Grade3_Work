import { test, expect } from '@playwright/test';
import { session, capture } from './workspace';
import { readFile } from 'node:fs/promises';

test('名册与组织共用员工档案；单一文件只下载一次，隐藏缺件历史', async ({ page, context }) => {
  await session(page);
  const fixture = await context.newPage();
  await fixture.setContent('<h1>Sample contract v2</h1>');
  const pdf = await fixture.pdf({ format: 'A4' });
  await fixture.close();
  const employee = {
    id: 'p1',
    name: '陈宁',
    department: '客户运营部',
    account: 'chen',
    job_title: '客户经理',
    status: 'ACTIVE',
    role: 'EMPLOYEE',
  };
  const c = {
    id: 'c1',
    employee_id: 'p1',
    employee_name: '陈宁',
    title: '劳动合同',
    version: 2,
    starts_on: '2026-01-01',
    ends_on: '2027-12-30',
    status: 'SIGNED',
  };
  const history = [
    {
      version: 2,
      snapshot: { ...c, attachment_id: 'file2', pdfId: 'file2' },
      originalState: 'AVAILABLE',
      hasPdf: true,
    },
    { version: 1, snapshot: { ...c, version: 1 }, originalState: 'MISSING', hasPdf: false },
  ];
  await page.route('**/api/admin/console/employees?*', (r) =>
    r.fulfill({ json: { items: [employee], total: 1, nextCursor: '1' } }),
  );
  await page.route('**/api/admin/console/employees/p1/archive', (r) =>
    r.fulfill({ json: { employee, files: [{ ...c, source: 'ARCHIVE' }] } }),
  );
  await page.route('**/api/hr/contracts/c1', (r) => r.fulfill({ json: c }));
  await page.route('**/api/hr/contracts/c1/history', (r) => r.fulfill({ json: history }));
  await page.route('**/api/hr/contracts/c1/versions/2/pdf', (r) =>
    r.fulfill({ contentType: 'application/pdf', body: pdf }),
  );
  await page.goto((process.env.PANDORA_BUILT_URL || '') + '/employees?view=tree');
  await expect(page.getByRole('treeitem')).toBeVisible({ timeout: 15000 });
  await capture(page, 'org-new');
  await page.getByText('查看员工详情').click();
  await page.getByRole('tab', { name: /合同与文件/ }).click();
  await capture(page, 'profile-new');
  await page.getByText('查看合同', { exact: true }).click();
  await expect(page.locator('.pdf-scroll canvas')).toBeVisible({ timeout: 15000 });
  expect(
    await page
      .locator('canvas')
      .evaluate((c) =>
        Array.from(c.getContext('2d')!.getImageData(0, 0, c.width, Math.min(c.height, 450)).data).some(
          (v) => v < 100,
        ),
      ),
  ).toBe(true);
  await capture(page, 'contract-new');
  const event = page.waitForEvent('download');
  await page.getByText('下载合同').click();
  const dl = await event;
  expect(dl.suggestedFilename()).toMatch(/v2\.pdf$/);
  expect(await readFile(await dl.path())).toEqual(pdf);
  await expect(page.getByText('修订记录')).toHaveCount(0);
  await expect(page.getByText('下载原件')).toHaveCount(0);
  await expect(page.getByText('下载 PDF')).toHaveCount(0);
  await expect(page.locator('.wordmark img')).toHaveAttribute('src', /pandora.*png|data:image/);
  await page.keyboard.press('Escape');
  await expect(page.getByRole('dialog', { name: '员工档案' })).toBeVisible();
});
test('合同修订必须先上传新签署件，再提交签署日与版本', async ({ page }) => {
  await session(page);
  let updated: any;
  const c = {
    id: 'c',
    title: '劳动合同',
    employee_id: 'p',
    employee_name: '陈宁',
    starts_on: '2025-01-01',
    ends_on: '2030-01-01',
    version: 2,
    status: 'SIGNED',
    attachment_id: 'old',
  };
  await page.route('**/api/hr/reminders', (r) => r.fulfill({ json: [] }));
  await page.route('**/api/hr/contracts?*', (r) => r.fulfill({ json: { items: [c], total: 1 } }));
  await page.route('**/api/admin/console/employees/p/signed-originals?prefill=true', (r) =>
    r.fulfill({ json: { id: 'new', suggestedFields: { signedOn: '2025-01-01', monthlySalary: '8500.00' } } }),
  );
  await page.route('**/api/hr/contracts/c', (r) => {
    updated = r.request().postDataJSON();
    return r.fulfill({ json: { version: 3 } });
  });
  await page.goto('/employees/contracts');
  await page.getByText('修订', { exact: true }).click();
  await expect(page.getByText('确认修订')).toBeDisabled();
  await expect(page.getByLabel('月薪（元，选填）')).toHaveValue('');
  await page
    .locator('input[type=file]')
    .setInputFiles({ name: 'signed.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-fixture') });
  await expect(page.getByLabel('签署日期（必填）')).toHaveValue('2025-01-01');
  await expect(page.getByLabel('月薪（元，选填）')).toHaveValue('8500.00');
  await page.getByLabel('签署日期（必填）').fill('2025-01-02');
  await page.getByLabel('月薪（元，选填）').fill('8900');
  await page.getByRole('checkbox').click();
  await page.getByText('确认修订').click();
  await expect(page.getByText('合同已修订，提醒按更新后的截止日计算。')).toBeVisible();
  expect(updated).toMatchObject({
    attachmentId: 'new',
    signedOn: '2025-01-02',
    monthlySalary: '8900',
    signedConfirmed: true,
    version: 2,
    employeeId: 'p',
  });
});

test('到期提醒可上传新签署件续签，随后刷新提醒和合同列表', async ({ page }) => {
  await session(page);
  const contract = {
    id: 'renewable', title: '劳动合同', employee_id: 'p', employee_name: '陈宁',
    starts_on: '2025-01-01', ends_on: '2027-02-28', version: 2, status: 'SIGNED',
  };
  const requests: string[] = [];
  let renewal: Record<string, unknown> | undefined;
  await page.route('**/api/hr/reminders', (r) => r.fulfill({ json: renewal ? [] : [{
    id: 'reminder', object_id: contract.id, employee_name: '陈宁', title: contract.title,
    version: 2, ends_on: contract.ends_on, days: 30, remainingDays: 30, level: 'URGENT',
  }] }));
  await page.route('**/api/hr/contracts?*', (r) =>
    r.fulfill({ json: { items: [contract], total: 1 } }));
  await page.route('**/api/hr/contracts/renewable', (r) => r.fulfill({ json: contract }));
  await page.route('**/api/admin/console/employees/p/signed-originals?prefill=true', (r) => {
    requests.push('upload');
    return r.fulfill({ json: { id: 'new-signed', suggestedFields: { signedOn: '2025-01-01', monthlySalary: '9500' } } });
  });
  await page.route('**/api/hr/contracts/renewable/renew', (r) => {
    expect(r.request().method()).toBe('POST');
    requests.push('renew');
    renewal = r.request().postDataJSON();
    return r.fulfill({ json: { ...contract, version: 3, ends_on: '2028-02-29' } });
  });
  await page.goto('/employees/contracts');
  await page.getByRole('button', { name: '续签', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: '续签合同' });
  await expect(dialog.getByLabel('生效日期（必填）')).toHaveValue('2027-03-01');
  await capture(page, 'contract-renewal');
  await expect(dialog.getByRole('button', { name: '确认续签' })).toBeDisabled();
  await dialog.getByLabel('截止日期（必填）').fill('2028-02-29');
  await dialog.locator('input[type=file]').setInputFiles({
    name: 'renewal.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-fixture'),
  });
  await expect(dialog.getByLabel('签署日期（必填）')).toHaveValue('2025-01-01');
  await expect(dialog.getByLabel('月薪（元，选填）')).toHaveValue('9500');
  await dialog.getByRole('checkbox').click();
  await dialog.getByRole('button', { name: '确认续签' }).click();
  await expect(page.getByText('合同已续签，提醒按新合同截止日计算。')).toBeVisible();
  await expect(page.getByText('暂无到期提醒')).toBeVisible();
  expect(requests).toEqual(['upload', 'renew']);
  expect(renewal).toMatchObject({
    employeeId: 'p', startsOn: '2027-03-01', endsOn: '2028-02-29',
    attachmentId: 'new-signed', version: 2, monthlySalary: '9500', signedConfirmed: true,
  });
});

test('终止合同先提示停用账号，确认后刷新合同状态', async ({ page }) => {
  await session(page);
  const contract = {
    id: 'ending', title: '劳动合同', employee_id: 'p', employee_name: '陈宁',
    starts_on: '2020-01-01', ends_on: '2025-12-31', version: 1, status: 'SIGNED',
  };
  let submitted: Record<string, unknown> | undefined;
  await page.route('**/api/hr/reminders', (r) => r.fulfill({ json: [] }));
  await page.route('**/api/hr/contracts?*', (r) =>
    r.fulfill({ json: { items: [contract], total: 1 } }));
  await page.route('**/api/hr/contracts/ending/terminate', (r) => {
    expect(r.request().method()).toBe('POST');
    submitted = r.request().postDataJSON();
    contract.status = 'TERMINATED';
    contract.version = 2;
    return r.fulfill({ json: contract });
  });
  await page.goto('/employees/contracts');
  await page.getByRole('button', { name: '终止', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: '终止合同' });
  await expect(dialog.getByText(/停用该员工账号并撤销现有会话/)).toBeVisible();
  await capture(page, 'contract-termination');
  await expect(dialog.getByRole('button', { name: '确认终止' })).toBeDisabled();
  await dialog.getByLabel('终止生效日（必填）').fill('2025-12-30');
  await dialog.getByLabel('终止原因（必填）').fill('协商终止');
  await dialog.getByRole('button', { name: '确认终止' }).click();
  await expect(page.getByText('合同已终止，员工账号已停用。')).toBeVisible();
  await expect(page.getByRole('row', { name: /陈宁.*已终止/ })).toBeVisible();
  expect(submitted).toEqual({ version: 1, effectiveOn: '2025-12-30', reason: '协商终止' });
});

test('员工草稿下载使用同版本模板，编辑后不再返回旧附件或预设工资', async ({ page }) => {
  await session(page);
  const employee = { id: 'p2', name: '林晓', account: 'demo2', status: 'PENDING', role: 'EMPLOYEE' };
  const draft = {
    employee_id: 'p2',
    status: 'DRAFT',
    fields: { employee: '林晓' },
    version: 1,
    generated_version: 1,
    docx_attachment_id: 'blank2',
    title: '林晓-补档样本',
  };
  await page.route('**/api/admin/console/employees?*', (r) =>
    r.fulfill({ json: { items: [employee], total: 1, nextCursor: '1' } }),
  );
  await page.route('**/api/admin/console/employees/p2/archive', (r) =>
    r.fulfill({ json: { employee, files: [{ source: 'DRAFT' }] } }),
  );
  await page.route('**/api/hr/employees/p2/contract-draft', (r) => r.fulfill({ json: draft }));
  let reads = 0;
  await page.route('**/api/attachments/blank2', (r) => {
    reads++;
    return r.fulfill({ body: 'template-v1' });
  });
  await page.goto('/employees');
  await page.getByText('查看档案', { exact: true }).click();
  await expect(page.getByRole('button', { name: '编辑资料' })).toBeDisabled();
  await page.getByRole('tab', { name: /合同与文件/ }).click();
  const download = async () => {
    const event = page.waitForEvent('download');
    await page.getByText('下载草稿 Word').click();
    return readFile(await (await event).path());
  };
  expect((await download()).toString()).toBe('template-v1');
  draft.version++;
  const zip = await import('jszip');
  const xml = await (await zip.default.loadAsync(await download())).file('word/document.xml')!.async('text');
  expect(xml).not.toContain('8,000');
  expect(xml).toContain('____________________');
  expect(reads).toBe(1);
});

test('会员分栏切换与未知金额不会沿用上条记录', async ({ page }) => {
  await session(page);
  const member = {
    name: '云棠会展服务有限公司',
    id: 'a',
    periodId: 'p1',
    memberNo: 'CM001',
    startsOn: '2026-01-01',
    endsOn: '2026-12-31',
    balance: '8800',
    used: '1200',
  };
  await page.route('**/api/customer-operations/members?*', (r) =>
    r.fulfill({
      json: {
        items: [
          member,
          {
            ...member,
            name: '叶知远',
            id: 'b',
            periodId: 'p2',
            memberNo: 'CM002',
            used: null,
            balance: null,
          },
        ],
        total: 2,
      },
    }),
  );
  await page.route('**/api/customer-operations/members/*/periods?*', (r) =>
    r.fulfill({
      json: r.request().url().includes('/a/') ? { items: [member], total: 1 } : { items: [], total: 0 },
    }),
  );
  await page.goto('/customer-operations/members');
  await page.getByText('查看详情').first().click();
  const pane = page.getByRole('dialog', { name: '会员权益详情' });
  await expect(pane.getByRole('progressbar')).toHaveAttribute('value', '12');
  await expect(pane.locator('tbody td').first()).toBeVisible();
  await expect(pane.locator('tbody')).toContainText('2026-01-01');
  await capture(page, 'member-panel');
  if (page.viewportSize()!.width > 1100) {
    await page.setViewportSize({ width: 1159, height: 781 });
    const search = await page.getByLabel('会员搜索（选填）').boundingBox();
    const find = await page.getByRole('button', { name: '查询', exact: true }).boundingBox();
    expect(Math.abs(search!.y - find!.y)).toBeLessThan(5);
    await capture(page, 'member-panel');
  }
  await pane.getByRole('button', { name: '下一条' }).click();
  await expect(pane).toContainText('CM002');
  await expect(pane).toContainText('暂无会员期记录');
  await expect(pane.getByRole('progressbar')).toHaveCount(0);
  await page.keyboard.press('Escape');
  await expect(pane).toHaveCount(0);
});

test('归档只能选择同一员工的待签版本，必须上传签署件并核对', async ({ page }) => {
  await session(page);
  const person = {
    name: '林霁',
    id: 'employee2',
    contract_draft_version: 4,
    contract_draft_status: 'PENDING_SIGNATURE',
    contract_draft_title: '年度劳动合同',
    contract_draft_starts_on: '2026-06-01',
    contract_draft_ends_on: '2028-05-31',
  };
  const draft = {
    employee_id: person.id,
    status: person.contract_draft_status,
    title: person.contract_draft_title,
    version: 4,
    starts_on: person.contract_draft_starts_on,
    ends_on: person.contract_draft_ends_on,
    pdf_attachment_id: 'draft-preview',
    docx_attachment_id: 'draft-docx',
  };
  const pdf = await page.pdf({ format: 'A4' });
  await page.route('**/api/attachments/draft-preview', (r) =>
    r.fulfill({ body: pdf, contentType: 'application/octet-stream' }),
  );
  let signed: unknown;
  await page.route('**/api/hr/reminders', (r) => r.fulfill({ json: [] }));
  await page.route('**/api/hr/employees?*', (r) =>
    r.fulfill({ json: [person, { ...person, id: 'other', contract_draft_status: 'DRAFT' }] }),
  );
  await page.route('**/api/hr/employees/employee2/contract-draft', (r) => r.fulfill({ json: draft }));
  await page.route('**/api/admin/console/employees/employee2/signed-originals?prefill=true', (r) =>
    r.fulfill({ json: { id: 'original2', suggestedFields: { signedOn: '2026-05-30', monthlySalary: '9200' } } }),
  );
  await page.route('**/api/hr/employees/employee2/contract-draft/sign', (r) => {
    signed = r.request().postDataJSON();
    return r.fulfill({ json: { status: 'SIGNED' } });
  });
  await page.goto('/employees/contracts');
  await page.getByRole('button', { name: '归档合同', exact: true }).click();
  await page.getByRole('button', { name: '选择并归档' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toContainText('年度劳动合同');
  await expect(dialog).toContainText('2028-05-31');
  await expect(dialog.getByRole('combobox')).toHaveCount(0);
  await expect(dialog.getByText('确认归档')).toBeDisabled();
  await expect(dialog.locator('canvas')).toBeVisible();
  await capture(page, 'archive-check');
  await dialog.locator('input[type=file]').setInputFiles({
    name: 'sample.pdf',
    mimeType: 'application/pdf',
    buffer: Buffer.from('signed-fixture'),
  });
  await expect(dialog.getByLabel('签署日期（必填）')).toHaveValue('2026-05-30');
  await dialog.getByRole('checkbox').click();
  await dialog.getByText('确认归档').click();
  await expect(page.getByRole('status')).toContainText('签署件已归档');
  expect(signed).toEqual({
    signedConfirmed: true,
    signedOn: '2026-05-30',
    attachmentId: 'original2',
    monthlySalary: '9200',
    version: 4,
  });
});

test('核对已有草稿后使用保存返回的版本转待签，不自动签署', async ({ page }) => {
  await session(page);
  const { default: JSZip } = await import('jszip');
  const zip = new JSZip();
  zip.file('待签合同.docx', 'example');
  zip.file('待签合同.pdf', await page.pdf());
  const body = await zip.generateAsync({ type: 'nodebuffer' });
  const record = {
    id: 't',
    name: '周琳',
    contract_draft_status: 'DRAFT',
    contract_draft_title: '合同草稿',
    contract_draft_version: 1,
  };
  const fields = Object.fromEntries(
    ['employer', 'employee', 'work', 'benefits', 'pay', 'hours', 'term', 'protection', 'termination'].map(
      (k) => [k, '示例'],
    ),
  );
  let update, submit;
  await page.route('**/api/hr/reminders', (r) => r.fulfill({ json: [] }));
  await page.route('**/api/hr/employees?*', (r) => r.fulfill({ json: [record] }));
  await page.route('**/api/hr/employees/t/contract-draft', (r) => {
    if (r.request().method() === 'PUT') {
      update = r.request().postDataJSON();
      return r.fulfill({ json: { version: 2 } });
    }
    return r.fulfill({
      json: {
        employee_id: 't',
        version: 1,
        status: 'DRAFT',
        title: '合同草稿',
        starts_on: '2026-06-01',
        ends_on: '2027-06-01',
        fields,
      },
    });
  });
  await page.route('**/api/hr/contracts/prepare', (r) => r.fulfill({ body }));
  await page.route('**/api/hr/employees/t/contract-draft/submit', (r) => {
    submit = r.request().postDataJSON();
    record.contract_draft_status = 'PENDING_SIGNATURE';
    record.contract_draft_version = 3;
    return r.fulfill({ json: { version: 3, status: 'PENDING_SIGNATURE' } });
  });
  await page.goto('/employees/contracts');
  await page.getByRole('button', { name: '待签署', exact: true }).click();
  await page.getByText('核对草稿').click();
  await page.getByText('生成并预览 PDF').click();
  await page.getByText('确认转待签').click();
  await expect(page.getByText('选择并归档')).toBeVisible();
  expect(update).toMatchObject({ version: 1, title: '合同草稿', fields });
  expect(submit).toEqual({ version: 2 });
});

test('缺少 toHex 时合同可连续阅读，缩放和切换专注模式保留阅读位置', async ({ page, context }) => {
  await session(page);
  // Init scripts only affect the page. PDF.js computes the fingerprint in a separate worker.
  const withoutHex = 'delete Uint8Array.prototype.toHex;';
  await page.addInitScript(withoutHex);
  let workerChecked = false;
  await page.route('**/*pdf.worker*', async (route) => {
    const url = new URL(route.request().url());
    if (url.searchParams.has('url')) return route.continue();
    const response = await route.fetch();
    workerChecked = true;
    await route.fulfill({ response, body: `${withoutHex}\n${await response.text()}` });
  });
  const fixture = await context.newPage();
  await fixture.setContent(
    Array.from(
      { length: 9 },
      (_, i) => `<section style="break-before:${i ? 'page' : 'auto'}"><h1>Page ${i + 1}</h1></section>`,
    ).join(''),
  );
  const pdf = await fixture.pdf({ format: 'A4' });
  await fixture.close();
  const c = {
    id: 'scroll',
    employee_id: 'e1',
    title: '连续翻页合同（模拟签署）',
    employee_name: '林霁',
    status: 'SIGNED',
    version: 1,
    starts_on: '2026-05-18',
    ends_on: '2028-05-17',
    attachment_id: 'sample',
    pdfId: 'sample',
  };
  await page.route('**/api/hr/reminders', (r) => r.fulfill({ json: [] }));
  await page.route('**/api/hr/contracts?*', (r) => r.fulfill({ json: { items: [c], total: 1 } }));
  await page.route('**/api/hr/contracts/scroll', (r) => r.fulfill({ json: c }));
  await page.route('**/api/hr/contracts/scroll/history', (r) =>
    r.fulfill({ json: [{ version: 1, snapshot: c, hasPdf: true, originalState: 'AVAILABLE' }] }),
  );
  await page.route('**/api/hr/contracts/scroll/versions/1/pdf', (r) =>
    r.fulfill({ contentType: 'application/pdf', body: pdf }),
  );
  await page.goto('/employees/contracts');
  await page.getByText('查看详情').click();
  const area = page.locator('.pdf-scroll'),
    nav = page.locator('.pdf-nav');
  await expect(area.locator('canvas').first()).toBeVisible();
  expect(workerChecked).toBe(true);
  await expect(area.locator('[data-page]')).toHaveCount(9);
  await area.evaluate(
    (el) =>
      (el.scrollTop = (el.querySelector('[data-page="2"]') as HTMLElement).offsetTop - el.clientHeight / 3),
  );
  await expect(area.locator('canvas[aria-label="合同第 1 页"]')).toBeInViewport();
  await expect(area.locator('canvas[aria-label="合同第 2 页"]')).toBeInViewport();
  await expect(nav).toContainText('2 / 9');
  await capture(page, 'reading-continuous');
  await nav.getByRole('button', { name: '放大' }).click();
  await expect(nav).toContainText('125%');
  await expect(area.locator('canvas[aria-label="合同第 2 页"]')).toBeInViewport();
  await page.getByText('专注阅读').click();
  await expect(nav).toContainText('2 / 9');
  await nav.getByLabel('适应宽度').click();
  await expect(nav).toContainText('适宽');
  await area.evaluate((el) => (el.scrollTop = el.scrollHeight));
  await expect(nav).toContainText('9 / 9');
  await expect(area.locator('canvas[aria-label="合同第 9 页"]')).toBeInViewport();
  expect(await area.locator('canvas').count()).toBeLessThan(6);
  await nav.getByLabel('上一页').click();
  await expect(nav).toContainText('8 / 9');
  await area.evaluate((el) => (el.scrollTop = 0));
  await expect(nav).toContainText('1 / 9');
  await nav.getByLabel('下一页').click();
  await expect(nav).toContainText('2 / 9');
});

test('合同导入只读封面签署日期，匹配员工可切换新建或关联', async ({ page }) => {
  await session(page);
  let submitted: any;
  const batch = {
    batchId: 'b1',
    status: 'PARSING',
    totalFiles: 1,
    processedFiles: 0,
    validCount: 0,
    ignoredCount: 0,
    failedCount: 0,
    files: [{ itemId: 'i1', seqNo: 1, filename: '陈宁-劳动合同.pdf', status: 'PARSING', version: 1 }],
  };
  const report = {
    ...batch,
    status: 'REVIEW_READY',
    processedFiles: 1,
    validCount: 1,
    files: [{ itemId: 'i1', seqNo: 1, filename: '陈宁-劳动合同.pdf', status: 'VALID', version: 1 }],
    validItems: [
      {
        itemId: 'i1',
        seqNo: 1,
        filename: '陈宁-劳动合同.pdf',
        status: 'VALID',
        version: 1,
        rejectReason: null,
        ocrExcerpt: '劳动合同 乙方 陈宁 签署日期 2026-12-01',
        evidences: ['签署日期：2026-12-01'],
        warnings: [],
        matchAction: 'ATTACH_EXISTING',
        matchedEmployeeId: 'e1',
        avgConfidence: 0.98,
        fields: {
          matchedName: '陈宁',
          matchedAccount: 'chen',
          employeeVersion: 1,
          dutiesVersion: 0,
          sameNameOnly: true,
          name: '陈宁',
          phone: '13800000000',
          idCardNumber: '110105199001011234',
          gender: '女',
          departmentId: 'dept',
          teamId: 'team',
          managerId: 'admin',
          account: 'chen',
          password: 'fixture-password',
          proofType: 'EMPLOYMENT_CONTRACT',
          contractTitle: '劳动合同',
          startsOn: '2026-12-01',
          endsOn: '2028-11-30',
          signedOn: '2026-12-01',
          monthlySalary: '12000',
        },
      },
    ],
    ignoredItems: [],
    failedItems: [],
  };
  await page.route('**/api/admin/console/contracts/intake', (r) =>
    r.request().method() === 'POST'
      ? r.fulfill({ json: batch })
      : r.fulfill({ json: [] }),
  );
  await page.route('**/api/admin/console/contracts/intake/b1/events', (r) =>
    r.fulfill({ status: 200, contentType: 'text/event-stream', body: '' }),
  );
  await page.route('**/api/admin/console/contracts/intake/b1', (r) =>
    r.fulfill({ json: report }),
  );
  await page.route('**/api/admin/console/contracts/intake/b1/commit', (r) => {
    submitted = r.request().postDataJSON();
    return r.fulfill({ json: { batchId: 'b1', status: 'COMMITTED', items: [{}] } });
  });
  await page.goto('/employees');
  await page.getByRole('button', { name: '员工入职' }).click();
  await expect(page.getByRole('dialog', { name: '录入合同' })).toBeVisible();
  await page
    .locator('.studio input[type=file]')
    .setInputFiles({
      name: '陈宁-劳动合同.pdf',
      mimeType: 'application/pdf',
      buffer: Buffer.from('%PDF-fixture'),
    });
  await expect(page.getByRole('heading', { name: '待审核 · 1 份' })).toBeVisible({ timeout: 10000 });
  const signedOn = page.locator('label', { hasText: '签署日期（封面识别）' }).locator('input');
  await expect(signedOn).toHaveValue('2026-12-01');
  await expect(signedOn).not.toBeEditable();
  const owner = page.locator('label', { hasText: '员工归属' }).locator('select');
  await expect(owner).toHaveValue('ATTACH_EXISTING');
  await owner.selectOption('CREATE_NEW');
  await expect(page.locator('label', { hasText: '姓名（必填）' })).toBeVisible();
  await expect(
    page.locator('label', { hasText: '已确认不是匹配到的已有员工（必填）' }),
  ).toBeVisible();
  await owner.selectOption('ATTACH_EXISTING');
  await expect(page.locator('label', { hasText: '姓名（必填）' })).toHaveCount(0);
  await page.getByRole('checkbox', { name: '勾选 陈宁-劳动合同.pdf' }).click();
  await page
    .locator('label', { hasText: '已核对原件与签署信息（必填）' })
    .locator('[data-slot="checkbox"]')
    .click();
  await page.getByRole('button', { name: '确认录入（1）' }).click();
  await expect(page.getByText('已录入 1 份合同')).toBeVisible();
  expect(submitted.items[0]).toMatchObject({
    matchAction: 'ATTACH_EXISTING',
    employeeId: 'e1',
    contractTitle: '劳动合同',
  });
  expect(submitted.items[0]).not.toHaveProperty('signedOn');
  await capture(page, 'contract-intake');
});
