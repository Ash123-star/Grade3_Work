import { inject,onBeforeUnmount,ref,type InjectionKey } from 'vue';
import { requestKey } from '../shared/requestKey';
export interface Identity{id:string;name:string;role:string;status:string;must_change_password:boolean}
export type Row=Record<string,any>;
export class RequestError extends Error{constructor(readonly status:number,readonly code:string,message:string,readonly details:Row={}){super(message)}}
export async function request<T=Row>(path:string,token:string|null,signal:AbortSignal,body?:unknown,method=body===undefined?'GET':'POST',key?:string,file=false):Promise<T>{
  const form=body instanceof FormData;
  const res=await fetch('/api'+path,{signal,method,cache:'no-store',headers:{...(token?{Authorization:`Bearer ${token}`} :{}),...(key?{'Idempotency-Key':key}:{}),...(!form&&body!==undefined?{'Content-Type':'application/json'}:{})},body:form?body:JSON.stringify(body)});
  if(!res.ok){const e=await res.json().catch(()=>({}));throw new RequestError(res.status,e.code,e.message??`请求失败（${res.status}）`,e)}
  if(file)return await res.blob() as T;
  const text=await res.text();return text?JSON.parse(text):null as T;
}
export const scopeKey:InjectionKey<{user:Identity;token:string;denied:(s:string)=>void}>=Symbol();
export function useCrm(){
  const scope=inject(scopeKey)!;const lifetime=new AbortController();onBeforeUnmount(()=>lifetime.abort());
  const error=ref(''),busy=ref(false);
  const call=async<T=Row>(path:string,body?:unknown,method?:string,key?:string,file=false)=>{
    try{return await request<T>(path,scope.token,lifetime.signal,body,method,key,file)}
    catch(e){if(!lifetime.signal.aborted&&e instanceof RequestError&&e.status===401)scope.denied('登录已失效，请重新登录');throw e}
  };
  async function run(action:()=>Promise<unknown>){if(busy.value)return;busy.value=true;error.value='';try{await action()}catch(e){if(!lifetime.signal.aborted)error.value=e instanceof Error?e.message:'请求失败'}finally{busy.value=false}}
  async function download(path:string,name:string,stillAllowed=()=>true){const b=await call<Blob>(path,undefined,'GET',undefined,true);if(lifetime.signal.aborted||!stillAllowed())return;const a=document.createElement('a');a.href=URL.createObjectURL(b);a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000)}
  return {scope,call,run,download,error,busy,alive:()=>!lifetime.signal.aborted};
}
export function query(input:Record<string,unknown>){const params=new URLSearchParams();for(const [k,v] of Object.entries(input))if(typeof v==='string'&&v)params.set(k,v);return params.toString()}
export function commandKey(){let hash='',key='';return(body:unknown)=>{const h=JSON.stringify(body);if(h!==hash){hash=h;key=requestKey()}return key}}
