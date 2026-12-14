<script setup lang="ts">
import {onBeforeUnmount,onMounted,ref} from 'vue';
import {ZoomIn,ZoomOut,RefreshRight} from '@element-plus/icons-vue';
import {request,RequestError,type Row} from '../crm/api';
import {downloadBlob} from './employee-documents';
const props=defineProps<{token:string;file:Row}>();
const emit=defineEmits<{denied:[string];revoked:[]}>();
const url=ref(''),html=ref(''),pdf=ref(false),error=ref(''),busy=ref(false);
const zoom=ref(100),rotation=ref(0),life=new AbortController();
async function read(){
  const blob=await request<Blob>('/attachments/'+encodeURIComponent(props.file.attachmentId),props.token,life.signal,undefined,'GET',undefined,true);
  life.signal.throwIfAborted();
  return blob;
}
async function run(action:()=>Promise<void>){
  if(busy.value)return;
  busy.value=true;error.value='';
  try{await action()}catch(e){
    if(e instanceof RequestError&&e.status===401)emit('denied',e.message);
    else if(e instanceof RequestError&&[403,404].includes(e.status))emit('revoked');
    else error.value=e instanceof RequestError?e.message:'暂不支持在线预览，请下载查看';
  }finally{busy.value=false}
}
async function preview(){
  const blob=await read(),head=new Uint8Array(await blob.slice(0,12).arrayBuffer());
  const signature=String.fromCharCode(...head);
  const mime=signature.startsWith('%PDF-')?'application/pdf':signature.startsWith('\x89PNG\r\n\x1a\n')?'image/png':
    signature.startsWith('\xff\xd8\xff')?'image/jpeg':/^RIFF[\s\S]{4}WEBP/.test(signature)?'image/webp':'';
  if(mime){
    life.signal.throwIfAborted();
    pdf.value=mime==='application/pdf';
    url.value=URL.createObjectURL(blob.slice(0,blob.size,mime));
  }else if(signature.startsWith('PK')&&/\.docx$/i.test(props.file.filename)){
    const [{default:mammoth},{default:purify}]=await Promise.all([import('mammoth'),import('dompurify')]);
    const result=await mammoth.convertToHtml({arrayBuffer:await blob.arrayBuffer()},{includeEmbeddedStyleMap:false});
    life.signal.throwIfAborted();
    html.value=purify.sanitize(result.value,{
      ALLOWED_TAGS:['h1','h2','h3','h4','p','br','b','strong','em','i','u','ol','ul','li','table','thead','tbody','tr','td','th','img'],
      ALLOWED_ATTR:['colspan','rowspan','alt','src'],ALLOWED_URI_REGEXP:/^data:image\/(?:png|jpe?g|webp);base64,/i,
    });
  }
}
function download(){return run(async()=>downloadBlob(await read(),props.file.filename))}
defineExpose({download});
onMounted(()=>run(preview));
onBeforeUnmount(()=>{life.abort();if(url.value)URL.revokeObjectURL(url.value)});
</script>
<template>
  <p v-if="error" role="alert" class="alert error">{{error}}</p>
  <p v-if="busy" class="empty-state" role="status">正在读取文件…</p>
  <iframe v-else-if="url&&pdf" :src="url" title="合同 PDF 预览"/>
  <template v-else-if="url">
    <div class="line">
      <button :disabled="zoom<=50" aria-label="缩小" title="缩小" @click="zoom-=25"><ZoomOut/></button>
      <span>{{zoom}}%</span>
      <button :disabled="zoom>=200" aria-label="放大" title="放大" @click="zoom+=25"><ZoomIn/></button>
      <button aria-label="旋转" title="旋转" @click="rotation=(rotation+90)%360"><RefreshRight/></button>
    </div>
    <div class="photo"><img :src="url" :alt="file.filename" :style="{width:zoom+'%',transform:`rotate(${rotation}deg)`}"></div>
  </template>
  <article v-else-if="html" class="word" v-html="html"/>
  <p v-else-if="!error" class="empty-state">暂不支持在线预览，请下载查看</p>
</template>
<style scoped>
iframe{width:100%;height:68dvh;border:none}
.photo,.word{margin-top:12px;background:white;overflow:auto;max-height:68dvh}
.photo img{display:block;margin:auto}.word{padding:28px;min-height:55dvh}
.word :deep(img){max-width:100%}.word :deep(table){white-space:normal;table-layout:fixed}
.word :deep(td){border:1px solid #ccd7d2;padding:6px}
</style>
