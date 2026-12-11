<script setup lang="ts">
import {computed,ref} from 'vue';
type Draft={employee_id:string;version:number;fields:Record<string,string>;status?:string;term_type?:string;starts_on?:string;ends_on?:string};
const props=defineProps<{draft:Draft;latest:Draft|null;busy:boolean;generation?:{state:string;errorCode?:string}|null}>();
const emit=defineEmits<{save:[fields:Record<string,string>,version:number];close:[];compared:[];
  transition:[body:Record<string,unknown>];generate:[version:number];refreshGeneration:[version:number];download:[version:number,format:string]}>();
const fields=ref({...props.draft.fields});
const baseline=ref(props.draft);
const status=computed(()=>baseline.value.status??'DRAFT');
const editable=computed(()=>status.value==='DRAFT');
const dirty=computed(()=>Object.entries(fields.value).some(([key,value])=>value!==(baseline.value.fields[key]??'')));
const termType=ref(props.draft.term_type??''),startsOn=ref(props.draft.starts_on??''),endsOn=ref(props.draft.ends_on??'');
const signedOn=ref(''),reason=ref(''),confirmed=ref(false),signature=ref<File|null>(null);
function signatureChanged(event:Event){signature.value=(event.target as HTMLInputElement).files?.[0]??null;}
function changeStatus(target:string,newAgreement=false){
  if(dirty.value||props.latest||!reason.value.trim())return;
  emit('transition',{version:baseline.value.version,status:target,reason:reason.value.trim(),termType:termType.value,
    startsOn:startsOn.value,endsOn:termType.value==='FIXED'?endsOn.value:'',signedOn:signedOn.value,
    confirmSigned:confirmed.value,newAgreement,signature:signature.value});
}
const labels:Record<string,string>={
  employer:'用人单位',employee:'员工姓名',term:'合同期限与试用约定',work:'工作内容及地点',
  hours:'工作时间与休假',pay:'劳动报酬',benefits:'社会保险与福利',protection:'劳动保护',
  termination:'变更、解除与争议处理',additional:'补充约定',
};
function compare(){
  const latest=props.latest;
  if(!latest)return;
  for(const key of Object.keys(labels))
    if((fields.value[key]??'')===(baseline.value.fields[key]??''))fields.value[key]=latest.fields[key]??'';
  baseline.value=latest;
  confirmed.value=false;signature.value=null;signedOn.value='';
  emit('compared');
}
function submit(){
  const changed=Object.fromEntries(Object.entries(fields.value).filter(([k,v])=>v!==(baseline.value.fields[k]??'')));
  if(!props.latest&&Object.keys(changed).length) emit('save',changed,baseline.value.version);
}
</script>
<template>
  <form aria-label="未签合同草稿" @submit.prevent="submit">
    <fieldset :disabled="busy || !editable"><legend>{{editable?'未签合同草稿':'合同文本'}} · v{{baseline.version}}</legend>
      <template v-for="(label,key) in labels" :key="key">
        <label>{{label}}<textarea v-model="fields[key]" maxlength="4000"/></label>
        <p v-if="latest && (latest.fields[key]??'')!==(baseline.fields[key]??'')">{{label}}（服务器 v{{latest.version}}）：{{latest.fields[key]||'未填写'}}</p>
      </template>
      <button v-if="latest" type="button" @click="compare">已核对差异，继续编辑</button>
      <button type="submit" :disabled="!!latest || !editable">保存草稿</button>
    </fieldset>
    <button type="button" :disabled="busy" @click="emit('close')">关闭草稿</button>
  </form>
  <section aria-label="合同文件与状态">
    <p>当前状态：{{({DRAFT:'草稿',READY_TO_SIGN:'待签署',SIGNED:'已签署',ENDED:'已终止',VOID:'已作废'} as Record<string,string>)[status]}}</p>
    <p v-if="dirty">请先保存修改，再生成文件或改变状态。</p>
    <fieldset :disabled="busy || dirty || !!latest"><legend>合同文件</legend>
      <button type="button" @click="emit('generate',baseline.version)">{{generation?.state==='FAILED'?'重试生成合同文件':'生成 DOCX／PDF'}}</button>
      <button type="button" @click="emit('refreshGeneration',baseline.version)">刷新文件状态</button>
      <p aria-live="polite">{{({QUEUED:'等待生成',RUNNING:'正在生成',READY:'文件已生成',FAILED:'生成失败，可重试',NOT_REQUESTED:'尚未生成'} as Record<string,string>)[generation?.state??'NOT_REQUESTED']}}</p>
      <template v-if="generation?.state==='READY'">
        <button type="button" @click="emit('download',baseline.version,'docx')">下载 DOCX</button>
        <button type="button" @click="emit('download',baseline.version,'pdf')">下载 PDF</button>
      </template>
    </fieldset>
    <fieldset :disabled="busy || dirty || !!latest"><legend>合同状态</legend>
      <label>操作原因<textarea v-model="reason" maxlength="500"/></label>
      <template v-if="status==='DRAFT'">
        <label>合同类型<select v-model="termType" aria-label="合同类型"><option value="">请选择</option><option value="FIXED">固定期限</option><option value="INDEFINITE">无固定期限</option><option value="TASK">完成一定工作任务</option></select></label>
        <label>合同开始日期<input v-model="startsOn" type="date"/></label>
        <label v-if="termType==='FIXED'">合同结束日期<input v-model="endsOn" type="date"/></label>
        <button type="button" :disabled="!reason.trim()" @click="changeStatus('READY_TO_SIGN')">核对完整性并转为待签</button>
      </template>
      <template v-if="status==='READY_TO_SIGN'">
        <label>双方签署后的附件<input type="file" accept=".pdf,.docx,.png,.jpg,.jpeg" @change="signatureChanged"/></label>
        <label>实际签署日期<input v-model="signedOn" type="date"/></label>
        <label><input v-model="confirmed" type="checkbox"/>我已人工确认附件是双方签署后的合同</label>
        <button type="button" :disabled="!reason.trim() || !signature || !signedOn || !confirmed" @click="changeStatus('SIGNED')">确认已签署并归档</button>
        <button type="button" :disabled="!reason.trim()" @click="changeStatus('DRAFT')">退回草稿</button>
      </template>
      <button v-if="status==='SIGNED'" type="button" :disabled="!reason.trim()" @click="changeStatus('ENDED')">确认合同终止</button>
      <button v-if="['SIGNED','ENDED','VOID'].includes(status)" type="button" :disabled="!reason.trim()" @click="changeStatus('DRAFT',true)">新建修订草稿（保留原归档）</button>
      <button v-if="['DRAFT','READY_TO_SIGN'].includes(status)" type="button" :disabled="!reason.trim()" @click="changeStatus('VOID')">作废未签草稿</button>
    </fieldset>
  </section>
</template>
