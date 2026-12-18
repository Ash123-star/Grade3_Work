<script setup lang="ts">
import { ref, onBeforeUnmount } from 'vue';
import WorkDialog from '../shell/ui/WorkDialog.vue';
import { Button } from '../shell/ui/button';
import { Input } from '../shell/ui/input';
import { Textarea } from '../shell/ui/textarea';
import { request, RequestError, type Row } from '../shared/api';
import { contractLabels, downloadBlob } from './employee-documents';
import PdfPages from './PdfPages.vue';
const props = defineProps<{ token: string; draft?: Row }>(),
  emit = defineEmits<{ close: []; submitted: []; denied: [string] }>();
const version = ref(props.draft?.version);
const title = ref(props.draft?.title || '劳动合同'),
  startsOn = ref(props.draft?.starts_on || ''),
  endsOn = ref(props.draft?.ends_on || ''),
  fields = ref<Record<string, string>>({ ...props.draft?.fields }),
  error = ref(''),
  busy = ref(false),
  url = ref(''),
  pdf = ref<Blob>(),
  word = ref<Blob>();
const life = new AbortController();
function reset() {
  if (url.value) URL.revokeObjectURL(url.value);
  url.value = '';
  pdf.value = word.value = undefined;
}
onBeforeUnmount(() => {
  life.abort();
  reset();
});
async function submitDraft() {
  if (!props.draft || busy.value || !url.value) return;
  busy.value = true;
  error.value = '';
  const path = `/hr/employees/${encodeURIComponent(props.draft.employee_id)}/contract-draft`;
  try {
    const saved = await request<Row>(
      path,
      props.token,
      life.signal,
      {
        version: version.value,
        title: title.value,
        startsOn: startsOn.value,
        endsOn: endsOn.value,
        fields: fields.value,
      },
      'PUT',
    );
    version.value = saved.version;
    await request(path + '/submit', props.token, life.signal, { version: saved.version });
    emit('submitted');
    emit('close');
  } catch (e) {
    if (e instanceof RequestError && [401, 403].includes(e.status)) emit('denied', '权限已失效');
    else error.value = e instanceof Error ? e.message : '转待签失败';
  } finally {
    busy.value = false;
  }
}
async function generate(template = false) {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    const content = await request<Blob>(
      template ? '/hr/contracts/template' : '/hr/contracts/prepare',
      props.token,
      life.signal,
      template
        ? undefined
        : { title: title.value, startsOn: startsOn.value, endsOn: endsOn.value, fields: fields.value },
      template ? 'GET' : 'POST',
      undefined,
      true,
    );
    life.signal.throwIfAborted();
    if (template) {
      downloadBlob(content, '劳动合同通用模板.docx');
      return;
    }
    const { default: JSZip } = await import('jszip');
    const zip = await JSZip.loadAsync(await content.arrayBuffer());
    const a = zip.file('待签合同.pdf'),
      b = zip.file('待签合同.docx');
    if (!a || !b) throw Error('待签文件不完整');
    const [first, second] = await Promise.all([a.async('blob'), b.async('blob')]);
    if ((await first.slice(0, 5).text()) !== '%PDF-') throw Error('待签 PDF 无效');
    life.signal.throwIfAborted();
    pdf.value = first.slice(0, first.size, 'application/pdf');
    word.value = second;
    url.value = URL.createObjectURL(pdf.value);
  } catch (e) {
    if (e instanceof RequestError && [401, 403].includes(e.status)) emit('denied', '权限已失效');
    else error.value = e instanceof Error ? e.message : '生成失败';
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <WorkDialog title="准备待签合同" wide :busy="busy" @close="emit('close')"
    ><p v-if="error" role="alert">{{ error }}</p>
    <div class="hr-actions">
      <strong>{{
        draft
          ? '核对后转待签，上传双方签署件后才能归档。'
          : '独立制稿仅用于下载，不会创建员工。已有草稿请从「待签署」进入。'
      }}</strong
      ><Button variant="outline" :disabled="busy" @click="generate(true)">下载空白模板</Button
      ><template v-if="url && pdf && word"
        ><Button variant="outline" :disabled="busy" @click="reset">返回修改</Button
        ><Button variant="outline" @click="downloadBlob(word, '待签合同.docx')">下载 Word</Button
        ><Button @click="downloadBlob(pdf, '待签合同.pdf')">下载 PDF</Button>
        <Button v-if="draft" class="accent-btn" :disabled="busy" @click="submitDraft"
          >确认转待签</Button
        ></template
      >
    </div>
    <div class="unsigned-preview" v-if="url"><PdfPages :url="url" /></div>
    <form v-else @submit.prevent="generate()">
      <div class="fields-grid">
        <label>合同名称（必填）<Input required maxlength="200" v-model.trim="title" /></label>
        <div class="hr-actions">
          <label>生效日期（必填）<Input required type="date" v-model="startsOn" /></label
          ><label>截止日期（必填）<Input required type="date" v-model="endsOn" :min="startsOn" /></label>
        </div>
        <label v-for="(label, k) in contractLabels" :key="k"
          >{{ label }}（{{ k === 'additional' ? '选填' : '必填' }}）<Textarea
            v-model.trim="fields[k]"
            rows="2"
            maxlength="4000"
            :required="k !== 'additional'"
        /></label>
      </div>
      <Button :disabled="busy">{{ busy ? '正在生成…' : '生成并预览 PDF' }}</Button>
    </form></WorkDialog
  >
</template>
<style scoped>
.unsigned-preview {
  height: 66vh;
  max-width: 860px;
  margin: 14px auto;
  background: #edf0f4;
}
.fields-grid {
  gap: 0 24px;
}
</style>
