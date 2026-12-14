import {onBeforeUnmount,ref,shallowRef} from 'vue';
import {commandKey,request,RequestError} from './api';

export type Person={id:string;name:string;title?:string};
export type Owner=Person & {status:string;total:number;covered:number;due:number;late:number};
export type Overview={
  counts:Record<string,number>;team:Owner[];
  wallet:{today:string;balance:string;total:string;used:string};
  trend:{added:number;vip:number;due:number}[];
};
export type HandoffOptions={people:Person[];history:{source:string;recipient:string;amount:number;time:string;reason:string}[]};
export type Customer={
  id:string;version:number;name:string;tier:string;kind:string;phase:string;owners:string|null;
  created:string;lastDate:string|null;due:string|null;birthday:string|null;method:string|null;
  idle:number;dueDays:number|null;birthDays:number|null;revision:number;occurrence:string|null;
};
export type Page={total:number;items:Customer[]};
export const pageSize=10;
export function listPath(filter:string,search:string,page:number,owner='',handled=false,limit=pageSize){
  return '/customers?'+new URLSearchParams({filter,owner,search:search.trim(),handled:String(handled),
    offset:String((page-1)*limit),limit:String(limit)});
}

// Each mounted view owns one replaceable read and one non-interruptible submission.
export function useOperations<T>(token:string,denied:(message:string)=>void){
  const data=shallowRef<T>(),loading=ref(false),saving=ref(false),error=ref(''),key=commandKey();
  let read:AbortController|undefined,write:AbortController|undefined;
  onBeforeUnmount(()=>{read?.abort();write?.abort()});
  function fail(e:unknown,timedOut:boolean){
    if(e instanceof RequestError && [401,403].includes(e.status)){
      data.value=undefined;
      denied('登录已失效或管理员权限已变更，请重新登录');
    }else error.value=timedOut?'请求超时，请重试':e instanceof RequestError?e.message:'请求失败，请检查网络后重试';
  }
  async function load(path:string){
    read?.abort();
    const ctrl=read=new AbortController();
    const timer=setTimeout(()=>ctrl.abort('timeout'),20000);
    loading.value=true;error.value='';data.value=undefined;
    try{
      const result=await request<T>('/customer-operations'+path,token,ctrl.signal);
      if(!ctrl.signal.aborted)data.value=result;
    }catch(e){
      if(ctrl===read&&(!ctrl.signal.aborted||ctrl.signal.reason==='timeout'))fail(e,ctrl.signal.aborted);
    }finally{
      clearTimeout(timer);
      if(ctrl===read)loading.value=false;
    }
  }
  async function submit(path:string,body:unknown,onSuccess:()=>void,onStale:()=>void){
    if(saving.value||loading.value)return;
    const ctrl=write=new AbortController();
    const timer=setTimeout(()=>ctrl.abort('timeout'),45000);
    saving.value=true;error.value='';
    try{
      await request('/customer-operations'+path,token,ctrl.signal,body,'POST',key(body));
      if(!ctrl.signal.aborted)onSuccess();
    }catch(e){
      if(ctrl.signal.aborted&&ctrl.signal.reason!=='timeout')return;
      if(e instanceof RequestError&&[404,409].includes(e.status))onStale();
      else fail(e,ctrl.signal.aborted);
    }finally{clearTimeout(timer);saving.value=false}
  }
  return {data,loading,saving,error,load,submit};
}
