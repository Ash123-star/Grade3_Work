import {test,expect,type Page} from '@playwright/test';
import {inflateRawSync} from 'node:zlib';
import {readFile} from 'node:fs/promises';
const admin={id:'admin',name:'林管理员',role:'ADMIN',status:'ACTIVE',must_change_password:false};
const people=[{id:'boss',name:'张负责人',role:'FOUNDER',status:'ACTIVE'},{id:'person',name:'陈小雨',role:'EMPLOYEE',manager_id:'boss',department:'产品部',department_id:'product',status:'ACTIVE'},{id:'orphan',name:'未配置人员',manager_id:'missing',status:'DISABLED'},{id:'cycle1',name:'循环甲',manager_id:'cycle2',status:'ACTIVE'},{id:'cycle2',name:'循环乙',manager_id:'cycle1',status:'ACTIVE'}];
async function setup(page:Page){
 let permitted=true;const reads:string[]=[];
 await page.route('**/api/**',async route=>{const path=new URL(route.request().url()).pathname;reads.push(path);const json=(data:unknown,status=200)=>route.fulfill({status,json:data});
 if(path==='/api/auth/login')return json({token:'fixture'});if(path==='/api/auth/me')return json(admin);
 if(path==='/api/hr/me')return permitted?json({admin:true,manage:true}):json({message:'人事权限已撤销'},403);
 if(path==='/api/admin/console/employees'){const cursor=Number(new URL(route.request().url()).searchParams.get('cursor'));return json({items:cursor?people.slice(2):people.slice(0,2),total:people.length,nextCursor:cursor?'5':'2'});}
 if(path==='/api/admin/console/departments')return json([{id:'product',name:'产品部'}]);if(path==='/api/admin/console/teams'||path==='/api/admin/console/managers')return json([]);
 if(path==='/api/admin/console/priorities'||path==='/api/admin/console/history')return json({items:[],total:0,nextCursor:'0'});
 if(path==='/api/profiles/admin')return json({name:'林管理员',phone:'13900000000'});
 if(path==='/api/profiles/person')return json({name:'陈小雨',department:{name:'产品部'},phone:'13912345678',age:31,email:'',profile:{secret:'不允许输出',education:'不允许输出'}});
 if(path==='/api/hr/employees')return json([{id:'person',name:'陈小雨',duties:'客户沟通',contract_draft_version:1}]);
 if(path.endsWith('/contract-draft'))return json({employee_id:'person',version:1,fields:{employee:'陈小雨',work:'客户沟通 <script>不能执行</script>',pay:'',invented:'不允许输出'}});
 if(path==='/api/hr/contracts')return json({items:[{id:'archive',employee_id:'person',title:'已归档合同',attachment_id:'attachment'}],total:1});
 if(path==='/api/hr/contracts/archive')return json({id:'archive',employee_id:'person',title:'已归档合同',attachment_id:'attachment'});
 if(path==='/api/attachments/attachment')return route.fulfill({contentType:'text/plain',body:'原始归档附件'});
 return json([]);
 });
 return {revoke:()=>{permitted=false},reads};
}
async function login(page:Page,path='/'){await page.goto(path);await page.getByLabel('账号',{exact:true}).fill('admin');await page.getByLabel('登录密码').fill('example-password');await page.getByRole('button',{name:'登录',exact:true}).click();}
function documentXml(data:Buffer){for(let i=0;i<data.length-46;i++){if(data.readUInt32LE(i)!==0x02014b50)continue;const nameLength=data.readUInt16LE(i+28),name=data.subarray(i+46,i+46+nameLength).toString();if(name!=='word/document.xml')continue;const size=data.readUInt32LE(i+20),offset=data.readUInt32LE(i+42),start=offset+30+data.readUInt16LE(offset+26)+data.readUInt16LE(offset+28);return inflateRawSync(data.subarray(start,start+size)).toString();}throw new Error('Word 正文缺失');}

test('默认事项、六个菜单和底部账户入口',async({page},info)=>{await setup(page);await login(page);await expect(page).toHaveURL(/\/items$/);await expect(page.getByRole('navigation').getByRole('link')).toHaveText(['公司重要事项','商城经营','申请与审核','员工管理','客户管理','线下活动管理']);await page.getByRole('button',{name:'打开账户菜单'}).click();await page.getByRole('button',{name:'个人信息',exact:true}).click();await expect(page.getByRole('dialog',{name:'个人信息'})).toContainText('13900000000');await expect(page.getByRole('dialog')).not.toContainText('邮箱');await page.keyboard.press('Escape');await page.getByRole('button',{name:'打开账户菜单'}).click();await page.getByRole('button',{name:'修改记录',exact:true}).click();await expect(page).toHaveURL(/\/audit$/);await page.screenshot({path:`../output/frontend-feedback/account-${info.project.name}.png`});});

test('汇报树读取多页、搜索保留祖先、循环和失联关系仍可见',async({page},info)=>{const state=await setup(page);await login(page,'/employees');await expect(page.getByRole('link',{name:'合同归档与提醒'})).toHaveAttribute('href','/employees/contracts');await expect(page.getByRole('treeitem',{name:'陈小雨，员工'})).toBeVisible();expect(state.reads.filter(p=>p==='/api/admin/console/employees').length).toBe(2);await expect(page.getByText('上级不在当前目录')).toBeVisible();await expect(page.getByText('汇报关系异常').first()).toBeVisible();await page.getByRole('button',{name:'全部展开'}).click();await expect(page.getByRole('treeitem')).toHaveCount(5);await page.getByLabel('搜索员工').fill('陈小雨');await expect(page.getByRole('treeitem')).toHaveCount(2);await expect(page.getByRole('treeitem').first()).toContainText('上级路径');await page.getByRole('treeitem').first().focus();await page.keyboard.press('ArrowDown');await page.keyboard.press('Enter');await expect(page.getByRole('dialog',{name:'员工详情'})).toContainText('陈小雨');await expect(page.getByRole('button',{name:'档案',exact:true})).toBeVisible();await expect(page.getByRole('button',{name:'合同',exact:true})).toBeVisible();await page.keyboard.press('Escape');await page.getByLabel('搜索员工').fill('');await page.screenshot({path:`../output/frontend-feedback/tree-${info.project.name}.png`});expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);});

test('档案和合同只预览及导出已保存白名单字段，原件可下载',async({page},info)=>{await setup(page);await login(page,'/employees/person/files');const preview=page.getByRole('region',{name:'文件预览'});await expect(preview).toContainText('客户沟通');await expect(preview).not.toContainText('邮箱');await expect(preview).not.toContainText('不允许输出');await page.getByRole('button',{name:'劳动合同草稿'}).click();await expect(preview).toContainText('未签草稿');await expect(preview).toContainText('四、劳动报酬');await expect(preview).toContainText('月工资 8,000 元，每月10日支付');await expect(preview.locator('script')).toHaveCount(0);const waiting=page.waitForEvent('download');await page.getByRole('button',{name:'下载 Word'}).click();const download=await waiting;expect(download.suggestedFilename()).toBe('陈小雨-劳动合同.docx');const file=`../output/frontend-feedback/contract-${info.project.name}.docx`;await download.saveAs(file);const xml=documentXml(await readFile(file));expect(xml).toContain('陈小雨');expect(xml).toContain('&lt;script&gt;');expect(xml).toContain('四、劳动报酬');expect(xml).toContain('签署栏');expect(xml).toContain('月工资 8,000 元，每月10日支付');expect(xml).not.toContain('不允许输出');await page.screenshot({path:`../output/frontend-feedback/files-${info.project.name}.png`});await page.getByRole('button',{name:'已归档合同'}).click();const original=page.waitForEvent('download');await page.getByRole('button',{name:'下载原文件'}).click();const saved=await original;expect((await readFile((await saved.path())!)).toString()).toBe('原始归档附件');expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);});

test('下载和打印重新检查人事权限，拒绝后清空资料',async({page})=>{for(const action of ['下载 Word','打印']){const state=await setup(page);await login(page,'/employees/person/files');await expect(page.locator('.document-sheet')).toContainText('陈小雨');state.revoke();let downloads=0;page.on('download',()=>downloads++);await page.getByRole('button',{name:action,exact:true}).click();await expect(page.getByRole('alert')).toHaveText('人事权限已撤销');await expect(page.locator('.document-sheet')).toHaveCount(0);expect(downloads).toBe(0);await page.evaluate(()=>sessionStorage.clear());await page.unroute('**/api/**');}});


test('档案 Word 与独立打印页省略缺失字段并保留正文',async({page},info)=>{
 await setup(page);await login(page,'/employees/person/files');await expect(page.locator('.document-sheet')).toContainText('陈小雨');
 const download=page.waitForEvent('download');await page.getByRole('button',{name:'下载 Word'}).click();const result=await download;const file=`../output/frontend-feedback/profile-${info.project.name}.docx`;await result.saveAs(file);const xml=documentXml(await readFile(file));expect(xml).toContain('员工档案');expect(xml).toContain('客户沟通');expect(xml).not.toContain('邮箱');expect(xml).not.toContain('不允许输出');
 // Replace only the native print dialog; capture the actual isolated print document.
 await page.evaluate(()=>{const append=Element.prototype.append;Element.prototype.append=function(...nodes:(Node|string)[]){append.apply(this,nodes);for(const node of nodes)if(node instanceof HTMLIFrameElement&&node.title==='打印预览')node.contentWindow!.print=()=>{(window as any).__printed=node.contentDocument!.body.textContent;};};});
 await page.getByRole('button',{name:'打印',exact:true}).click();await expect.poll(()=>page.evaluate(()=>(window as any).__printed)).toContain('客户沟通');const printed=await page.evaluate(()=>(window as any).__printed);expect(printed).toContain('陈小雨');expect(printed).not.toContain('邮箱');expect(printed).not.toContain('公司重要事项');expect(printed).not.toContain('不允许输出');
});


test('仅单位姓名的草稿仍保留基本合同条款，保存的约定不会被模板替换',async({page},info)=>{
 const state=await setup(page);let fields:Record<string,string>={employer:'合成企业',employee:'陈小雨'};const writes:string[]=[];
 await page.route('**/api/hr/employees/person/contract-draft',route=>{if(route.request().method()!=='GET')writes.push(route.request().method());return route.fulfill({json:{employee_id:'person',version:1,fields}});});
 await login(page,'/employees/person/files?tab=contracts');const preview=page.locator('.document-sheet');
 for(const title of ['劳动合同期限与试用约定','工作内容和工作地点','工作时间和休息休假','劳动报酬','社会保险和福利待遇','职业培训和劳动保护','合同变更、解除和终止','劳动争议处理','补充约定','签署与文本保管','签署栏'])await expect(preview).toContainText(title);
 await expect(preview).toContainText('固定期限：2027年1月1日至2029年12月31日');await expect(preview).toContainText('合成企业');await expect(preview).toContainText('演示数据，非实际约定');await expect(preview).not.toContainText('居民身份证');
 const pending=page.waitForEvent('download');await page.getByRole('button',{name:'下载 Word'}).click();const file=`../output/frontend-feedback/basic-contract-${info.project.name}.docx`;await (await pending).saveAs(file);const xml=documentXml(await readFile(file));expect(xml).toContain('劳动报酬');expect(xml).toContain('签署栏');expect(xml).toContain('月工资 8,000 元，每月10日支付');
 await page.screenshot({path:`../output/frontend-feedback/basic-contract-${info.project.name}.png`,fullPage:true});
 fields={...fields,additional:'合成补充约定',pay:'月工资 9876 元，每月 10 日支付',term:'2027年1月1日至2028年12月31日'};
 await page.getByRole('button',{name:'刷新',exact:true}).click();await expect(preview).toContainText('月工资 9876 元，每月 10 日支付');await expect(preview).not.toContainText('月工资 8,000 元，每月10日支付');await expect(preview).not.toContainText('演示数据');await expect(preview).toContainText('合成补充约定');await expect(preview).toContainText('不因生成本草稿自动适用');
 await page.evaluate(()=>{const append=Element.prototype.append;Element.prototype.append=function(...nodes:(Node|string)[]){append.apply(this,nodes);for(const node of nodes)if(node instanceof HTMLIFrameElement&&node.title==='打印预览')node.contentWindow!.print=()=>{(window as any).__printed=node.contentDocument!.body.textContent;};};});
 await page.getByRole('button',{name:'打印',exact:true}).click();await expect.poll(()=>page.evaluate(()=>(window as any).__printed)).toContain('月工资 9876 元，每月 10 日支付');expect(await page.evaluate(()=>(window as any).__printed)).toContain('签署栏');expect(writes).toEqual([]);expect(state.reads).toContain('/api/hr/me');
});
