<script setup lang="ts">
import {ref} from 'vue';import {useCrm,commandKey,type Row} from './api';
const {call,download,run,error,busy}=useCrm(),preview=ref<Row>(),receipt=ref<Row>(),skip=ref(false),key=commandKey();
const statusLabels:Record<string,string>={READY:'可导入',DUPLICATE:'重复',INVALID:'无效'};
function choose(f?:File){if(!f||busy.value)return;void run(async()=>{preview.value=receipt.value=undefined;skip.value=false;if(f.size>1048576)throw new Error('文件超过 1 MiB');const b=new FormData();b.append('file',f);preview.value=await call('/customers/imports/preview',b)})}
function confirm(){void run(async()=>{const id=preview.value!.id;receipt.value=await call(`/customers/imports/${encodeURIComponent(id)}/confirm`,{skipInvalid:skip.value},'POST',key([id,skip.value]));preview.value=undefined})}
</script>
<template><h1>批量导入客户</h1><button @click="run(()=>download('/customers/imports/template','客户导入模板.xlsx'))">下载标准模板</button><label @dragover.prevent @drop.prevent="choose($event.dataTransfer?.files[0])">客户表格<input type="file" accept=".csv,.xlsx" :disabled="busy" @change="choose(($event.target as HTMLInputElement).files?.[0])"></label><p role="alert" v-if="error">{{error}}</p>
<template v-if="preview"><h2>{{preview.filename}}</h2><table><thead><tr><th>行号</th><th>客户</th><th>状态</th><th>原因</th></tr></thead><tbody><tr v-for="r in preview.rows" :key="r.row"><td>{{r.row}}</td><td>{{r.body?.name}}</td><td><span class="crm-status" :class="'state-'+r.status">{{statusLabels[r.status]||r.status}}</span></td><td>{{r.message}}</td></tr></tbody></table><label v-if="preview.invalid"><input type="checkbox" v-model="skip">跳过无效行仅导入可用行</label><button :disabled="busy||!!preview.invalid&&!skip" @click="confirm">确认导入</button></template>
<p v-if="receipt" role="status">已导入 {{receipt.imported}} 位，重复 {{receipt.duplicate}} 位，无效 {{receipt.invalid}} 行。</p></template>
