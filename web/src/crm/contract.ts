import {orderStatuses} from '../commerce/api';
export type CustomerType='INDIVIDUAL'|'ENTERPRISE';
export const labels:Record<string,string>={kind:'客户类型',name:'客户名称',gender:'性别',birthDate:'生日',phone:'联系电话',email:'联系邮箱',wechat:'微信号',address:'地址',creditCode:'信用代码',industry:'行业',companyScale:'企业规模',website:'网站',companyProfile:'企业简介',source:'获客渠道',tier:'等级',lifecycleStage:'生命周期',tags:'标签',externalId:'商城外部编号',note:'备注',ownerName:'我方跟进负责人',ownerId:'我方跟进负责人',contacts:'企业联系人',lastFollowUpAt:'最近跟进时间',status:'状态',title:'标题',content:'内容'};
export const options:Record<string,Record<string,string>>={
  kind:{INDIVIDUAL:'个人客户',ENTERPRISE:'企业客户'},status:{ACTIVE:'有效',ARCHIVED:'归档'},gender:{男:'男',女:'女'},
  companyScale:{MICRO:'微型',SMALL:'小型',MEDIUM:'中型',LARGE:'大型'},source:{MALL:'商城',PERFORMANCE:'赛演',PRIVATE_BANQUET:'私宴',COMPANY_VISIT:'参访',SALON:'沙龙',PARTNER_REFERRAL:'伙伴推荐',OTHER:'其他'},
  tier:{NORMAL:'普通客户',VIP:'VIP客户'},lifecycleStage:{LEAD:'线索',PROSPECT:'潜客',ACTIVE_CUSTOMER:'活跃',AT_RISK:'流失风险',ARCHIVED:'归档'},
  followUpType:{PHONE:'电话',WECHAT:'微信',VISIT:'拜访',BANQUET:'宴请',EVENT:'活动',CALLBACK:'回访',OTHER:'其他'},
  decisionRole:{DECISION_MAKER:'决策人',INFLUENCER:'影响人',PROCUREMENT:'采购',FINANCE:'财务',OTHER:'其他'},
  orderStatus:orderStatuses,activityStatus:{SCHEDULED:'待举行',ENDED:'已结束'},deliveryStatus:{PENDING:'待交付',DELIVERED:'已交付'},
};
export const enterprise=['creditCode','industry','companyScale','website','companyProfile','contacts'];
export const directoryAdvancedKeys=['tier','source','lifecycleStage','tag','status','silentDays','sort','ownerId'];
export const directoryKeys=['search','kind',...directoryAdvancedKeys,'cursor'];
export function show(key:string,value:unknown):string{
  if(value==null||value==='')return '未填写';
  if(['orderedAt','createdAt','nextFollowUpAt','lastFollowUpAt'].includes(key)&&Number.isFinite(Date.parse(String(value))))
    return new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai',dateStyle:'short',timeStyle:'short'}).format(new Date(String(value)));
  if(key==='isPrimary')return value?'主联系人':'';
  if(key==='tier'&&['STANDARD','SILVER','GOLD','BLACK_VIP','STRATEGIC'].includes(String(value)))
    return value==='STANDARD'?'普通客户':'VIP客户';
  if(Array.isArray(value))return value.map(v=>typeof v==='object'?Object.entries(v).filter(([k,x])=>k!=='id'&&x).map(([k,x])=>show(k,x)).join(' · '):v).join('、')||'无';
  return options[key]?.[String(value)]??String(value);
}
