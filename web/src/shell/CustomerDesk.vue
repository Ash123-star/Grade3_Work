<script setup lang="ts">
import { computed, ref } from 'vue';
import { ArrowRight, ArrowUpDown, FileSpreadsheet, Search } from 'lucide-vue-next';
import { Card } from './ui/card';
import { Button } from './ui/button';
import { Input } from './ui/input';
import RecordPane from './ui/RecordPane.vue';
import { Building2, CalendarDays, Wallet as WalletIcon, History, Copy } from 'lucide-vue-next';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from './ui/table';
import { useDeskRead } from './useDeskRead';
import MemberOrderSheet from '../commerce/MemberOrderSheet.vue';
import { money } from '../commerce/api';
const props = defineProps<{ token: string; path: string }>(),
  emit = defineEmits<{ denied: [string] }>();
type Wallet = {
  unverifiedPeriods?: number;
  balance: string | null;
  total: string | null;
  used: string | null;
};
type Team = { name: string; title: string; followUpCount: number; late: number };
type Overview = { counts: Record<string, number>; team: Team[]; wallet: Wallet };
type Member = Wallet & {
  id: string;
  periodId: string;
  memberNo: string;
  name: string;
  startsOn: string;
  endsOn: string;
  banquetUsedAt: string | null;
};
type Redemption = {
  id: string;
  periodId: string;
  memberNo: string;
  redeemedOn: string;
  amount: string | null;
  orderNo: string;
};
const members = props.path.endsWith('/members'),
  imports = props.path.endsWith('/imports');
const deny = (m: string) => emit('denied', m);
const periods = useDeskRead<{ items: (Member & { banquetUsed: boolean })[]; total: number }>(
  props.token,
  deny,
);
const redemptions = useDeskRead<{ items: Redemption[]; total: number }>(props.token, deny);
const periodStart = ref(0),
  redemptionStart = ref(0);
function loadPeriods(n = 0) {
  if (!detail.value?.id) return;
  periodStart.value = n;
  void periods.load(
    `/customer-operations/members/${encodeURIComponent(detail.value.id)}/periods?offset=${n}&limit=5`,
    (v) => Array.isArray(v.items) && Number.isFinite(v.total),
  );
}
function loadRedemptions(n = 0) {
  if (!detail.value?.id) return;
  redemptionStart.value = n;
  void redemptions.load(
    `/customer-operations/members/${encodeURIComponent(detail.value.id)}/redemptions?offset=${n}&limit=5`,
    (v) => Array.isArray(v.items) && Number.isFinite(v.total),
  );
}
const overview = useDeskRead<Overview>(props.token, deny),
  directory = useDeskRead<{ items: Member[]; total: number }>(props.token, deny);
const { data: summary } = overview,
  { data: list } = directory;
const query = ref(''),
  term = ref(''),
  offset = ref(0),
  detail = ref<Member>(),
  sort = ref<'followUpCount' | 'late'>('followUpCount'),
  dir = ref(-1);
function read(n = 0) {
  if (imports) return;
  if (!members)
    return overview.load(
      '/customer-operations',
      (v) =>
        !!v.wallet &&
        Number.isFinite(v.counts?.ALL) &&
        Number.isFinite(v.counts?.MEMBER) &&
        Array.isArray(v.team) &&
        v.team.every((x) => Number.isFinite(x.followUpCount) && Number.isFinite(x.late)),
    );
  offset.value = n;
  detail.value = undefined;
  return directory.load(
    '/customer-operations/members?' +
      new URLSearchParams({ search: term.value, offset: String(n), limit: '10' }),
    (v) => Array.isArray(v.items) && Number.isFinite(v.total),
  );
}
const { error, loading } = members ? directory : overview;
const counts = computed(() => summary.value!.counts),
  team = computed(() =>
    [...(summary.value?.team || [])].sort((a, b) => dir.value * (a[sort.value] - b[sort.value])),
  );
const total = computed(() => team.value.reduce((sum, r) => sum + r.followUpCount, 0));
const pct = (n: number, t: number) => (t ? +((n * 100) / t).toFixed(1) : 0);
const amount = (v: string | null) => (v == null ? '—' : money(v));
function order(k: 'followUpCount' | 'late') {
  dir.value = k === sort.value ? -dir.value : -1;
  sort.value = k;
}
const copyLabel = ref('复制编号');
const selected = computed(
  () => list.value?.items.findIndex((r) => r.periodId === detail.value?.periodId) ?? -1,
);
function selectMember(r: Member) {
  detail.value = r;
  copyLabel.value = '复制编号';
  loadPeriods();
  loadRedemptions();
}
const redeemed = computed(() => {
  const m = detail.value;
  if (m?.used == null || m.balance == null) return null;
  const sum = Number(m.used) + Number(m.balance);
  if (!Number.isFinite(sum) || sum <= 0 || Number(m.used) < 0 || Number(m.balance) < 0) return null;
  return pct(Number(m.used), sum);
});
async function copyNumber() {
  const member = detail.value;
  if (!member) return;
  try {
    await navigator.clipboard.writeText(member.memberNo);
    if (detail.value === member) copyLabel.value = '已复制';
  } catch {
    copyLabel.value = '请手动复制';
  }
}
read();
</script>
<template>
  <Card v-if="imports" class="import-desk"
    ><h2><FileSpreadsheet />商城订单原表</h2>
    <p>请使用 20 列原表。预检只核对订单和异常行，不会新增客户或修改余额。</p>
    <MemberOrderSheet @denied="deny"
  /></Card>
  <Card v-else-if="error" role="alert"
    >{{ error }}<Button variant="outline" @click="read(offset)">重试</Button></Card
  >
  <Card v-else-if="loading" role="status">正在读取客户经营数据…</Card>
  <div v-else-if="list" class="desk-list member-list">
    <Card
      ><form
        class="tools"
        @submit.prevent="
          term = query.trim();
          read();
        "
      >
        <h2>
          会员权益 <small>共 {{ list.total }} 人</small>
        </h2>
        <div class="search">
          <Search /><Input
            v-model="query"
            aria-label="会员搜索（选填）"
            placeholder="搜索会员姓名或编号"
            maxlength="100"
          />
        </div>
        <Button variant="outline">查询</Button>
      </form>
      <Table
        ><TableHeader
          ><TableRow
            ><TableHead
              v-for="h in ['会员编号', '姓名 / 名称', '会员到期日', '本期宴请', '已兑现', '待兑现', '操作']"
              >{{ h }}</TableHead
            ></TableRow
          ></TableHeader
        ><TableBody
          ><TableRow
            v-for="r in list.items"
            :key="r.periodId"
            :aria-selected="detail?.periodId === r.periodId"
            @click="selectMember(r)"
            ><TableCell>{{ r.memberNo }}</TableCell
            ><TableCell>{{ r.name }}</TableCell
            ><TableCell>{{ r.endsOn }}</TableCell
            ><TableCell
              ><span :class="r.banquetUsedAt ? 'pill' : 'soft'">{{
                r.banquetUsedAt ? '已使用' : '未使用'
              }}</span></TableCell
            ><TableCell>{{ amount(r.used) }}</TableCell
            ><TableCell>{{ amount(r.balance) }}</TableCell
            ><TableCell
              ><Button variant="ghost" @click.stop="selectMember(r)">查看详情</Button></TableCell
            ></TableRow
          ></TableBody
        ></Table
      >
      <p v-if="!list.items.length">暂无匹配的会员</p>
      <footer>
        第 {{ offset / 10 + 1 }} 页
        <div>
          <Button variant="outline" :disabled="!offset" @click="read(offset - 10)">上一页</Button>
          <Button variant="outline" :disabled="offset + 10 >= list.total" @click="read(offset + 10)"
            >下一页</Button
          >
        </div>
      </footer></Card
    >
    <RecordPane
      v-if="detail"
      title="会员权益详情"
      :index="selected"
      :count="list.items.length"
      @select="selectMember(list!.items[$event])"
      @close="detail = undefined"
    >
      <div class="identity-bar">
        <i><Building2 /></i>
        <div>
          <h2>{{ detail.name }}</h2>
          <div class="record-number">
            {{ detail.memberNo }}
            <button aria-label="复制编号" @click="copyNumber"><Copy /></button>
            <small role="status" v-if="copyLabel !== '复制编号'">{{ copyLabel }}</small>
          </div>
        </div>
      </div>
      <section class="benefit-summary">
        <div>待兑现权益 <WalletIcon /></div>
        <strong>{{ amount(detail.balance) }}</strong>
        <div>
          已兑现 {{ amount(detail.used) }}<b v-if="redeemed !== null">{{ redeemed }}%</b>
        </div>
        <progress v-if="redeemed !== null" aria-label="已兑现比例" :value="redeemed" max="100" />
      </section>
      <h3><CalendarDays />本期权益</h3>
      <dl class="record-lines">
        <div>
          <dt>会员期</dt>
          <dd>{{ detail.startsOn }} 至 {{ detail.endsOn }}</dd>
        </div>
        <div>
          <dt>本期宴请</dt>
          <dd class="record-status">{{ detail.banquetUsedAt ? '已使用' : '未使用' }}</dd>
        </div>
      </dl>
      <template v-if="detail.id">
        <h3><History />历次会员期</h3>
        <p v-if="periods.error.value" role="alert">
          {{ periods.error.value }} <button @click="loadPeriods(periodStart)">重试</button>
        </p>
        <p v-else-if="periods.loading.value" role="status">正在读取会员记录…</p>
        <template v-else-if="periods.data.value">
          <div class="period-grid" v-if="periods.data.value.items.length">
            <table>
              <thead>
                <tr>
                  <th>会员期</th>
                  <th>宴请</th>
                  <th>待兑现</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="x in periods.data.value.items" :key="x.periodId">
                  <td>{{ x.startsOn }} 至 {{ x.endsOn }}</td>
                  <td>{{ x.banquetUsed ? '已使用' : '未使用' }}</td>
                  <td>{{ amount(x.balance) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else>暂无会员期记录</p>
          <div class="hr-actions" v-if="periods.data.value.total > 5">
            <Button variant="outline" :disabled="!periodStart" @click="loadPeriods(periodStart - 5)"
              >上一页</Button
            >
            <Button
              variant="outline"
              :disabled="periodStart + 5 >= periods.data.value.total"
              @click="loadPeriods(periodStart + 5)"
              >下一页</Button
            >
          </div>
        </template>
      </template>
      <template v-if="detail.id">
        <h3><History />历史兑现记录</h3>
        <p v-if="redemptions.error.value" role="alert">
          {{ redemptions.error.value }} <button @click="loadRedemptions(redemptionStart)">重试</button>
        </p>
        <p v-else-if="redemptions.loading.value" role="status">正在读取兑现记录…</p>
        <template v-else-if="redemptions.data.value">
          <div class="period-grid redemption-grid" v-if="redemptions.data.value.items.length">
            <table>
              <thead>
                <tr>
                  <th>兑现日期</th>
                  <th>兑现金额</th>
                  <th>订单号</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="x in redemptions.data.value.items" :key="x.id">
                  <td>{{ x.redeemedOn }}</td>
                  <td>{{ amount(x.amount) }}</td>
                  <td>{{ x.orderNo }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else>暂无兑现记录</p>
          <div class="hr-actions" v-if="redemptions.data.value.total > 5">
            <Button
              variant="outline"
              :disabled="!redemptionStart"
              @click="loadRedemptions(redemptionStart - 5)"
              >上一页</Button
            >
            <Button
              variant="outline"
              :disabled="redemptionStart + 5 >= redemptions.data.value.total"
              @click="loadRedemptions(redemptionStart + 5)"
              >下一页</Button
            >
          </div>
        </template>
      </template>
    </RecordPane>
  </div>
  <div v-else-if="summary" class="overview">
    <Card class="metrics"
      ><div
        v-for="[label, n, sub] in [
          ['客户总数', counts.ALL, `个人 ${counts.INDIVIDUAL} · 企业 ${counts.ENTERPRISE}`],
          ['本月新增', counts.NEW, '按上海自然月统计'],
          ['会员客户', counts.MEMBER, `占全部客户 ${pct(counts.MEMBER, counts.ALL)}%`],
          ['近 30 天跟进', total, '在职团队跟进次数'],
        ]"
      >
        {{ label }}<strong>{{ n?.toLocaleString() ?? '—' }}</strong
        ><small>{{ sub }}</small>
      </div></Card
    >
    <Card class="benefits"
      ><h2>
        会员权益概览<small v-if="summary.wallet.unverifiedPeriods"
          >{{ summary.wallet.unverifiedPeriods }} 期金额待核实</small
        ><Button variant="ghost" @click="$router.push('/customer-operations/members')"
          >查看会员<ArrowRight
        /></Button>
      </h2>
      <div class="amount">
        <div>
          待兑现金额<strong>{{ amount(summary.wallet.balance) }}</strong>
        </div>
        <div>
          累计已兑现<strong>{{ amount(summary.wallet.used) }}</strong>
        </div>
      </div>
      <div class="spread">
        会员客户 {{ counts.MEMBER }}<small>非会员 {{ counts.NON_MEMBER }}</small>
      </div>
      <div class="track"><div :style="{ width: pct(counts.MEMBER, counts.ALL) + '%' }" /></div
    ></Card>
    <Card
      ><h2>客户档案状态</h2>
      <div class="distribution">
        <div
          class="dial"
          :style="{
            background: `conic-gradient(#147d68 ${pct(counts.ALL - counts.ARCHIVED, counts.ALL)}%,#dee5ee 0)`,
          }"
        >
          <strong>{{ counts.ALL }}</strong
          ><small>全部客户</small>
        </div>
        <div>
          <p>
            未归档　<b>{{ counts.ALL - counts.ARCHIVED }}</b>
          </p>
          <p>
            已归档　<b>{{ counts.ARCHIVED }}</b>
          </p>
        </div>
      </div></Card
    >
    <Card class="team"
      ><h2>团队跟进统计<small>近 30 天</small></h2>
      <Table
        ><TableHeader
          ><TableRow
            ><TableHead>员工姓名</TableHead><TableHead>职务</TableHead
            ><TableHead
              ><Button variant="ghost" @click="order('followUpCount')"
                >跟进次数<ArrowUpDown /></Button></TableHead
            ><TableHead>跟进占比</TableHead
            ><TableHead
              ><Button variant="ghost" @click="order('late')"
                >逾期数<ArrowUpDown /></Button></TableHead></TableRow></TableHeader
        ><TableBody
          ><TableRow v-for="(r, i) in team" :key="i"
            ><TableCell>{{ r.name }}</TableCell
            ><TableCell>{{ r.title || '—' }}</TableCell
            ><TableCell>{{ r.followUpCount }}</TableCell
            ><TableCell
              ><div class="ratio">
                <div class="track"><div :style="{ width: pct(r.followUpCount, total) + '%' }" /></div>
                {{ pct(r.followUpCount, total) }}%
              </div></TableCell
            ><TableCell :class="{ red: r.late }">{{ r.late }}</TableCell></TableRow
          ></TableBody
        ></Table
      >
      <p v-if="!team.length">暂无团队记录</p>
      <footer>
        合计 {{ team.length }} 人 <span>跟进 {{ total }} 次</span>
      </footer></Card
    >
    <div class="stack">
      <Card class="mix"
        ><h2>客户构成</h2>
        <div v-for="k in ['INDIVIDUAL', 'ENTERPRISE']">
          <div class="spread">
            {{ k === 'INDIVIDUAL' ? '个人' : '企业' }} {{ counts[k] }}
            <small>{{ pct(counts[k], counts.ALL) }}%</small>
          </div>
          <div class="track"><div :style="{ width: pct(counts[k], counts.ALL) + '%' }" /></div></div></Card
      ><Card class="mix"
        ><h2>商城导入</h2>
        <p>核对商城原表中的会员信息与订单异常。</p>
        <Button variant="outline" @click="$router.push('/customer-operations/imports')"
          >前往核对<ArrowRight /></Button
      ></Card>
    </div>
  </div>
</template>
