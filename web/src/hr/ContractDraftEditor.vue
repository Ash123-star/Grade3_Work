<script setup lang="ts">
import {ref} from 'vue';
type Draft={employee_id:string;version:number;status:string;template_version:string;fields:Record<string,string>;
  title?:string|null;starts_on?:string|null;ends_on?:string|null;generated_version?:number|null;
  docx_attachment_id?:string|null;pdf_attachment_id?:string|null;signed_attachment_id?:string|null;
  contract_id?:string|null;signed_at?:string|null;terminated_at?:string|null;termination_reason?:string|null;
  termination_effective_on?:string|null;generation_attempts?:number|null;last_generation_error?:string|null};
const props=defineProps<{draft:Draft;latest:Draft|null;busy:boolean}>();
const emit=defineEmits<{save:[payload:Record<string,unknown>,version:number];close:[];compared:[];
  submit:[version:number];sign:[payload:Record<string,unknown>,version:number];terminate:[version:number,reason:string,effectiveOn:string];
  download:[attachmentId:string,filename:string]}>();
const fields=ref({...props.draft.fields});
const baseline=ref(props.draft);
const title=ref(props.draft.title??''), startsOn=ref(String(props.draft.starts_on??'').slice(0,10)),
  endsOn=ref(String(props.draft.ends_on??'').slice(0,10));
const signedOn=ref(new Date().toLocaleDateString('sv-SE',{timeZone:'Asia/Shanghai'}));
const signedFile=ref<File|null>(null), terminationReason=ref(''), effectiveOn=ref(signedOn.value);
const labels:Record<string,string>={
  employer:'用人单位',employee:'员工姓名',term:'合同期限与试用约定',work:'工作内容及地点',
  hours:'工作时间与休假',pay:'劳动报酬',benefits:'社会保险与福利',protection:'劳动保护',
  termination:'变更、解除与争议处理',additional:'补充约定',
};
const statusLabels:Record<string,string>={DRAFT:'草稿',PENDING_SIGNATURE:'待签',SIGNED:'已签署',TERMINATED:'已终止'};
function compare(){
  const latest=props.latest;
  if(!latest)return;
  for(const key of Object.keys(labels))
    if((fields.value[key]??'')===(baseline.value.fields[key]??''))fields.value[key]=latest.fields[key]??'';
  baseline.value=latest;
  emit('compared');
}
function submit(){
  const changed=Object.fromEntries(Object.entries(fields.value).filter(([k,v])=>v!==(baseline.value.fields[k]??'')));
  if(!props.latest&&(Object.keys(changed).length||title.value!==(baseline.value.title??'')||
      startsOn.value!==String(baseline.value.starts_on??'').slice(0,10)||endsOn.value!==String(baseline.value.ends_on??'').slice(0,10)))
    emit('save',{fields:changed,title:title.value,startsOn:startsOn.value,endsOn:endsOn.value},baseline.value.version);
}
function pickSignedFile(event:Event){signedFile.value=(event.target as HTMLInputElement).files?.[0]??null;}
function sign(){
  const payload:Record<string,unknown>={signedOn:signedOn.value};
  if(signedFile.value)payload.file=signedFile.value;
  emit('sign',payload,baseline.value.version);
}
function terminate(){if(terminationReason.value.trim())emit('terminate',baseline.value.version,terminationReason.value.trim(),effectiveOn.value)}
</script>
<template>
  <form aria-label="未签合同草稿" @submit.prevent="submit">
    <fieldset :disabled="busy"><legend>未签合同草稿 · {{ baseline.status==='DRAFT' ? '' : (statusLabels[baseline.status]||baseline.status)+' · ' }}v{{baseline.version}}</legend>
      <p v-if="baseline.last_generation_error" role="alert">上次生成失败（尝试 {{baseline.generation_attempts}} 次）：{{baseline.last_generation_error}}</p>
      <label>合同名称<input v-model="title" maxlength="200" :readonly="baseline.status!=='DRAFT'"></label>
      <div class="hr-date-row">
        <label>开始日期<input v-model="startsOn" type="date" :readonly="baseline.status!=='DRAFT'"></label>
        <label>到期日期<input v-model="endsOn" type="date" :min="startsOn" :readonly="baseline.status!=='DRAFT'"></label>
      </div>
      <template v-for="(label,key) in labels" :key="key">
        <label>{{label}}<textarea v-model="fields[key]" maxlength="4000" :readonly="baseline.status!=='DRAFT'"/></label>
        <p v-if="latest && (latest.fields[key]??'')!==(baseline.fields[key]??'')">{{label}}（服务器 v{{latest.version}}）：{{latest.fields[key]||'未填写'}}</p>
      </template>
      <template v-if="baseline.status==='DRAFT'">
        <button v-if="latest" type="button" @click="compare">已核对差异，继续编辑</button>
        <button type="submit" :disabled="!!latest">保存草稿</button>
        <button type="button" :disabled="busy" @click="emit('submit',baseline.version)">转待签并生成文件</button>
      </template>
      <template v-if="baseline.status==='PENDING_SIGNATURE'">
        <p>文件版本 v{{baseline.generated_version}}，转待签后草稿已锁定。</p>
        <button v-if="baseline.docx_attachment_id" type="button" @click="emit('download',baseline.docx_attachment_id!,'劳动合同.docx')">下载 Word</button>
        <button v-if="baseline.pdf_attachment_id" type="button" @click="emit('download',baseline.pdf_attachment_id!,'劳动合同.pdf')">下载 PDF</button>
        <label>签署日期<input v-model="signedOn" type="date" required></label>
        <label>签署件（可选，留空使用生成 PDF）<input type="file" @change="pickSignedFile"></label>
        <button type="button" :disabled="busy" @click="sign">确认签署并归档</button>
      </template>
      <template v-if="baseline.status==='SIGNED'">
        <p>已签署并归档；合同编号 {{baseline.contract_id}}。</p>
        <button v-if="baseline.pdf_attachment_id" type="button" @click="emit('download',baseline.pdf_attachment_id!,'劳动合同.pdf')">下载 PDF</button>
        <label>终止原因<textarea v-model="terminationReason" maxlength="500" placeholder="终止必须填写原因"/></label>
        <label>终止生效日<input v-model="effectiveOn" type="date" required></label>
        <button type="button" :disabled="busy||!terminationReason.trim()" @click="terminate">终止合同</button>
      </template>
      <template v-if="baseline.status==='TERMINATED'">
        <p>合同已于 {{String(baseline.terminated_at??'').slice(0,10)}} 终止，生效日 {{baseline.termination_effective_on}}。原因：{{baseline.termination_reason}}</p>
      </template>
      <button type="button" @click="emit('close')">关闭草稿</button>
    </fieldset>
  </form>
</template>
