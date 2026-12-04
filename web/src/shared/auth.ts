export const tokenKey='workpanel-token';
export function initializeSession(){
  for(const key of ['hr-token','workpanel-crm-token'])sessionStorage.removeItem(key);
  return sessionStorage.getItem(tokenKey)||'';
}
export function destination(value:unknown){
  if(typeof value!=='string'||!/^\/(?!\/)/.test(value)||value.includes('\\'))return '/';
  const url=new URL(value,location.origin);
  return url.origin===location.origin && !['/login','/change-password'].includes(url.pathname)
    ? url.pathname+url.search+url.hash : '/';
}
