<template>
  <div>
    <ViewHead v-if="!embedded" title="邀请码与组织二维码" sub="邀请码 / 组织二维码（有效期 7 天，可 1–30）">
      <template #meta>
        <PageMeta perm="invite:manage" :extra="[{ k: '邀请码', v: invites.length, icon: 'key', cls: 'count' }]" />
      </template>
    </ViewHead>
    <div class="mt16">
      <DataTable :columns="invCols" :rows="inviteRows" :loading="loading" :search-keys="['code', 'creator', 'targetOrgName']"
        search-placeholder="搜索码值 / 创建人 / 目标组织" :filters="invFilters" empty-hint="当前范围内没有邀请码。">
        <template #toolbar>
          <PermButton code="invite:manage" label="生成邀请码" variant="primary" icon="plus" @click="openInvite" />
        </template>
        <template #cell-code="{ row }"><b class="mono">{{ row.code }}</b></template>
        <template #cell-type="{ row }"><span class="tag tag-ghost">{{ inviteTypeLabel(row.type) }}</span></template>
        <template #cell-org="{ row }">{{ row.targetOrgName || row.targetOrg || '—' }}</template>
        <template #cell-validDays="{ row }"><span class="num">{{ row.validDays }} 天</span></template>
        <template #cell-joined="{ row }"><span class="num">{{ row.joinedCount ?? row.joined ?? 0 }}</span></template>
        <template #cell-status="{ row }"><StatusTag :status="row.status" :label="statusLabel(row.status)" /></template>
        <template #cell-createdAt="{ row }"><span class="mono f12">{{ row.createdAt || '—' }}</span></template>
        <template #row-actions="{ row }">
          <PermButton v-if="invActive(row)" code="invite:manage" label="撤回" variant="ghost" size="xs" icon="ban" @click="revokeInvite(row)" />
          <span v-else class="dim f11">—</span>
        </template>
      </DataTable>
    </div>
    <RuleNote class="mt12">邀请码默认有效期 7 天（可 1–30）；生成/撤回走真实 API。</RuleNote>

    <!-- 生成邀请码 -->
    <Modal :open="showInvite" title="生成邀请码 / 组织二维码" sub="默认有效期 7 天" icon="key" note="invite:manage"
      confirm-label="生成" @close="showInvite = false" @confirm="submitInvite">
      <Form ref="invForm" :rules="invRules" v-model="invModel" v-slot="{ errors }">
        <div class="form-grid">
          <FormField label="类型" required :error="errors.type">
            <select v-model="invModel.type" class="ctl">
              <option value="INVITE">邀请码</option>
              <option value="UNIT">组织二维码</option>
            </select>
          </FormField>
          <FormField label="目标组织" :error="errors.targetOrg">
            <select v-model="invModel.targetOrg" class="ctl">
              <option value="">请选择组织</option>
              <option v-for="o in orgs" :key="o.id" :value="o.id">{{ o.name }}</option>
            </select>
          </FormField>
          <FormField label="有效期（天）" required hint="1–30" :error="errors.validDays">
            <input type="number" min="1" max="30" v-model="invModel.validDays" class="ctl mono" />
          </FormField>
        </div>
      </Form>
    </Modal>
  </div>
</template>
<script setup>
// embedded：作为 Tab 子页嵌入时隐藏自身页头（合并视图用）
defineProps({ embedded: Boolean })
import { ref, computed, onMounted } from 'vue'
import ViewHead from '../ui/ViewHead.vue'
import PageMeta from '../ui/PageMeta.vue'
import RuleNote from '../ui/RuleNote.vue'
import DataTable from '../ui/DataTable.vue'
import Modal from '../ui/Modal.vue'
import Form from '../ui/Form.vue'
import FormField from '../ui/FormField.vue'
import PermButton from '../ui/PermButton.vue'
import StatusTag from '../ui/StatusTag.vue'
import { useToast } from '../ui/stores/ui'
import { inviteTypeLabel, statusLabel } from '../ui/labels'
import { listInvites, createInvite, withdrawInvite, listOrg, listUsers } from '../api/ledger'
const toast = useToast()
const invites = ref([])
const orgs = ref([])
const users = ref([])
const loading = ref(false)
const showInvite = ref(false)
const invForm = ref(null)
const invModel = ref({ type: 'INVITE', targetOrg: '', validDays: 7 })
const invRules = {
  type: [(v) => (v ? '' : '类型必填')],
  validDays: [(v) => { const n = parseInt(v, 10); return n >= 1 && n <= 30 ? '' : '有效期须为 1–30 天' }]
}
const invCols = [
  { key: 'code', label: '码值', sortable: true },
  { key: 'type', label: '类型' },
  { key: 'org', label: '目标组织', sortable: true },
  { key: 'creator', label: '创建人' },
  { key: 'validDays', label: '有效期', cls: 'num', sortable: true },
  { key: 'joined', label: '已加入', cls: 'num', sortable: true },
  { key: 'status', label: '状态', sortable: true },
  { key: 'createdAt', label: '创建时间', sortable: true }
]
function dynOptions(list) {
  return [...new Set(list.map(x => x.status).filter(Boolean))].map(v => ({ value: v, label: statusLabel(v) }))
}
const invFilters = computed(() => [{ key: 'status', label: '状态', options: dynOptions(invites.value) }])
const inviteRows = computed(() => invites.value.map(row => ({
  ...row,
  targetOrgName: row.targetOrgName || orgName(row.targetOrgId || row.targetOrg),
  creator: row.creator || userName(row.createdBy)
})))
function findOrg(id, nodes) {
  for (const org of nodes || []) {
    if (String(org.id) === String(id)) return org
    const child = findOrg(id, org.children)
    if (child) return child
  }
  return null
}
function orgName(id) { return findOrg(id, orgs.value)?.name || id || '' }
function userById(id) { return users.value.find(user => String(user.id) === String(id)) }
function userName(id) { return userById(id)?.name || id || '' }
function invActive(row) { return ['ACTIVE', 'VALID', '有效'].includes(row.status) }
async function load() {
  loading.value = true
  try { invites.value = await listInvites() } finally { loading.value = false }
}
function openInvite() { invModel.value = { type: 'INVITE', targetOrg: '', validDays: 7 }; showInvite.value = true }
async function submitInvite() {
  if (!invForm.value.validate()) return
  try {
    const body = { validDays: parseInt(invModel.value.validDays, 10), type: invModel.value.type }
    if (invModel.value.targetOrg) body.targetOrgId = invModel.value.targetOrg
    await createInvite(body)
    toast.success('邀请码已生成'); showInvite.value = false; load()
  } catch (e) { toast.error(e.message || '生成失败') }
}
async function revokeInvite(row) {
  try { await withdrawInvite(row.id || row.code); toast.success('邀请码已撤回', row.code); load() }
  catch (e) { toast.error(e.message || '撤回失败') }
}
onMounted(() => {
  load()
  listOrg().then(o => { orgs.value = o || [] }).catch(() => {})
  listUsers().then(u => { users.value = u || [] }).catch(() => {})
})
</script>
