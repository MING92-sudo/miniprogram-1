<template>
  <div>
    <ViewHead v-if="!embedded" title="合同管理" sub="金额分级脱敏对照页 · 到期前 90 天提醒">
      <template #meta><PageMeta perm="contract:view" :extra="[{ k: '合同数', v: rows.length, icon: 'file-sign', cls: 'count' }]" /></template>
    </ViewHead>
    <div class="mt16">
      <DataTable :columns="cols" :rows="rows" :loading="loading"
        :search-keys="['contractNo', 'projectName', 'useUnitName']" search-placeholder="搜索合同号 / 项目"
        :filters="[{ key: 'status', label: '状态', options: statusOptions }]"
        empty-hint="当前数据范围内没有合同。">
        <template #toolbar>
          <PermButton code="contract:edit" label="续签 / 变更" variant="primary" icon="edit" c-tip="平台 / 经理可用；主管只读" @click="openRenew(null)" />
          <PermButton code="stats:export" label="导出" variant="ghost" icon="download" c-tip="按导出人数据范围导出 CSV" @click="exportContracts" />
        </template>
        <template #cell-contractNo="{ value }"><span class="mono">{{ value }}</span></template>
        <template #cell-proj="{ row }">{{ row.projectName || row.useUnitName || '—' }}</template>
        <template #cell-cycle="{ row }"><span class="tag tag-ghost">{{ row.cycle || '—' }}</span></template>
        <template #cell-units="{ row }"><span class="num">{{ row.units != null ? row.units : '—' }}</span></template>
        <template #cell-end="{ value }"><span class="mono f12">{{ value }}</span></template>
        <template #cell-days="{ row }">
          <span :class="['num', row.daysLeft <= 90 && row.daysLeft > 0 ? 'c-amber' : row.daysLeft <= 0 ? 'c-sig' : '']">{{ row.daysLeft }}</span>
        </template>
        <template #cell-amount="{ row }">
          <span v-if="row.amountMasked" class="kv v masked">{{ row.amountText }}</span>
          <span v-else class="num">{{ fmtAmount(row.amount) }}</span>
        </template>
        <template #cell-status="{ value }"><StatusTag :status="value" :label="contractStatusLabel(value)" /></template>
        <template #row-actions="{ row }">
          <PermButton v-if="row.status !== 'TERMINATED'" code="contract:edit" label="编辑" variant="ghost" size="xs" icon="edit" @click="openEdit(row)" />
          <PermButton v-if="row.status === 'ACTIVE'" code="contract:edit" label="终止" variant="ghost" size="xs" icon="edit" @click="openTerminate(row)" />
          <PermButton v-if="row.status !== 'TERMINATED'" code="contract:edit" label="续签" variant="ghost" size="xs" icon="edit" @click="openRenew(row)" />
        </template>
      </DataTable>
    </div>

    <!-- 金额脱敏对照卡（原型 §6 分级脱敏） -->
    <div class="card mt16">
      <div class="card-head">
        <h3><svg class="ic" aria-hidden="true"><use href="#i-eye" /></svg>金额脱敏对照（同一合同 {{ sample.contractNo || '—' }}）</h3>
        <span class="ch-tag tag tag-amber">§6 分级脱敏</span>
      </div>
      <div class="card-body">
        <div class="grid2">
          <div class="plate">
            <div class="hero-label">维保主管视角（MAINT_SUP）</div>
            <div class="hero-value" style="font-size:18px"><span class="kv v masked">¥ *** 万</span></div>
            <div class="fhelp mt6">仅显示合同期与台量：{{ sample.startDate || '—' }} ~ {{ sample.endDate || '—' }}</div>
          </div>
          <div class="plate">
            <div class="hero-label">维保经理 / 使用单位 / 平台视角</div>
            <div class="hero-value num" style="font-size:18px">{{ sample.amount != null ? fmtAmount(sample.amount) : '完整金额可见' }}</div>
            <div class="fhelp mt6">完整金额可见（roles §5.3 / 决策 3）</div>
          </div>
        </div>
        <RuleNote icon="lock" class="mt12">列表金额随当前角色实时出值；脱敏在服务端完成，前端不接收明文。当前角色：{{ roleLabel(perspective.activeRole) }}。</RuleNote>
      </div>
    </div>

    <!-- 编辑 -->
    <Modal :open="showEdit" title="编辑合同" :sub="editTarget ? editTarget.contractNo : ''" icon="edit" note="contract:edit"
      confirm-label="保存" @close="showEdit = false" @confirm="submitEdit">
      <Form ref="editForm" :rules="editRules" v-model="editModel" v-slot="{ errors }">
        <div class="form-grid">
          <FormField label="合同号" required :error="errors.contractNo"><input v-model="editModel.contractNo" class="ctl mono" /></FormField>
          <FormField label="起始日" required :error="errors.startDate"><input v-model="editModel.startDate" type="date" class="ctl mono" /></FormField>
          <FormField label="终止日" required :error="errors.endDate"><input v-model="editModel.endDate" type="date" class="ctl mono" /></FormField>
          <FormField label="金额（元）" :error="errors.amount"><input v-model="editModel.amount" type="number" class="ctl mono" :disabled="editAmountLocked" /></FormField>
          <FormField label="备注"><input v-model="editModel.remark" class="ctl" /></FormField>
        </div>
      </Form>
      <RuleNote class="mt12">有收款核销时金额与期限不可改；修改金额或期限会重置未核销的收费计划。</RuleNote>
    </Modal>

    <!-- 终止 -->
    <Modal :open="showTerminate" title="终止合同" :sub="terminateTarget ? terminateTarget.contractNo : ''" icon="edit" note="contract:edit"
      confirm-label="确认终止" @close="showTerminate = false" @confirm="submitTerminate">
      <Form ref="terminateForm" :rules="terminateRules" v-model="terminateModel" v-slot="{ errors }">
        <div class="form-grid">
          <FormField label="终止日期" required :error="errors.terminateDate"><input v-model="terminateModel.terminateDate" type="date" class="ctl mono" /></FormField>
          <FormField label="终止原因" required :error="errors.reason"><input v-model="terminateModel.reason" class="ctl" /></FormField>
        </div>
      </Form>
      <RuleNote class="mt12">终止后保留应收与催缴记录，不删除已生成期次。</RuleNote>
    </Modal>

    <!-- 续签 -->
    <Modal :open="showRenew" title="合同续签" :sub="renewTarget ? renewTarget.contractNo : '请选择合同续签'" icon="edit" note="contract:edit"
      confirm-label="创建续签合同" @close="showRenew = false" @confirm="submitRenew">
      <Form ref="renewForm" :rules="renewRules" v-model="renewModel" v-slot="{ errors }">
        <div class="form-grid">
          <FormField label="新合同号" required :error="errors.contractNo"><input v-model="renewModel.contractNo" class="ctl mono" /></FormField>
          <FormField label="起始日" required :error="errors.startDate"><input v-model="renewModel.startDate" type="date" class="ctl mono" /></FormField>
          <FormField label="终止日" required :error="errors.endDate"><input v-model="renewModel.endDate" type="date" class="ctl mono" /></FormField>
          <FormField label="金额（元）" required :error="errors.amount"><input v-model="renewModel.amount" type="number" class="ctl mono" /></FormField>
        </div>
      </Form>
      <RuleNote class="mt12">新合同继承项目、使用单位和电梯范围；起始日不得早于旧合同到期日次日。</RuleNote>
    </Modal>
  </div>
</template>
<script setup>
// embedded：作为 Tab 子页嵌入时隐藏自身页头（合并视图用）
defineProps({ embedded: Boolean })
// 合同管理（原型 Views.contracts 对齐）：金额分级脱敏（服务端裁剪）+ 剩余天数 + 对照卡 + 续签 Modal
import { ref, computed, onMounted } from 'vue'
import DataTable from '../ui/DataTable.vue'
import Modal from '../ui/Modal.vue'
import Form from '../ui/Form.vue'
import FormField from '../ui/FormField.vue'
import PermButton from '../ui/PermButton.vue'
import ViewHead from '../ui/ViewHead.vue'
import PageMeta from '../ui/PageMeta.vue'
import StatusTag from '../ui/StatusTag.vue'
import RuleNote from '../ui/RuleNote.vue'
import { useToast } from '../ui/stores/ui'
import { exportCsv } from '../ui/export-csv'
import { usePerspectiveStore } from '../ui/stores/perspective'
import { statusLabel, roleLabel, contractStatusLabel } from '../ui/labels'
import { listContractsLedger, listUseUnits, updateContract, terminateContract, renewContract } from '../api/ledger'
const toast = useToast()
const perspective = usePerspectiveStore()
const rows = ref([])
const loading = ref(false)
const unitMap = ref({})
const cols = [
  { key: 'contractNo', label: '合同号', sortable: true },
  { key: 'proj', label: '项目' },
  { key: 'cycle', label: '周期' },
  { key: 'units', label: '台量', cls: 'num', sortable: true },
  { key: 'end', label: '到期日', sortable: true },
  { key: 'days', label: '剩余天数', cls: 'num', sortable: true },
  { key: 'amount', label: '金额', cls: 'num' },
  { key: 'status', label: '状态', sortable: true }
]
const statusOptions = computed(() => [...new Set(rows.value.map(r => r.status).filter(Boolean))].map(s => ({ value: s, label: statusLabel(s) })))
const sample = computed(() => rows.value[0] || {})
function fmtAmount(n) { return n == null ? '—' : '¥ ' + Number(n).toLocaleString('en-US') + '.00' }
function todayStr() {
  const d = new Date()
  return [d.getFullYear(), String(d.getMonth() + 1).padStart(2, '0'), String(d.getDate()).padStart(2, '0')].join('-')
}
function daysLeft(end) {
  if (!end) return 0
  const today = new Date(); today.setHours(0, 0, 0, 0)
  return Math.round((new Date(String(end).replace(' ', 'T')) - today) / 86400000)
}
async function load() {
  loading.value = true
  try {
    const [data, units] = await Promise.all([listContractsLedger(), listUseUnits().catch(() => [])])
    ;(Array.isArray(units) ? units : units.list || []).forEach(u => { unitMap.value[u.id] = u.unitName || u.name })
    const list = Array.isArray(data) ? data : data.list || []
    rows.value = list.map(c => ({
      ...c,
      useUnitName: unitMap.value[c.useUnitId] || c.useUnitId || '',
      end: c.endDate,
      days: daysLeft(c.endDate),
      daysLeft: daysLeft(c.endDate),
      amountDisplay: c.amountMasked ? c.amountText : String(c.amount)
    }))
  } catch (e) { toast.error(e.message || '加载失败') } finally { loading.value = false }
}
onMounted(load)

// 编辑（录错修正 / 合同期内变更）
const showEdit = ref(false)
const editTarget = ref(null)
const editForm = ref(null)
const editModel = ref({ contractNo: '', startDate: '', endDate: '', amount: '', remark: '' })
const editRules = {
  contractNo: [(v) => (v ? '' : '合同号必填')],
  startDate: [(v) => (v ? '' : '起始日必填')],
  endDate: [(v) => (v ? '' : '终止日必填')]
}
const editAmountLocked = computed(() => !!(editTarget.value && editTarget.value.amountMasked))
function openEdit(row) {
  if (!row) { toast.warn('请先从列表选择一份合同'); return }
  editTarget.value = row
  editModel.value = {
    contractNo: row.contractNo || '',
    startDate: row.startDate || '',
    endDate: row.endDate || '',
    amount: row.amountMasked ? '' : (row.amount != null ? row.amount : ''),
    remark: row.remark || ''
  }
  showEdit.value = true
}
async function submitEdit() {
  if (!editForm.value.validate()) return
  try {
    const body = {
      contractNo: editModel.value.contractNo,
      startDate: editModel.value.startDate,
      endDate: editModel.value.endDate,
      remark: editModel.value.remark
    }
    if (!editAmountLocked.value && editModel.value.amount !== '') body.amount = editModel.value.amount
    const res = await updateContract(editTarget.value.id, body)
    if (res && res.planReset) toast.warn('收费计划已重置，请重新生成')
    else toast.success('合同已更新')
    showEdit.value = false
    await load()
  } catch (e) { toast.error(e.message || '保存失败') }
}

// 提前终止
const showTerminate = ref(false)
const terminateTarget = ref(null)
const terminateForm = ref(null)
const terminateModel = ref({ terminateDate: todayStr(), reason: '' })
const terminateRules = {
  terminateDate: [(v) => (v ? '' : '终止日期必填')],
  reason: [(v) => (v ? '' : '终止原因必填')]
}
function openTerminate(row) {
  if (!row) { toast.warn('请先从列表选择一份合同'); return }
  terminateTarget.value = row
  const today = todayStr()
  const date = row.endDate && row.endDate < today ? row.endDate : today
  terminateModel.value = { terminateDate: date, reason: '' }
  showTerminate.value = true
}
async function submitTerminate() {
  if (!terminateForm.value.validate()) return
  try {
    await terminateContract(terminateTarget.value.id, {
      terminateDate: terminateModel.value.terminateDate,
      reason: terminateModel.value.reason
    })
    toast.success('合同已终止')
    showTerminate.value = false
    await load()
  } catch (e) { toast.error(e.message || '终止失败') }
}

// 续签：新建一份合同，旧合同留档
const showRenew = ref(false)
const renewTarget = ref(null)
const renewForm = ref(null)
const renewModel = ref({ contractNo: '', startDate: '', endDate: '', amount: '' })
const renewRules = {
  contractNo: [(v) => (v ? '' : '合同号必填')],
  startDate: [(v) => (v ? '' : '起始日必填')],
  endDate: [(v) => (!v ? '终止日必填'
    : (renewModel.value.startDate && v < renewModel.value.startDate ? '终止日不能早于起始日' : ''))],
  amount: [(v) => (v !== '' && v != null ? '' : '金额必填')]
}
function nextDay(dateStr) {
  if (!dateStr) return todayStr()
  const d = new Date(String(dateStr).replace(' ', 'T'))
  d.setDate(d.getDate() + 1)
  return [d.getFullYear(), String(d.getMonth() + 1).padStart(2, '0'),
    String(d.getDate()).padStart(2, '0')].join('-')
}
function nextYear(dateStr) {
  if (!dateStr) return todayStr()
  const d = new Date(String(dateStr).replace(' ', 'T'))
  d.setFullYear(d.getFullYear() + 1)
  return [d.getFullYear(), String(d.getMonth() + 1).padStart(2, '0'),
    String(d.getDate()).padStart(2, '0')].join('-')
}
function openRenew(row) {
  if (!row) { toast.warn('请先从列表选择一份合同'); return }
  renewTarget.value = row
  const start = nextDay(row.endDate)
  renewModel.value = {
    contractNo: (row.contractNo || '') + '-R' + Date.now().toString().slice(-6),
    startDate: start,
    endDate: nextYear(start),
    amount: row.amountMasked ? '' : (row.amount != null ? row.amount : '')
  }
  showRenew.value = true
}
async function submitRenew() {
  if (!renewForm.value.validate()) return
  try {
    await renewContract(renewTarget.value.id, {
      contractNo: renewModel.value.contractNo,
      startDate: renewModel.value.startDate,
      endDate: renewModel.value.endDate,
      amount: renewModel.value.amount
    })
    toast.success('续签合同已创建')
    showRenew.value = false
    await load()
  } catch (e) { toast.error(e.message || '续签失败') }
}
function exportContracts() {
  const n = exportCsv('合同台账', cols, rows.value)
  toast.success('已导出 ' + n + ' 条合同台账', 'CSV · 按导出人权限脱敏')
}
</script>