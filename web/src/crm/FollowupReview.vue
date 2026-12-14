<script setup lang="ts">
import {onBeforeUnmount,ref} from 'vue';
import {request,type Row} from './api';
import {show} from './contract';

const props=defineProps<{detail:Row;token:string}>();
const emit=defineEmits<{denied:[message:string]}>();
const lifetime=new AbortController();
const preview=ref(''),previewName=ref(''),error=ref(''),loading=ref(false);
function clearPreview(){
  if(preview.value)URL.revokeObjectURL(preview.value);
  preview.value='';
}
onBeforeUnmount(()=>{lifetime.abort();clearPreview()});
async function file(f:Row,inline=false){
  if(loading.value)return;
  loading.value=true;
  error.value='';
  clearPreview();
  try{
    const blob=await request<Blob>('/attachments/'+encodeURIComponent(f.id),props.token,lifetime.signal,undefined,'GET',undefined,true);
    if(lifetime.signal.aborted)return;
    if(inline){
      previewName.value=f.filename;
      preview.value=URL.createObjectURL(blob);
    }else{
      const a=document.createElement('a');
      a.href=URL.createObjectURL(blob);
      a.download=f.filename;
      a.click();
      setTimeout(()=>URL.revokeObjectURL(a.href),1000);
    }
  }catch(e){
    if(lifetime.signal.aborted)return;
    if((e as Row).status===401)emit('denied','登录已失效，请重新登录');
    error.value=e instanceof Error?e.message:'读取附件失败';
  }finally{loading.value=false}
}
</script>
<template>
  <section>
    <h4>{{detail.applicant_name}} · {{detail.candidate.stage}} · {{show('followUpType',detail.candidate.followUpType)}}</h4>
    <p>{{detail.candidate.note}}</p>
    <p>下次跟进：{{show('nextFollowUpAt',detail.candidate.nextFollowUpAt)}}</p>
    <div v-for="f in detail.candidate.attachments" :key="f.id" class="crm-actions">
      {{f.filename}}
      <template v-if="detail.status==='PENDING'">
        <button v-if="/\.(png|jpe?g|gif|webp)$/i.test(f.filename)" :disabled="loading" @click="file(f,true)">预览</button>
        <button :disabled="loading" @click="file(f)">下载</button>
      </template>
    </div>
    <p v-if="error" role="alert">{{error}}</p>
    <div v-if="preview"><img :src="preview" :alt="previewName" style="max-width:100%"><button @click="clearPreview">关闭预览</button></div>
  </section>
</template>
