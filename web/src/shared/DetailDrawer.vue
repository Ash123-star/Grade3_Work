<script setup lang="ts">
import {onMounted,onBeforeUnmount,ref} from 'vue';
const props=defineProps<{title:string;busy?:boolean}>();
const emit=defineEmits<{close:[]}>();
const dialog=ref<HTMLDialogElement>();
let trigger:HTMLElement|null=null;
onMounted(()=>{trigger=document.activeElement instanceof HTMLElement?document.activeElement:null;dialog.value?.showModal();});
onBeforeUnmount(()=>{dialog.value?.close();if(trigger?.isConnected)trigger.focus({preventScroll:true});});
function close(){if(!props.busy)emit('close');}
</script>
<template><dialog ref="dialog" class="detail-drawer" :aria-label="title" :aria-busy="busy" @cancel.prevent="close">
<header><h2>{{title}}</h2><button type="button" :disabled="busy" aria-label="关闭面板" @click="close">关闭</button></header>
<div class="drawer-content"><slot/></div><footer v-if="$slots.footer"><slot name="footer"/></footer>
</dialog></template>
<style scoped>
.detail-drawer{box-sizing:border-box;margin:0 0 0 auto;padding:0;border:0;border-left:1px solid #dce5de;width:min(860px,100vw);max-width:100vw;height:100dvh;max-height:100dvh;color:#263a31;background:#fff;overflow:hidden}
.detail-drawer[open]{display:flex;flex-direction:column}.detail-drawer::backdrop{background:#172e2866}
header,footer{flex:none;display:flex;gap:16px;align-items:center;justify-content:space-between;padding:16px 24px;background:#f7faf8}
header{border-bottom:1px solid #dce5de}h2{font-size:20px;margin:0;overflow-wrap:anywhere}footer{border-top:1px solid #dce5de}
.drawer-content{padding:20px 24px;overflow:auto;flex:1;min-height:0;overflow-wrap:anywhere}.drawer-content :deep(fieldset){min-width:0}.drawer-content :deep(input:not([type=checkbox]):not([type=radio])),.drawer-content :deep(textarea),.drawer-content :deep(select){max-width:100%;box-sizing:border-box}
button{min-height:40px;flex-shrink:0}button:focus-visible{outline:3px solid #28775f;outline-offset:2px}
@media(max-width:600px){header,footer,.drawer-content{padding:14px}h2{font-size:18px}}
</style>
