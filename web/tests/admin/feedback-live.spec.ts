import {test,expect} from '@playwright/test';
import {randomUUID} from 'node:crypto';

// Synthetic users are provisioned only in an isolated local database, never production.
test('Web 活动钻取、权益金额与员工草稿真实回读 @feedback-live',async({page},info)=>{
 test.setTimeout(90000);
 const password=process.env.FEEDBACK_LIVE_PASSWORD;
 test.skip(!password||!/^http:\/\/127\.0\.0\.1:\d+$/.test(process.env.VITE_API_TARGET??''),'仅在隔离本机服务运行');
 const suffix=info.project.name+'-'+Date.now();
 async function sign(account:string){const r=await page.request.post('/api/auth/login',{data:{account,password}});expect(r.status()).toBe(200);return r.json();}
 const admin=await sign('feedback-admin'),founder=await sign('feedback-founder'),employee=await sign('feedback-employee');
 const headers=(token:string)=>({Authorization:'Bearer '+token,'Idempotency-Key':randomUUID()});
 async function post(path:string,token:string,data:unknown,status=201){const r=await page.request.post('/api'+path,{headers:headers(token),data});expect(r.status(),await r.text()).toBe(status);return r.json();}
 const customer=await post('/customers',founder.token,{kind:'ENTERPRISE',name:'联调客户'+suffix,source:'SALON'});
 const activity=await post('/offline-activities',admin.token,{kind:'SALON',title:'联调沙龙'+suffix,businessDate:'2026-12-11'});
 await post('/offline-deliveries',admin.token,{customerId:customer.id,activityId:activity.id,ownerId:'feedback-employee',participants:[]});
 const other=await post('/offline-activities',admin.token,{kind:'SALON',title:'另一场活动'+suffix,businessDate:'2026-12-10'});
 await post('/offline-deliveries',admin.token,{customerId:customer.id,activityId:other.id,ownerId:'feedback-employee',participants:[]});
 const template=await page.request.get('/api/commerce/imports/member-orders/template?format=csv',{headers:headers(admin.token)});expect(template.ok()).toBeTruthy();
 const order='feedback-'+suffix;
 const csv=(await template.text()).trimEnd()+'\n'+`1,合成客户,2026/1/2,,2000,0,0,${order},代收人,,合成地址,,,,会员,10000,10000,完成,已支付,2026/1/2`;
 const confirmed=await page.request.post('/api/commerce/member-value/'+customer.id+'/imports',{headers:headers(admin.token),multipart:{file:{name:'fixture.csv',mimeType:'text/csv',buffer:Buffer.from(csv)},confirmation:{name:'confirmation.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify({completeHistory:true,cutoffNote:'合成完整历史',orders:[{orderNo:order,memberProduct:true,memberPaid:'10000'}]}))}}});
 expect(confirmed.status(),await confirmed.text()).toBe(200);
 async function login(account:string,path:string){await page.goto(path);await page.getByLabel('账号',{exact:true}).fill(account);await page.getByLabel('登录密码',{exact:true}).fill(password!);await page.getByRole('button',{name:'登录',exact:true}).click();}
 await login('feedback-admin','/activities');
 await page.getByLabel('关键词',{exact:true}).fill(activity.title);await page.getByRole('button',{name:'查询',exact:true}).click();
 await expect(page.getByRole('button',{name:'参与名单',exact:true})).toHaveCount(1);
 await page.getByRole('button',{name:'参与名单',exact:true}).click();await page.getByRole('button',{name:customer.name+' · 1 条记录',exact:true}).click();
 const list=page.getByRole('dialog',{name:customer.name+' · 本次活动记录',exact:true});await expect(list).not.toContainText(other.title);
 await list.getByRole('button',{name:activity.title+' · 2026-12-11',exact:true}).click();
 await expect(page.getByRole('dialog',{name:activity.title,exact:true})).toContainText('联调员工');
 await page.screenshot({path:`../output/frontend-feedback/live-activity-${info.project.name}.png`});
 await page.keyboard.press('Escape');await page.keyboard.press('Escape');await page.keyboard.press('Escape');
 await page.getByRole('button',{name:'打开账户菜单'}).click();await page.getByRole('button',{name:'退出登录',exact:true}).click();await login('feedback-founder','/crm/customers/'+customer.id);
 const money=page.getByRole('region',{name:'会员金额'});await expect(money).toContainText('10,000.00 元');await expect(money).toContainText('2,000.00 元');await expect(money).toContainText('8,000.00 元');
 await money.getByRole('button',{name:'查看权益流水'}).click();await expect(page.getByRole('dialog',{name:'会员权益流水'})).toContainText('期初已兑现权益');
 await page.screenshot({path:`../output/frontend-feedback/live-money-${info.project.name}.png`});await page.keyboard.press('Escape');
 await page.getByRole('button',{name:'打开账户菜单'}).click();await page.getByRole('button',{name:'退出登录',exact:true}).click();await login('feedback-admin','/employees');
 await page.getByRole('treeitem',{name:'联调员工，员工',exact:true}).click();await page.getByRole('button',{name:'合同',exact:true}).click();
 await expect(page.getByRole('heading',{name:'联调员工的文件'})).toBeVisible();await page.getByRole('button',{name:'编辑与归档'}).click();await page.getByRole('button',{name:'填写合同草稿'}).click();
 const work='客户沟通 '+suffix;await page.getByLabel('工作内容及地点').fill(work);await page.getByRole('button',{name:'保存草稿'}).click();await expect(page.getByRole('status')).toHaveText('草稿已保存，尚未签署');
 await page.getByRole('button',{name:'关闭草稿'}).click();await page.getByRole('button',{name:'填写合同草稿'}).click();await expect(page.getByLabel('工作内容及地点')).toHaveValue(work);
 await page.getByRole('button',{name:'关闭草稿'}).click();await page.getByRole('dialog',{name:'编辑档案与归档合同',exact:true}).getByRole('button',{name:'关闭面板',exact:true}).click();
 await expect(page.locator('.document-sheet')).toContainText(work);
 const download=page.waitForEvent('download');await page.getByRole('button',{name:'下载 Word'}).click();await (await download).saveAs(`../output/frontend-feedback/live-contract-${info.project.name}.docx`);
 await page.screenshot({path:`../output/frontend-feedback/live-contract-${info.project.name}.png`});
 expect((await page.request.get('/api/hr/contracts?employeeId=feedback-employee',{headers:headers(employee.token)})).status()).toBe(403);
 expect((await page.request.get('/api/offline-deliveries?activityId=unknown&customerId='+encodeURIComponent(customer.id),{headers:headers(admin.token)})).status()).toBe(404);
 const bad=await page.request.post('/api/auth/register',{data:{account:'invalid-'+suffix,name:'111',phone:'13900000005',password,departmentId:'unknown'}});expect(bad.status()).toBe(400);expect((await bad.json()).code).toBe('INVALID_NAME');
});
