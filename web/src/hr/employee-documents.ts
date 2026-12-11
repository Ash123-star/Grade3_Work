// Personal data comes only from existing allowlisted API fields. Contract boilerplate is presentation-only.
export type Section={label:string;text:string;kind?:'signatures'};
export type EmployeeDocument={title:string;subtitle:string;sections:Section[]};
export const contractLabels:Record<string,string>={employer:'用人单位',employee:'员工姓名',term:'合同期限与试用约定',work:'工作内容及地点',hours:'工作时间与休假',pay:'劳动报酬',benefits:'社会保险与福利',protection:'劳动保护',termination:'变更、解除与争议处理',additional:'补充约定'};
const present=(value:unknown):string=>typeof value==='string'?value.trim():typeof value==='number'&&Number.isFinite(value)?String(value):'';
function sections(pairs:[string,unknown][]):Section[]{return pairs.map(([label,value])=>({label,text:present(value)})).filter(s=>s.text!=='');}
export function profileDocument(profile:Record<string,any>,person:Record<string,any>):EmployeeDocument{
 const states:Record<string,string>={ACTIVE:'已启用',DISABLED:'已停用',PENDING:'待确认'};
 const positions:Record<string,string>={GENERAL_MANAGER:'总经理',DEPUTY_GENERAL_MANAGER:'分管副总'};
 return {title:'员工档案',subtitle:'当前资料快照',sections:sections([
 ['姓名',profile.name],['部门',profile.department?.name||person.department_name],['团队',profile.team?.name],['岗位',positions[person.business_position]],['账号状态',states[profile.status]],['性别',profile.gender],['年龄',profile.age],['手机号',profile.phone],['邮箱',profile.email],['入职日期',profile.employmentStartDate],['工作职责',person.duties]
 ])};
}
// Simplified from the user-supplied 劳动合同（通用） P020210610345840579453.doc.
// Fixed clauses and paper signing lines never create database fields or overwrite saved draft terms.
export function contractDocument(draft:Record<string,any>):EmployeeDocument{
 const value=(key:string)=>present(draft.fields?.[key]);
 const demo:Record<string,string>={term:'固定期限：2027年1月1日至2029年12月31日',pay:'月工资 8,000 元，每月10日支付'};
 const hasDemo=Object.keys(demo).some(key=>!value(key));
 const term=(key:string,guide:string)=>value(key)?'已填写约定：'+value(key):demo[key]?'演示数据，非实际约定：'+demo[key]:'待填写：'+guide+'。';
 return {title:'劳动合同',subtitle:'未签草稿 · v'+draft.version+(hasDemo?' · 含前端演示数据，非实际约定':'')+' · 请核对并补全具体约定后签署',sections:[
 {label:'合同双方',text:'甲方（用人单位）：'+(value('employer')||'待填写')+'\n乙方（劳动者）：'+(value('employee')||'待填写')},
 {label:'订立原则',text:'甲乙双方依据《中华人民共和国劳动法》《中华人民共和国劳动合同法》等规定，在合法、公平、平等自愿、协商一致、诚实信用的基础上订立本合同。双方应如实说明与订立劳动合同直接相关的情况，并在签署前核对本合同内容。'},
 {label:'一、劳动合同期限与试用约定',text:term('term','合同期限类型、起止日期及试用期约定')+'\n双方应明确固定期限、无固定期限或以完成一定工作任务为期限的安排；如约定试用期，其期限与待遇应符合法律规定，不因本草稿自动产生试用期。'},
 {label:'二、工作内容和工作地点',text:term('work','工作岗位、职责及工作地点')+'\n乙方应按照双方约定履行岗位职责，遵守甲方依法制定并告知的劳动规章制度，按要求完成工作任务。涉及工作内容、岗位或地点的合同变更，双方应依法协商处理。'},
 {label:'三、工作时间和休息休假',text:term('hours','适用工时制度、工作安排及休假约定')+'\n甲方应依法安排工作时间，保障乙方休息休假权利。实行特殊工时制度的，应符合相应审批及适用要求。安排加班应依法履行程序，依法安排补休或支付加班工资，不得强迫或者变相强迫乙方加班。乙方依法享有法定节假日及带薪年休假等假期。'},
 {label:'四、劳动报酬',text:term('pay','工资标准、计发方式、支付时间及适用的试用期待遇')+'\n甲方应按照约定及时足额支付劳动报酬，并依法处理加班工资、社会保险个人缴费及个人所得税代扣代缴等事项。工资约定应符合适用的最低工资等规定。'},
 {label:'五、社会保险和福利待遇',text:'甲乙双方依法参加社会保险并履行各自的缴费义务。甲方按规定办理有关手续，依法执行福利待遇以及工伤、患病或非因工负伤等相关待遇规定。\n'+term('benefits','双方适用的社会保险及福利具体约定')},
 {label:'六、职业培训和劳动保护',text:'甲方应提供必要的岗位培训、符合要求的劳动条件和劳动保护用品，开展劳动安全卫生教育。涉及职业病危害的，应依法告知危害及防护措施，并按规定落实职业健康保护。乙方应遵守安全操作规程，有权拒绝违章指挥和强令冒险作业。\n'+term('protection','岗位劳动保护、劳动条件及职业危害防护约定')},
 {label:'七、合同变更、解除和终止',text:'变更劳动合同应依法协商并采用书面形式；解除或终止劳动合同应依照法律规定履行相应程序。乙方应配合办理工作交接，甲方依法办理解除或终止证明、档案和社会保险关系转移，以及适用的经济补偿等事项。\n'+term('termination','合同变更、解除、终止及争议处理的具体约定')},
 {label:'八、劳动争议处理',text:'履行本合同发生劳动争议时，双方可以依法协商解决、申请调解或劳动仲裁；依法可以提起诉讼的，向有管辖权的人民法院提出。任何约定不得排除劳动者依法享有的救济权利。'},
 {label:'九、补充约定',text:(value('additional')?'已填写约定：'+value('additional'):'补充约定尚未填写；如双方另有约定，可在现有草稿中补充。')+ '\n涉及保密、竞业限制、专项培训服务期等事项的，应依法另行协商并明确双方权利义务，不因生成本草稿自动适用。'},
 {label:'十、签署与文本保管',text:'双方应在签署前核对合同内容并补全尚未明确的具体约定。本合同经双方依法签字或者盖章后生效，由甲乙双方各执一份。下载、预览或打印本草稿不代表已经签署；完成签署后通过原有合同归档流程保存原件。'},
 {label:'签署栏',kind:'signatures',text:'甲方（盖章）及法定代表人或委托代理人签字：________________\n签署日期：________年____月____日\n乙方（劳动者签字）：________________\n签署日期：________年____月____日'}
 ]};
}
export async function wordBlob(document:EmployeeDocument):Promise<Blob>{
 const {Document,Paragraph,TextRun,HeadingLevel,Packer,Footer,AlignmentType,PageNumber}=await import('docx');
 const children=[new Paragraph({text:document.title,heading:HeadingLevel.TITLE}),new Paragraph({children:[new TextRun({text:document.subtitle,color:'66746B',size:21})],spacing:{after:360}})];
 for(const section of document.sections){children.push(new Paragraph({text:section.label,heading:HeadingLevel.HEADING_2,keepNext:true}));const lines=section.text.split(/\r?\n/);for(const [index,line] of lines.entries())children.push(new Paragraph({children:[new TextRun({text:line,font:'Microsoft YaHei',size:22})],keepNext:section.kind==='signatures'&&index<lines.length-1,spacing:{before:section.kind==='signatures'&&index%2===0?900:0,after:160}}));}
 return Packer.toBlob(new Document({creator:'潘多拉工作台',title:document.title,description:document.subtitle,styles:{default:{document:{run:{font:'Microsoft YaHei',size:22}}}},sections:[{footers:{default:new Footer({children:[new Paragraph({alignment:AlignmentType.CENTER,children:[new TextRun({children:['第 ',PageNumber.CURRENT,' 页'],size:18,color:'66746B'})]})]})},properties:{page:{size:{width:11906,height:16838},margin:{top:1134,right:1134,bottom:1134,left:1134}}},children}]}));
}
export function downloadBlob(blob:Blob,name:string){const url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download=name.replace(/[\\/:*?"<>|]/g,'_');a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);}
export function printDocument(document:EmployeeDocument):()=>void{
 const frame=window.document.createElement('iframe');frame.title='打印预览';frame.style.cssText='position:fixed;width:1px;height:1px;bottom:0;right:0;border:0';window.document.body.append(frame);
 const doc=frame.contentDocument!;doc.title=document.title;const style=doc.createElement('style');style.textContent='@page{size:A4;margin:20mm}body{font:11pt/1.8 "Microsoft YaHei",sans-serif;color:#213329}h1{font-size:24pt}h2{font-size:13pt;break-after:avoid}section{margin:18pt 0}p{white-space:pre-wrap;overflow-wrap:anywhere}small{color:#65736b}';doc.head.append(style);
 const heading=doc.createElement('h1');heading.textContent=document.title;doc.body.append(heading);const subtitle=doc.createElement('small');subtitle.textContent=document.subtitle;doc.body.append(subtitle);
 for(const s of document.sections){const section=doc.createElement('section'),h=doc.createElement('h2');h.textContent=s.label;section.append(h);if(s.kind==='signatures'){section.style.breakInside='avoid';s.text.split('\n').forEach((line,index)=>{const p=doc.createElement('p');p.textContent=line;p.style.marginTop=index%2===0?'16mm':'2mm';section.append(p);});}else{const p=doc.createElement('p');p.textContent=s.text;section.append(p);}doc.body.append(section);}
 const cleanup=()=>frame.remove();frame.contentWindow!.addEventListener('afterprint',cleanup,{once:true});frame.contentWindow!.focus();frame.contentWindow!.print();return cleanup;
}
