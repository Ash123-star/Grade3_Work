<script setup lang="ts">
import {ref,watch} from 'vue';
import {ArrowRight,Search,Check,RefreshLeft} from '@element-plus/icons-vue';
import DetailDrawer from '../shared/DetailDrawer.vue';
import {options} from './contract';
import {useOperations,listPath,pageSize,type Page,type Customer} from './operations';

const props=defineProps<{token:string;preview?:boolean;filter?:string;owner?:string}>();
const emit=defineEmits<{denied:[string];more:[]}>();
const category=defineModel<string>('category',{default:'FOLLOW'});
const labels:Record<string,string>={FOLLOW:'跟进到期',QUIET:'沉默客户',BIRTHDAY:'近期生日'};
const {data,loading,saving,error,load,submit}=useOperations<Page>(props.token,m=>emit('denied',m));
const selected=ref<Customer>(),search=ref(''),handled=ref(false),page=ref(1),notice=ref('');
function reload(){
  return load(listPath(props.filter||category.value,search.value,page.value,props.owner,handled.value,props.preview?4:pageSize));
}
watch([category,handled,search],([c,h,s],previous,cleanup)=>{
  page.value=1;notice.value='';
  if(previous.length && c===previous[0] && h===previous[1] && s!==previous[2]){
    const timer=setTimeout(reload,250);
    cleanup(()=>clearTimeout(timer));
  }else void reload();
},{immediate:true});
function go(n:number){page.value=n;void reload()}
function badge(c:Customer){
  if(props.filter)return options.lifecycleStage[c.phase];
  if(category.value==='QUIET')return `沉默 ${c.idle} 天`;
  if(category.value==='BIRTHDAY')return c.birthDays?`${c.birthDays} 天后生日`:'今天生日';
  const days=c.dueDays??0;
  return days<0?`逾期 ${-days} 天`:days?`${days} 天后`:'今天到期';
}
function change(c:Customer){
  const body={id:c.id,category:category.value,occurrence:c.occurrence,version:c.revision,handled:!handled.value};
  function finish(message:string){
    selected.value=undefined;notice.value=message;
    if(page.value>1&&data.value?.items.length===1)page.value--;
    void reload();
  }
  void submit('/reminder',body,()=>finish(handled.value?'已恢复为待处理':'已标记为已处理'),()=>finish('提醒已有变化，请重新核对'));
}
function close(){selected.value=undefined;error.value=''}
</script>
<template>
<div class="stack">
  <div v-if="!preview&&!filter" class="segment status">
    <button v-for="(label,i) in ['待处理','已处理']" :key="label" :aria-pressed="handled===!!i" @click="handled=!!i">{{label}}</button>
  </div>
  <section :class="{panel:!filter}">
    <template v-if="!filter">
      <div class="line"><h2>客户提醒 <span v-if="data" class="count">{{data.total}}</span></h2>
        <button v-if="preview" class="link" @click="emit('more')">查看全部 <ArrowRight/></button>
      </div>
      <div class="segment categories">
        <button v-for="(label,key) in labels" :key="key" :aria-pressed="category===key" @click="category=key">{{label}}</button>
      </div>
    </template>
    <div v-if="!preview" class="line">
      <b>共 {{data?.total??'…'}} 位客户</b>
      <label class="finder"><Search/><input v-model="search" type="search" maxlength="100" placeholder="搜索客户" aria-label="搜索客户"></label>
    </div>
    <p v-if="notice" role="status" class="notice">{{notice}}</p>
    <p v-if="loading" role="status" class="empty">正在读取客户…</p>
    <p v-else-if="error&&!selected" role="alert">{{error}} <button @click="reload">重试</button></p>
    <template v-if="data">
      <p v-if="!data.items.length" class="empty">{{search?'未找到匹配客户':filter?'暂无客户':handled?'暂无已处理提醒':'暂无待处理提醒'}}</p>
      <button v-for="c in data.items" :key="c.id" class="customer" @click="selected=c">
        <i aria-hidden="true">{{Array.from(c.name)[0]}}</i>
        <span><b>{{c.name}}</b> <em v-if="c.tier==='VIP'">VIP</em>
          <small>{{c.method?options.followUpType[c.method]:options.kind[c.kind]}} · {{c.owners||'未分配'}}</small>
        </span>
        <span class="badge" :class="{overdue:!filter&&category==='FOLLOW'&&(c.dueDays??0)<0}">{{badge(c)}}</span><ArrowRight/>
      </button>
      <div v-if="!preview&&(page>1||data.total>pageSize)" class="line pager">
        <button :disabled="page===1" @click="go(page-1)">上一页</button>
        {{page}} / {{Math.max(page,Math.ceil(data.total/pageSize))}}
        <button :disabled="page*pageSize>=data.total" @click="go(page+1)">下一页</button>
      </div>
    </template>
  </section>
  <DetailDrawer v-if="selected" :title="selected.name" :busy="saving" @close="close">
    <h2>{{filter?options.kind[selected.kind]:labels[category]}} · {{badge(selected)}}</h2>
    <dl>
      <dt>客户等级</dt><dd>{{options.tier[selected.tier]}}</dd>
      <dt>生命周期</dt><dd>{{options.lifecycleStage[selected.phase]}}</dd>
      <dt>跟进负责人</dt><dd>{{selected.owners||'未分配'}}</dd>
      <dt>创建日期</dt><dd>{{selected.created}}</dd>
      <dt>最近跟进</dt><dd>{{selected.lastDate||'暂无跟进'}} {{selected.method?options.followUpType[selected.method]:''}}</dd>
      <dt>下次跟进</dt><dd>{{selected.due||'未安排'}}</dd>
      <template v-if="selected.birthday"><dt>下次生日</dt><dd>{{selected.birthday}}</dd></template>
    </dl>
    <p v-if="error" role="alert">{{error}}</p>
    <template v-if="!filter" #footer>
      <button :disabled="saving" @click="close">取消</button>
      <button class="primary" :disabled="saving" @click="change(selected)">
        <component :is="handled?RefreshLeft:Check"/>{{saving?'正在提交…':handled?'恢复待处理':'标记已处理'}}
      </button>
    </template>
  </DetailDrawer>
</div>
</template>
<style scoped>
.status{justify-self:start}.categories{width:100%;display:grid;grid-template-columns:repeat(3,1fr);margin:14px 0 10px}
.categories button{padding:5px 1px;font-size:13px}
.count,.badge{display:inline-block;background:#e8f4ef;color:#22674f;font-size:12px;border-radius:6px;padding:3px 7px;font-weight:500}
.overdue{color:#ba301d;background:#fff0ef}
.customer{display:grid;grid-template-columns:38px minmax(0,1fr) auto 14px;gap:12px;text-align:left;border:0;border-bottom:1px solid #e2eae5;border-radius:0;padding:13px 0;width:100%;font-size:13px}
.customer:last-child{border:0}.customer i{display:grid;place-items:center;border-radius:50%;background:#e1f0ed;color:#197456;height:38px;font-weight:700;font-style:normal}
.customer:nth-of-type(4n+2) i{background:#e9efff;color:#3b72c5}.customer:nth-of-type(4n+3) i{background:#fff1e4;color:#a66a12}.customer:nth-of-type(4n+4) i{background:#f1eaff;color:#8156cf}
.customer small{margin-top:3px}.customer svg{width:13px;color:#648179}
.customer em{font-size:11px;color:#9a550b;border:1px solid #f6d295;border-radius:4px;padding:1px 4px;background:#fff6e8;font-style:normal}
.finder{display:flex;align-items:center;position:relative;margin:4px 0;width:min(100%,222px)}
.finder svg{position:absolute;left:10px;color:#5f766e}.finder input[type=search]{margin:0;padding-left:37px}
dl{display:grid;grid-template-columns:auto 1fr;gap:18px;margin-top:28px}dt{color:#62746b}dd{margin:0}
@media(max-width:500px){.customer{grid-template-columns:minmax(0,1fr) auto 12px;gap:6px}.customer i{display:none}.categories button{font-size:12px}}
</style>
