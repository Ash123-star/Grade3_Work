<script setup lang="ts">
import {ref,onMounted,onBeforeUnmount} from 'vue';
import {commandKey,request,RequestError,type Row} from '../crm/api';
import DetailDrawer from '../shared/DetailDrawer.vue';
import ActivityParticipation from './ActivityParticipation.vue';
const props=defineProps<{token:string}>(),emit=defineEmits<{denied:[message:string]}>();
const ctrl=new AbortController(),types:Record<string,string>={PERFORMANCE:'赛演',PRIVATE_BANQUET:'私宴',COMPANY_VISIT:'企业参访',SALON:'沙龙'};
const search=ref(''),status=ref('ACTIVE'),kind=ref(''),page=ref<Row>({items:[]}),offset=ref(0);
const draft=ref<Row>(),preview=ref<Row>(),skip=ref(false),busy=ref(false),error=ref(''),message=ref('');
const activity=ref<Row>();
let saveKey=commandKey(),importKey=commandKey();
const call=<T=Row>(path:string,body?:unknown,method?:string,key?:string,file=false)=>request<T>('/offline-activities'+path,props.token,ctrl.signal,body,method,key,file);
async function run(action:()=>Promise<void>){
  if(busy.value)return;busy.value=true;error.value='';message.value='';
  try{await action()}catch(e){if(ctrl.signal.aborted)return;if(e instanceof RequestError&&e.status===401)emit('denied',e.message);
    else{if(e instanceof RequestError&&e.status===403){page.value={items:[]};draft.value=undefined;preview.value=undefined;activity.value=undefined}error.value=e instanceof Error?e.message:'请求失败'}}
  finally{busy.value=false}
}
async function load(n=0){activity.value=undefined;page.value=await call('?'+new URLSearchParams({status:status.value,search:search.value,kind:kind.value,cursor:String(n)}));offset.value=n}
function stale(){activity.value=undefined;void run(async()=>{await load(offset.value);message.value='记录或权限已变化，请重新打开名单核对。'})}
function edit(row?:Row){draft.value=row?{...row,reason:''}:{title:'',kind:'SALON',businessDate:'',status:'ACTIVE'};saveKey=commandKey()}
function save(){void run(async()=>{const {id,importId,...body}=draft.value!;
  await call(id?'/'+encodeURIComponent(id):'',body,id?'PUT':'POST',saveKey(body));draft.value=undefined;await load();message.value='活动已保存'})}
function download(format:string){void run(async()=>{const blob=await call<Blob>('/imports/template?format='+format,undefined,'GET',undefined,true);
  const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download='线下活动模板.'+format;a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000)})}
function choose(event:Event){const el=event.target as HTMLInputElement,file=el.files?.[0];el.value='';if(!file)return;
  preview.value=undefined;skip.value=false;importKey=commandKey();void run(async()=>{const body=new FormData();body.append('file',file);preview.value=await call('/imports/preview',body)})}
function confirm(){void run(async()=>{const body={skipInvalid:skip.value},p=preview.value!;
  const r=await call('/imports/'+encodeURIComponent(p.id)+'/confirm',body,'POST',importKey([p.id,body]));preview.value=undefined;await load();
  message.value=`${r.replayed?'相同文件已导入':'导入成功'}：写入 ${r.applied}，跳过 ${r.skipped}，批次 ${r.importId}`})}
onMounted(()=>run(()=>load()));onBeforeUnmount(()=>ctrl.abort());
</script>
<template><main class="page-content"><h1>线下活动管理</h1><p v-if="error&&!draft&&!preview" role="alert">{{error}}</p><p v-if="message" role="status">{{message}}</p>
<form class="activity-filters" @submit.prevent="run(()=>load())"><label>关键词<input v-model.trim="search" maxlength="128"></label>
<label>状态<select v-model="status"><option value="">全部</option><option value="ACTIVE">有效</option><option value="ARCHIVED">已归档</option></select></label>
<label>类型<select v-model="kind"><option value="">全部</option><option v-for="(label,k) in types" :value="k">{{label}}</option></select></label>
<button :disabled="busy">查询</button><button type="button" :disabled="busy" @click="edit()">新增活动</button></form>
<div class="activity-table" role="region" aria-label="活动列表" tabindex="0"><table><thead><tr><th>活动名称</th><th>类型</th><th>日期</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="r in page.items" :key="r.id"><td>{{r.title}}</td><td>{{types[r.kind]}}</td><td>{{r.businessDate}}</td><td>{{r.status==='ACTIVE'?'有效':'已归档'}}</td><td><button :disabled="busy" @click="edit(r)">编辑</button><button :disabled="busy" @click="activity=r">参与名单</button></td></tr></tbody></table></div>
<DetailDrawer v-if="activity" :title="activity.title+' · 参与名单'" @close="activity=undefined"><ActivityParticipation :key="activity.id" :activity="activity" :token="token" @close="activity=undefined" @denied="emit('denied',$event)" @stale="stale" @edit="edit(activity)"/></DetailDrawer>
<p v-if="!busy&&!page.items.length">暂无活动</p><button v-if="offset" :disabled="busy" @click="run(()=>load(Math.max(0,offset-20)))">上一页</button><button v-if="page.nextCursor" :disabled="busy" @click="run(()=>load(Number(page.nextCursor)))">下一页</button>
<DetailDrawer v-if="draft" :title="draft.id?'编辑活动':'新增活动'" :busy="busy" @close="draft=undefined"><p v-if="error" role="alert">{{error}}</p><form @submit.prevent="save"><fieldset :disabled="busy"><legend>{{draft.id?'编辑活动':'新增活动'}}</legend><div class="activity-filters">
<label>活动编码<input v-model.trim="draft.activityCode" maxlength="128"></label><label>活动名称<input v-model.trim="draft.title" required maxlength="120"></label>
<label>类型<select v-model="draft.kind"><option v-for="(label,k) in types" :value="k">{{label}}</option></select></label><label>日期<input type="date" v-model="draft.businessDate" required></label>
<label>地点<input v-model.trim="draft.location" maxlength="256"></label><label>说明<textarea v-model.trim="draft.description" maxlength="2000"/></label><template v-if="draft.id"><label>状态<select v-model="draft.status"><option value="ACTIVE">有效</option><option value="ARCHIVED">已归档</option></select></label><label>修改原因<input v-model.trim="draft.reason" required maxlength="500"></label></template></div>
<button>保存活动</button><button type="button" @click="draft=undefined">取消</button></fieldset></form></DetailDrawer>
<h2>表格导入</h2><button v-for="format in ['xlsx','csv']" :disabled="busy" @click="download(format)">下载 {{format.toUpperCase()}} 模板</button>
<label>活动表格<input type="file" accept=".xlsx,.csv" :disabled="busy" @change="choose"></label>
<DetailDrawer v-if="preview" title="活动导入核对" :busy="busy" @close="preview=undefined"><p v-if="error" role="alert">{{error}}</p><p v-if="preview.replayed" role="status">相同文件已导入：写入 {{preview.applied}}，跳过 {{preview.skipped}}，批次 {{preview.importId}}。未重复写入活动。</p>
<template v-else><p>可写入 {{preview.ready}} · 重复 {{preview.duplicate}} · 无效 {{preview.invalid}}</p><p v-for="r in preview.rows.filter((r:Row)=>r.status!=='READY')" :key="r.row">第 {{r.row}} 行：{{r.reason||'重复'}}</p>
<p v-if="!preview.ready" role="status">没有可导入的活动，请修改文件后重新上传。</p>
<label v-else-if="preview.invalid||preview.duplicate"><input type="checkbox" v-model="skip">跳过问题行</label></template>
<button :disabled="busy||preview?.replayed||!preview?.ready||!!(preview.invalid||preview.duplicate)&&!skip" @click="confirm">确认导入</button></DetailDrawer></main></template>
<style scoped>.page-content{min-width:0;max-width:100%;box-sizing:border-box;overflow-wrap:anywhere}.activity-table{max-width:100%;overflow-x:auto}.activity-table table{min-width:480px}input[type=file]{max-width:100%}.activity-filters label{min-width:0;max-width:100%}.activity-filters input,.activity-filters textarea{box-sizing:border-box;max-width:100%}.activity-filters{display:flex;align-items:end;gap:12px;flex-wrap:wrap}.activity-filters label{margin:8px 0}fieldset{margin:16px 0;min-width:0}table{width:100%;margin-top:16px}</style>
