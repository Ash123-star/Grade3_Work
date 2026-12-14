// Web 预校验与服务端 EmployeeInput 同步维护；保存仍以服务端结果为准。
export function ageFromIdCard(value: unknown): number | null {
  if (typeof value !== 'string') return null;
  const card=value.trim().toUpperCase();
  if (!/^[0-9]{17}[0-9X]$/.test(card)) return null;
  const weights=[7,9,10,5,8,4,2,1,6,3,7,9,10,5,8,4,2];
  if(card[17]!=='10X98765432'[weights.reduce((sum,w,i)=>sum+Number(card[i])*w,0)%11]) return null;
  const year=Number(card.slice(6,10)), month=Number(card.slice(10,12)), day=Number(card.slice(12,14));
  const birth=new Date(Date.UTC(year,month-1,day));
  if (birth.getUTCFullYear()!==year || birth.getUTCMonth()+1!==month || birth.getUTCDate()!==day) return null;
  const parts=Object.fromEntries(new Intl.DateTimeFormat('en-US',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'}).formatToParts(new Date()).map(part=>[part.type,part.value]));
  const nowYear=Number(parts.year),nowMonth=Number(parts.month),nowDay=Number(parts.day);
  if(year<1900 || year>nowYear || year===nowYear && (month>nowMonth || month===nowMonth && day>nowDay)) return null;
  return nowYear-year-(nowMonth<month || nowMonth===month && nowDay<day ? 1 : 0);
}
export function nameError(raw: string): string {
  const name=raw.normalize('NFC').trim();
  return !/[\p{Cc}\p{Cf}]/u.test(raw) && [...name].length>=2 && [...name].length<=50 && /^[\p{L}][\p{L}\p{M}]*(?:[ ·'’\-][\p{L}][\p{L}\p{M}]*)*$/u.test(name) ? '' : '姓名须为2–50个字符，可用汉字、字母及姓名内部的空格、·、连字符或撇号，不能包含数字、表情或连续分隔符';
}
export function phoneError(phone: string): string {
  if(!/^[0-9]{11}$/.test(phone)) return '手机号须为11位数字';
  return /^(?:1(?:3[0-9]|4[57]|5[0-35-9]|6[2567]|7[0135-8]|8[0-9]|9[0-35-9])[0-9]{8}|1610[0-9]{7})$/.test(phone) ? '' : '手机号号段无效，请填写大陆公众移动手机号码';
}
