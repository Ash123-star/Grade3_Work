<script setup lang="ts">
import {computed,ref,onMounted} from 'vue';
import {Grid,Bell,Switch,Wallet,Right,User,Plus,Medal,Calendar,Refresh,ArrowRight} from '@element-plus/icons-vue';
import DetailDrawer from '../shared/DetailDrawer.vue';
import {options} from './contract';
import {useOperations,type Overview} from './operations';
import OperationsList from './OperationsList.vue';
import CustomerHandoff from './CustomerHandoff.vue';

const props=defineProps<{token:string}>();
const emit=defineEmits<{denied:[string]}>();
const denied=(message:string)=>emit('denied',message);
const {data,loading,error,load}=useOperations<Overview>(props.token,denied);
const tabs=[['经营统计',Grid],['客户提醒',Bell],['客户交接',Switch]] as const;
const active=ref(0),category=ref('FOLLOW'),notice=ref('');
const drill=ref<{filter:string;title:string;owner:string}>();
const metrics=[
  {key:'ALL',label:'客户总数',icon:User,color:'#008765',hint:'近14日新增客户累计'},
  {key:'NEW',label:'本月新增',icon:Plus,color:'#357ad9',hint:'近14日每日新增客户'},
  {key:'VIP',label:'VIP 客户',icon:Medal,color:'#cb7705',hint:'近14日新建的现有 VIP 客户'},
  {key:'DUE',label:'近 7 天待跟进',icon:Calendar,color:'#8957db',hint:'含今日的七日跟进安排'}
];
const stages=Object.entries(options.lifecycleStage);
const palette=['#83b7df','#47b5ae','#238368','#efa55c','#b3bfbd'];
const counts=computed(()=>data.value?.counts??{});
const ratio=(n:number,total=counts.value.ALL)=>total?(100*n/total).toFixed(1)+'%':'0%';
const ring=computed(()=>{
  if(!counts.value.ALL)return '#eef3ef';
  let sum=0;
  return 'conic-gradient('+stages.map(([key],i)=>{
    const start=sum;
    sum+=360*counts.value[key]/counts.value.ALL;
    return `${palette[i]} ${start}deg ${sum}deg`;
  }).join(',')+')';
});
function money(amount:string){
  const [integer,fraction]=amount.split('.');
  return '￥'+BigInt(integer).toLocaleString('zh-CN')+(fraction&&Number(fraction)?'.'+fraction:'');
}
function points(key:string){
  const trend=data.value!.trend;
  let sum=0;
  const values=key==='DUE'?trend.slice(0,7).map(t=>t.due):
    trend.map(t=>key==='VIP'?t.vip:key==='ALL'?(sum+=t.added):t.added);
  const max=Math.max(...values,1);
  return values.map((v,i)=>`${i*100/(values.length-1)},${36-32*v/max}`).join(' ');
}
function show(filter:string,title:string,owner=''){drill.value={filter,title,owner}}
function open(index:number,message=''){
  active.value=index;notice.value=message;
  void load('');
}
onMounted(()=>open(0));
</script>

<template>
<main class="workspace operations">
  <div class="line">
    <div class="inline"><h1>客户经营</h1><span class="stamp">管理员</span></div>
    <div class="inline"><time v-if="data" class="stamp">{{data.wallet.today.replaceAll('-',' / ')}}</time>
      <button v-if="active!==2" class="link" aria-label="刷新数据" title="刷新数据" :disabled="loading" @click="open(active)"><Refresh/></button>
    </div>
  </div>
  <div class="tabs">
    <button v-for="([label,icon],i) in tabs" :key="label" :aria-pressed="active===i" @click="active!==i&&open(i)">
      <component :is="icon"/>{{label}}
    </button>
  </div>
  <p v-if="notice" role="status" class="notice">{{notice}}</p>
  <p v-if="error" role="alert">{{error}} <button @click="open(active)">重试</button></p>
  <p v-if="loading" role="status">正在读取经营数据…</p>
  <template v-if="data">
    <section v-if="active===0" class="stack">
      <div class="wallet">
        <div class="inline"><Wallet/><b>会员权益 · CNY</b><span>截至 {{data.wallet.today.replaceAll('-','/')}}</span></div>
        <div class="amounts">
          <div>可用权益总额<strong>{{money(data.wallet.balance)}}</strong></div>
          <div>累计确认实付<strong>{{money(data.wallet.total)}}</strong></div>
          <div>累计已兑现<strong>{{money(data.wallet.used)}}</strong></div>
          <button @click="show('LEDGER','会员客户')">会员客户 <Right/></button>
        </div>
      </div>
      <div class="metrics">
        <button v-for="m in metrics" :key="m.key" class="panel metric" :style="{'--tone':m.color}" @click="show(m.key,m.label)">
          <span class="inline"><i><component :is="m.icon"/></i>{{m.label}}</span>
          <span class="line"><strong>{{counts[m.key].toLocaleString()}}</strong>
            <svg class="spark" viewBox="0 0 100 40" role="img" :aria-label="m.hint">
              <title>{{m.hint}}</title>
              <defs><linearGradient :id="'fade'+m.key" x2="0" y2="1"><stop stop-color="currentColor" stop-opacity=".24"/><stop offset="1" stop-color="currentColor" stop-opacity="0"/></linearGradient></defs>
              <polygon :points="'0,40 '+points(m.key)+' 100,40'" :fill="`url(#fade${m.key})`"/>
              <polyline :points="points(m.key)" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/>
            </svg>
          </span>
          <small v-if="m.key==='ALL'">个人 {{counts.INDIVIDUAL}} · 企业 {{counts.ENTERPRISE}}</small>
          <small v-else-if="m.key==='DUE'"><span :class="{late:counts.LATE}">{{counts.LATE}} 位</span> 已逾期</small>
          <small v-else>占全部客户 {{ratio(counts[m.key])}}</small>
        </button>
      </div>
      <div class="columns">
        <div class="stack">
          <section class="panel">
            <div class="line"><h2>客户生命周期</h2><button class="link" @click="show('ALL','统计明细')">统计明细 <ArrowRight/></button></div>
            <div class="chart">
              <button class="donut" :style="{background:ring}" @click="show('ALL','全部客户')">
                <span>{{counts.ALL.toLocaleString()}}<small>全部客户</small></span>
              </button>
              <div><button v-for="([key,label],i) in stages" :key="key" class="legend" @click="show(key,label)">
                <i :style="{background:palette[i]}"/>{{label}}<b>{{counts[key]}}</b><small>{{ratio(counts[key])}}</small>
              </button></div>
            </div>
          </section>
          <section class="panel">
            <div class="line"><h2>团队跟进覆盖率</h2><small>近 30 天</small></div>
            <p v-if="!data.team.length" class="empty">暂无已分配客户</p>
            <button v-for="p in data.team" :key="p.id" class="coverage" @click="show('OWNER',p.name+' · 负责客户',p.id)">
              <b>{{p.name}}</b><small>{{p.covered}} / {{p.total}} 位</small>
              <span><i :style="{width:ratio(p.covered,p.total)}"/></span>{{ratio(p.covered,p.total)}}
            </button>
          </section>
        </div>
        <div class="stack">
          <OperationsList v-model:category="category" :token="token" preview @denied="denied" @more="open(1)"/>
          <section class="panel"><h2>客户分布</h2>
            <button v-for="(label,key) in {...options.kind,...options.tier,LATE:'已逾期',SILENT15:'超过 15 天未跟进',SILENT30:'超过 30 天未跟进',BIRTHS:'近期生日'}" :key="key" class="legend" @click="show(key,label)">
              {{label}}<b>{{counts[key]}}</b><small>{{ratio(counts[key])}}</small>
            </button>
          </section>
        </div>
      </div>
    </section>
    <OperationsList v-else-if="active===1" v-model:category="category" :token="token" @denied="denied"/>
    <CustomerHandoff v-else :token="token" :team="data.team" @denied="denied" @reset="message=>open(2,message)"/>
    <DetailDrawer v-if="drill" :title="drill.title" @close="drill=undefined">
      <OperationsList :token="token" :filter="drill.filter" :owner="drill.owner" @denied="denied"/>
    </DetailDrawer>
  </template>
</main>
</template>
<style scoped src="./operations.css"></style>
