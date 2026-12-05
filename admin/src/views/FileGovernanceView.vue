<template>
  <div>
    <ViewHead title="文件治理与留存" sub="只读扫描文件引用与 4 年保留期；不提供删除入口，避免误删证据文件">
      <template #actions>
        <button class="btn btn-ghost" type="button" :disabled="loading" @click="load">刷新</button>
      </template>
      <template #meta>
        <PageMeta perm="config:manage" :extra="[
          { k: '文件', v: data.totalFiles, icon: 'file-text', cls: 'count' },
          { k: '孤儿候选', v: data.orphanCandidates, icon: 'alert', cls: 'count' },
          { k: '到期', v: data.retentionExpired, icon: 'clock', cls: 'count' }
        ]" />
      </template>
    </ViewHead>

    <div class="filter-bar mt16">
      <div class="fl">
        <label for="fg-days">未引用天数</label>
        <select id="fg-days" v-model.number="olderThanDays" class="ctl" @change="load">
          <option :value="1">1 天</option>
          <option :value="30">30 天</option>
          <option :value="90">90 天</option>
          <option :value="365">365 天</option>
        </select>
      </div>
      <span class="dim f12">保留年限 {{ data.retentionYears }} 年 · {{ data.purgeMode }}</span>
    </div>

    <LoadingSkeleton v-if="loading" :rows="6" />
    <div v-else-if="error" class="mt16"><ErrorState :reason="error" @retry="load" /></div>
    <template v-else>
      <div class="notice-bar mt16">
        <svg class="ic" aria-hidden="true"><use href="#i-lock" /></svg>
        <span><b>只读报告。</b>4 年保留期内不删除任何文件；孤儿候选需人工确认后再另行制定清理流程。</span>
      </div>

      <div class="stats mt16" style="display:flex;gap:12px;flex-wrap:wrap">
        <div class="chip on">总文件 {{ data.totalFiles }}</div>
        <div class="chip">被引用 {{ data.referencedFiles }}</div>
        <div class="chip">孤儿候选 {{ data.orphanCandidates }}</div>
        <div class="chip">保留期到期 {{ data.retentionExpired }}</div>
      </div>

      <div class="mt16">
        <DataTable :columns="cols" :rows="data.sample || []" :loading="false"
          empty-hint="当前条件下没有孤儿候选。">
          <template #cell-retentionExpired="{ row }">
            <span :class="['tag', row.retentionExpired ? 'tag-amber' : 'tag-ok']">
              {{ row.retentionExpired ? '已到期' : '保留中' }}
            </span>
          </template>
        </DataTable>
      </div>
      <p class="dim f12 mt12">仅展示前 50 条；报告不会删除 COS/本地文件，也不会改数据库。</p>
    </template>
  </div>
</template>
<script setup>
import { reactive, ref, onMounted } from 'vue'
import ViewHead from '../ui/ViewHead.vue'
import PageMeta from '../ui/PageMeta.vue'
import DataTable from '../ui/DataTable.vue'
import LoadingSkeleton from '../ui/states/LoadingSkeleton.vue'
import ErrorState from '../ui/states/ErrorState.vue'
import { fileGovernance } from '../api/admin'

const loading = ref(false)
const error = ref('')
const olderThanDays = ref(30)
const data = reactive({
  totalFiles: 0, referencedFiles: 0, orphanCandidates: 0,
  retentionExpired: 0, retentionYears: 4, purgeMode: 'REPORT_ONLY', sample: []
})
const cols = [
  { key: 'id', label: '文件 ID' },
  { key: 'contentType', label: '类型' },
  { key: 'sizeBytes', label: '大小(B)', cls: 'num' },
  { key: 'createdAt', label: '创建时间' },
  { key: 'retentionUntil', label: '保留至' },
  { key: 'retentionExpired', label: '状态' }
]

async function load() {
  loading.value = true
  error.value = ''
  try {
    const d = await fileGovernance(olderThanDays.value)
    Object.assign(data, d)
  } catch (e) {
    error.value = e.message || '加载失败'
  } finally {
    loading.value = false
  }
}
onMounted(load)
</script>
