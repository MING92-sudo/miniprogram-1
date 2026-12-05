<template>
  <div>
    <ViewHead title="收费账本" sub="老板报表 · 分期收款 · 核销与冲销">
      <template #meta><PageMeta perm="contract:billing_view" :extra="[{ k: '合同数', v: contracts.length, icon: 'file-sign' }]" /></template>
    </ViewHead>

    <div class="card mt16">
      <div class="card-head"><h3>资金总览</h3><PermButton code="contract:billing_view" label="刷新" variant="ghost" icon="refresh" @click="load" /></div>
      <div class="card-body kpi-grid">
        <div class="kpi">
          <div class="kpi-k"><svg class="ic" aria-hidden="true"><use href="#i-file-sign" /></svg>应收</div>
          <div class="kpi-n">{{ money(summary.receivable, summary.receivableText) }}</div>
          <div class="kpi-x">合同应收合计</div>
        </div>
        <div class="kpi k-ok">
          <div class="kpi-k"><svg class="ic" aria-hidden="true"><use href="#i-check" /></svg>已收</div>
          <div class="kpi-n">{{ money(summary.received, summary.receivedText) }}</div>
          <div class="kpi-x">累计核销</div>
        </div>
        <div class="kpi k-sig">
          <div class="kpi-k"><svg class="ic" aria-hidden="true"><use href="#i-alert" /></svg>欠费</div>
          <div class="kpi-n">{{ money(summary.owed, summary.owedText) }}</div>
          <div class="kpi-x">逾期未结清</div>
        </div>
        <div class="kpi k-sig">
          <div class="kpi-k"><svg class="ic" aria-hidden="true"><use href="#i-clock" /></svg>逾期</div>
          <div class="kpi-n">{{ money(summary.overdue, summary.overdueText) }}</div>
          <div class="kpi-x">超期金额</div>
        </div>
        <div class="kpi">
          <div class="kpi-k"><svg class="ic" aria-hidden="true"><use href="#i-chart" /></svg>回款率</div>
          <div class="kpi-n">{{ rate }}</div>
          <div class="kpi-x">已收 ÷ 应收</div>
        </div>
      </div>
    </div>

    <div class="card mt16">
      <div class="card-head"><h3>欠费排行榜</h3><span class="ch-tag tag tag-amber">逾期 90 / 31-90 / ≤30 天</span></div>
      <div class="card-body table-wrap">
        <table class="grid">
          <thead><tr><th>合同号</th><th>期次</th><th>到期日</th><th>逾期天数</th><th class="num">欠费</th></tr></thead>
          <tbody>
            <tr v-for="r in overdueRows" :key="r.planId">
              <td class="mono">{{ r.contractNo }}</td><td>{{ r.periodNo }}</td><td class="mono">{{ r.dueDate }}</td>
              <td :class="r.tierClass">{{ r.days }} 天</td><td class="num" :class="r.tierClass">{{ money(r.unpaid, r.unpaidText) }}</td>
            </tr>
            <tr v-if="!overdueRows.length"><td colspan="5" class="empty">当前无欠费期次</td></tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="card mt16">
      <div class="card-head">
        <h3>项目收费状态</h3>
        <PermButton code="contract:billing_view" label="导出 CSV" variant="ghost" icon="download" @click="exportReport" />
      </div>
      <div class="card-body table-wrap">
        <table class="grid">
          <thead><tr><th>项目</th><th class="num">应收</th><th class="num">已收</th><th class="num">欠费</th><th>状态</th></tr></thead>
          <tbody>
            <tr v-for="r in groupRows" :key="r.projectId || 'none'">
              <td>{{ r.projectName || r.projectId || '未挂项目' }}</td>
              <td class="num">{{ money(r.receivable, r.receivableText) }}</td>
              <td class="num">{{ money(r.received, r.receivedText) }}</td>
              <td class="num">{{ money(r.owed, r.owedText) }}</td>
              <td><span :class="['tag', groupStatus(r).cls]">{{ groupStatus(r).text }}</span></td>
            </tr>
            <tr v-if="!groupRows.length"><td colspan="5" class="empty">暂无项目收费数据</td></tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="card mt16">
      <div class="card-head">
        <h3>合同账本</h3>
        <div class="inline">
          <select v-model="selectedId" class="ctl mono" @change="loadLedger">
            <option value="">请选择合同</option>
            <option v-for="c in contracts" :key="c.id" :value="c.id">{{ c.contractNo }} · {{ c.projectName || c.useUnitName || '' }}</option>
          </select>
          <select v-model="planCycle" data-cycle="plan-cycle" class="ctl mono" aria-label="分期周期">
            <option value="YEAR">按年</option>
            <option value="QUARTER">按季</option>
            <option value="MONTH">按月</option>
          </select>
          <PermButton code="contract:billing_edit" label="生成分期" variant="ghost" icon="calendar" @click="generatePlan" />
          <PermButton code="contract:billing_edit" label="收款登记" variant="primary" icon="plus" @click="openReceipt" />
          <PermButton code="contract:billing_edit" label="复制催缴话术" variant="ghost" icon="copy" @click="copyRemindText" />
          <PermButton code="contract:edit" label="续签" variant="ghost" icon="edit" @click="openRenew" />
        </div>
      </div>
      <div class="card-body" v-if="ledger">
        <RuleNote icon="lock">金额按角色在服务端脱敏；按年分期到期日为合同开始日，收款流水只增不删、错误走红字冲销。</RuleNote>
        <h4 class="mt12">应收计划</h4>
        <div class="table-wrap">
          <table class="grid">
            <thead><tr><th>期次</th><th>到期日</th><th class="num">应收</th><th class="num">已核销</th><th>状态</th></tr></thead>
            <tbody>
              <tr v-for="p in ledger.plans" :key="p.id">
                <td>{{ p.periodNo }}</td><td class="mono">{{ p.dueDate }}</td>
                <td class="num">{{ money(p.amount, p.amountText) }}</td>
                <td class="num">{{ money(p.applied, p.appliedText) }}</td>
                <td>{{ p.statusText }}</td>
              </tr>
              <tr v-if="!ledger.plans.length"><td colspan="5" class="empty">尚未生成分期计划</td></tr>
            </tbody>
          </table>
        </div>
        <h4 class="mt12">收款流水</h4>
        <div class="table-wrap">
          <table class="grid">
            <thead><tr><th>收款日</th><th class="num">金额</th><th>方式</th><th>备注</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="r in ledger.receipts" :key="r.id">
                <td class="mono">{{ r.payDate }}</td><td class="num">{{ money(r.amount, r.amountText) }}</td>
                <td>{{ r.payMethod || '—' }}</td><td>{{ r.remark || '—' }}</td>
                <td><PermButton v-if="r.amount > 0 && !r.voidOfReceiptId" code="contract:billing_edit" label="红字冲销" variant="ghost" size="xs" icon="undo" @click="openVoid(r)" /></td>
              </tr>
              <tr v-if="!ledger.receipts.length"><td colspan="5" class="empty">暂无收款流水</td></tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>

    <Modal :open="showReceipt" title="收款登记" sub="先收款后核销，按最早到期自动拆期" icon="plus" note="contract:billing_edit" confirm-label="保存" @close="showReceipt = false" @confirm="submitReceipt">
      <Form ref="receiptForm" :rules="receiptRules" v-model="receiptModel" v-slot="{ errors }">
        <div class="form-grid">
          <FormField label="收款金额" required :error="errors.amount"><input v-model="receiptModel.amount" type="number" class="ctl mono" /></FormField>
          <FormField label="收款日期" required :error="errors.payDate"><input v-model="receiptModel.payDate" type="date" class="ctl mono" /></FormField>
          <FormField label="付款方"><input v-model="receiptModel.payer" class="ctl" /></FormField>
          <FormField label="收款方式"><select v-model="receiptModel.payMethod" class="ctl"><option value="TRANSFER">转账</option><option value="WECHAT">微信</option><option value="CASH">现金</option><option value="OTHER">其他</option></select></FormField>
          <FormField label="备注"><input v-model="receiptModel.remark" class="ctl" /></FormField>
        </div>
      </Form>
    </Modal>

    <Modal :open="showVoid" title="红字冲销" sub="生成负金额流水，原流水不删除" icon="undo" note="contract:billing_edit" confirm-label="确认冲销" @close="showVoid = false" @confirm="submitVoid">
      <p>确认冲销收款流水 <span class="mono">{{ voidTarget && voidTarget.id }}</span>（{{ money(voidTarget && voidTarget.amount, voidTarget && voidTarget.amountText) }}）？</p>
    </Modal>

    <Modal :open="showRenew" title="合同续签" sub="旧合同到期后按同项目新建，沿用电梯关联；新合同号由系统生成" icon="edit" note="contract:edit" confirm-label="提交" @close="showRenew = false" @confirm="submitRenew">
      <Form ref="renewForm" :rules="renewRules" v-model="renewModel" v-slot="{ errors }">
        <div class="form-grid">
          <FormField label="新到期日" required :error="errors.end"><input v-model="renewModel.end" type="date" class="ctl mono" /></FormField>
          <FormField label="金额（元）" required :error="errors.amount"><input v-model="renewModel.amount" type="number" class="ctl mono" /></FormField>
        </div>
      </Form>
    </Modal>
  </div>
</template>
<script setup>
import { ref, computed, onMounted } from 'vue'
import ViewHead from '../ui/ViewHead.vue'
import PageMeta from '../ui/PageMeta.vue'
import PermButton from '../ui/PermButton.vue'
import Modal from '../ui/Modal.vue'
import Form from '../ui/Form.vue'
import FormField from '../ui/FormField.vue'
import RuleNote from '../ui/RuleNote.vue'
import { useToast } from '../ui/stores/ui'
import { exportCsv } from '../ui/export-csv'
import { todayGmt8, daysBetween, addDaysGmt8, addYearsGmt8 } from '../ui/datetime'
import { idempotencyKey } from '../api/client'
import {
  listContractsLedger, renewContract, getBillingSummary, getBillingLedger,
  generateBillingPlan, addReceipt, voidReceipt, getRemindText
} from '../api/ledger'

const toast = useToast()
const summary = ref({})
const contracts = ref([])
const selectedId = ref('')
const planCycle = ref('YEAR')
const ledger = ref(null)
const receiptKey = ref('')
const voidKey = ref('')
const renewKey = ref('')

function money(n, text) {
  if (n == null || n === '') return text || '—'
  return '¥ ' + Number(n).toLocaleString('en-US', { minimumFractionDigits: 2 })
}
function todayStr() {
  return todayGmt8()
}
function days(due) {
  if (!due) return 0
  return Math.max(0, daysBetween(due, todayGmt8()))
}
const rate = computed(() => summary.value.receivable == null ? '—'
  : (summary.value.receivable > 0 ? Math.round(summary.value.received / summary.value.receivable * 100) + '%' : '0%'))
const overdueRows = computed(() => (summary.value.overduePlans || []).map((p) => {
  const d = days(p.dueDate)
  return { ...p, days: d, tierClass: d > 90 ? 'tier-red' : d >= 31 ? 'tier-amber' : 'tier-normal' }
}).sort((a, b) => b.unpaid - a.unpaid))
const GROUP_STATUS_CLS = { PAID: 'tag-ok', OVERDUE: 'tag-sig', PARTIAL: 'tag-amber', UNPAID: 'tag-ghost' }
function groupStatus(r) {
  // 金额脱敏角色拿不到 receivable/received/owed，状态以后端脱敏前派生值为准
  if (r.statusText) return { text: r.statusText, cls: GROUP_STATUS_CLS[r.status] || 'tag-ghost' }
  if (r.receivable > 0 && r.received >= r.receivable) return { text: '已结清', cls: 'tag-ok' }
  if (r.owed > 0) return { text: '逾期', cls: 'tag-sig' }
  if (r.received > 0) return { text: '部分', cls: 'tag-amber' }
  return { text: '未收', cls: 'tag-ghost' }
}
const groupRows = computed(() => (summary.value.groups || []).map((r) => ({ ...r, status: groupStatus(r).text })))

async function loadLedger() {
  if (!selectedId.value) { ledger.value = null; return }
  try { ledger.value = await getBillingLedger(selectedId.value) } catch (e) { toast.error(e.message || '账本加载失败') }
}
async function load() {
  try {
    const [s, c] = await Promise.all([getBillingSummary(), listContractsLedger()])
    summary.value = s || {}
    contracts.value = Array.isArray(c) ? c : c.list || []
    if (!selectedId.value && contracts.value.length) selectedId.value = contracts.value[0].id
    await loadLedger()
  } catch (e) { toast.error(e.message || '加载失败') }
}
onMounted(load)

async function generatePlan() {
  if (!selectedId.value) { toast.warn('请先选择合同'); return }
  try {
    const body = { cycle: planCycle.value }
    if (planCycle.value === 'YEAR') body.dueDateAnchor = 'PERIOD_START'
    await generateBillingPlan(selectedId.value, body, idempotencyKey())
    toast.success('分期计划已生成')
    await Promise.all([load(), loadLedger()])
  } catch (e) { toast.error(e.message || '生成失败') }
}

const showReceipt = ref(false)
const receiptForm = ref(null)
const receiptModel = ref({ amount: '', payDate: todayStr(), payer: '', payMethod: 'TRANSFER', remark: '' })
const receiptRules = { amount: [(v) => (v !== '' && Number(v) > 0 ? '' : '金额必须大于 0')], payDate: [(v) => (v ? '' : '收款日期必填')] }
function openReceipt() {
  if (!selectedId.value) { toast.warn('请先选择合同'); return }
  receiptModel.value = { amount: '', payDate: todayStr(), payer: '', payMethod: 'TRANSFER', remark: '' }
  receiptKey.value = idempotencyKey()
  showReceipt.value = true
}
async function submitReceipt() {
  if (!receiptForm.value.validate()) return
  try {
    await addReceipt(selectedId.value, receiptModel.value, receiptKey.value)
    toast.success('收款已登记并按最早到期核销')
    showReceipt.value = false
    await Promise.all([load(), loadLedger()])
  } catch (e) { toast.error(e.message || '登记失败') }
}

const showVoid = ref(false)
const voidTarget = ref(null)
function openVoid(row) { voidTarget.value = row; voidKey.value = idempotencyKey(); showVoid.value = true }
async function submitVoid() {
  if (!voidTarget.value) return
  try {
    await voidReceipt(voidTarget.value.id, voidKey.value)
    toast.success('已生成红字冲销流水')
    showVoid.value = false
    voidTarget.value = null
    await Promise.all([load(), loadLedger()])
  } catch (e) { toast.error(e.message || '冲销失败') }
}

const showRenew = ref(false)
const renewForm = ref(null)
const renewModel = ref({ start: '', end: '', amount: '' })
const renewRules = { end: [(v) => (v ? '' : '新到期日必填')], amount: [(v) => (v !== '' && Number(v) > 0 ? '' : '金额必填')] }
function nextDay(dateStr) {
  return dateStr ? addDaysGmt8(dateStr, 1) : todayStr()
}
function nextYear(dateStr) {
  return dateStr ? addYearsGmt8(dateStr, 1) : todayStr()
}
function openRenew() {
  const target = contracts.value.find((c) => c.id === selectedId.value)
  if (!target) { toast.warn('请先选择合同'); return }
  const start = nextDay(target.endDate)
  renewModel.value = { start, end: nextYear(start), amount: target.amount != null ? target.amount : '' }
  renewKey.value = idempotencyKey()
  showRenew.value = true
}
async function submitRenew() {
  if (!renewForm.value.validate()) return
  try {
    await renewContract(selectedId.value, {
      startDate: renewModel.value.start,
      endDate: renewModel.value.end,
      amount: renewModel.value.amount
    }, renewKey.value)
    toast.success('续签合同已创建')
    showRenew.value = false
    await load()
  } catch (e) { toast.error(e.message || '续签失败') }
}

async function copyRemindText() {
  if (!selectedId.value) { toast.warn('请先选择合同'); return }
  try {
    const result = await getRemindText(selectedId.value)
    if (navigator.clipboard && navigator.clipboard.writeText) {
      await navigator.clipboard.writeText(result.text)
      toast.success('催缴话术已复制')
    } else {
      toast.warn(result.text)
    }
  } catch (e) { toast.error(e.message || '生成话术失败') }
}

function exportReport() {
  const cols = [
    { key: 'projectName', label: '项目' },
    { key: 'receivable', label: '应收' },
    { key: 'received', label: '已收' },
    { key: 'owed', label: '欠费' },
    { key: 'status', label: '状态' }
  ]
  toast.success('已导出 ' + exportCsv('收费账本报表', cols, groupRows.value) + ' 条项目数据', 'CSV · 按角色脱敏')
}
</script>
<style scoped>
.inline { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.table-wrap { overflow-x: auto; }
.grid { width: 100%; border-collapse: collapse; font-size: 13px; }
.grid th, .grid td { padding: 8px 10px; border-bottom: 1px solid var(--line, #e6e8eb); text-align: left; }
.grid th { color: var(--muted, #667); font-weight: 600; }
.grid .num { text-align: right; }
.empty { text-align: center; color: var(--muted, #667); padding: 18px; }
.ok { color: #1a7f4b; } .sig { color: #c0392b; }
.tier-red { color: #c0392b; font-weight: 600; }
.tier-amber { color: #b7791f; font-weight: 600; }
.tier-normal { color: #466; }
.tag-ok { color: #1a7f4b; } .tag-sig { color: #c0392b; } .tag-amber { color: #b7791f; } .tag-ghost { color: #667; }
</style>
