<template>
  <div>
    <ViewHead title="系统就绪与数据质量" sub="上线/演示前检查主数据缺口；阻断项清零后可继续，告警项需尽快补齐">
      <template #actions>
        <button class="btn btn-ghost" type="button" :disabled="loading" @click="load">刷新</button>
      </template>
      <template #meta>
        <PageMeta perm="config:manage" :extra="[
          { k: '阻断', v: blockers.length, icon: 'alert', cls: 'count' },
          { k: '告警', v: warnings.length, icon: 'clock', cls: 'count' }
        ]" />
      </template>
    </ViewHead>
    <LoadingSkeleton v-if="loading" :rows="6" />
    <div v-else-if="error" class="mt16">
      <ErrorState :reason="error" @retry="load" />
    </div>
    <template v-else>
      <div class="notice-bar mt16" :class="{ 'notice-danger': !ready }">
        <svg class="ic" aria-hidden="true"><use href="#i-shield" /></svg>
        <span v-if="ready"><b>就绪。</b>当前没有阻断项，告警项按列表逐项补齐。</span>
        <span v-else><b>未就绪。</b>存在 {{ blockers.length }} 个阻断项，请先处理再演示/上线。</span>
      </div>

      <div class="mt16">
        <h3 class="sec-t">阻断项</h3>
        <DataTable :columns="cols" :rows="blockers" :loading="false" empty-hint="没有阻断项。">
          <template #cell-link="{ row }">
            <router-link v-if="row.link" :to="row.link">{{ row.link }}</router-link>
            <span v-else>—</span>
          </template>
        </DataTable>
      </div>
      <div class="mt16">
        <h3 class="sec-t">告警项</h3>
        <DataTable :columns="cols" :rows="warnings" :loading="false" empty-hint="没有告警项。">
          <template #cell-link="{ row }">
            <router-link v-if="row.link" :to="row.link">{{ row.link }}</router-link>
            <span v-else>—</span>
          </template>
        </DataTable>
      </div>
      <p class="dim f12 mt12">生成时间：{{ generatedAt || '—' }} · 数据只读，修改请前往对应页面。</p>
    </template>
  </div>
</template>
<script setup>
import { ref, computed, onMounted } from 'vue'
import ViewHead from '../ui/ViewHead.vue'
import PageMeta from '../ui/PageMeta.vue'
import DataTable from '../ui/DataTable.vue'
import LoadingSkeleton from '../ui/states/LoadingSkeleton.vue'
import ErrorState from '../ui/states/ErrorState.vue'
import { readiness } from '../api/admin'

const loading = ref(false)
const error = ref('')
const blockers = ref([])
const warnings = ref([])
const generatedAt = ref('')
const ready = computed(() => blockers.value.length === 0)
const cols = [
  { key: 'message', label: '问题' },
  { key: 'count', label: '数量', cls: 'num' },
  { key: 'code', label: '编码' },
  { key: 'link', label: '处理入口' }
]

async function load() {
  loading.value = true
  error.value = ''
  try {
    const data = await readiness()
    blockers.value = data.blockers || []
    warnings.value = data.warnings || []
    generatedAt.value = data.generatedAt || ''
  } catch (e) {
    error.value = e.message || '加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
