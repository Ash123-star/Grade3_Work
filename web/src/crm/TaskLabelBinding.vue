<script setup lang="ts">
import {computed,onMounted,ref} from 'vue';
import {RequestError,useCrm,type Row} from './api';
const props=defineProps<{customer:Row}>();
const {call,run,busy,error}=useCrm();
const labels=ref<Row[]>([]),selected=ref(''),notice=ref('');
const choice=computed(()=>labels.value.find(l=>l.id===selected.value));
const path='/customers/'+encodeURIComponent(props.customer.id)+'/task-labels';
async function load(){labels.value=await call<Row[]>(path)}
onMounted(()=>run(load));
function save(){
  const label=choice.value;if(!label)return;
  void run(async()=>{
    notice.value='';
    try{
      await call(path+'/'+encodeURIComponent(label.id),{version:label.version,bound:!label.bound},'PUT');
    }catch(e){
      if(e instanceof RequestError&&[403,404,409].includes(e.status)){
        labels.value=[];selected.value='';
        if(e.status===409){await load();throw new Error('标签已变化，请重新选择并核对')}
      }
      throw e;
    }
    notice.value=label.bound?'已解除绑定':'已绑定';
    labels.value=[];selected.value='';await load();
  });
}
</script>
<template><form @submit.prevent="save"><label>公司任务标签<select v-model="selected" :disabled="busy"><option value="">选择标签</option><option v-for="l in labels" :key="l.id" :value="l.id">{{l.category}} · {{l.name}} · {{l.id}} {{l.bound?'（已绑定）':''}}</option></select></label>
<button :disabled="busy||!choice">{{choice?.bound?'解除绑定':'绑定标签'}}</button><p v-if="error" role="alert">{{error}}</p><p v-if="notice" role="status">{{notice}}</p></form></template>
