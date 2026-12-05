<template>
  <span class="more-menu" ref="root">
    <button ref="trigger" class="btn btn-ghost btn-xs" type="button" @click.stop="toggle">
      {{ label }} <svg class="ic ic-sm" aria-hidden="true"><use href="#i-chevron-down" /></svg>
    </button>
    <span v-if="open" ref="panel" class="more-panel" :style="panelStyle" @click="open = false"><slot /></span>
  </span>
</template>
<script setup>
// 行内「更多 ▾」下拉（参照 sptecloud 员工管理行操作）：点击外部自动收起
// 面板改为 fixed 并按触发按钮定位：表格容器 overflow-x:auto 会裁掉 absolute 面板，
// 之前面板被挤到表格底部、盖住分页条，并且会撑出一条纵向滚动条。
import { ref, computed, nextTick, onMounted, onBeforeUnmount } from 'vue'
defineProps({ label: { type: String, default: '更多' } })
const open = ref(false)
const root = ref(null)
const trigger = ref(null)
const panel = ref(null)
const pos = ref({ top: 0, left: 0, minWidth: 128 })

const panelStyle = computed(() => ({
  top: `${pos.value.top}px`,
  left: `${pos.value.left}px`,
  minWidth: `${pos.value.minWidth}px`
}))

function place() {
  const btn = trigger.value && trigger.value.getBoundingClientRect
  const el = panel.value
  if (!btn || !el) return
  const rect = trigger.value.getBoundingClientRect()
  const margin = 8
  const width = Math.max(128, rect.width, el.offsetWidth || 0)
  const height = el.offsetHeight || 0
  const left = Math.max(margin, Math.min(rect.right - width, window.innerWidth - width - margin))
  let top = rect.bottom + 4
  if (top + height > window.innerHeight - margin) {
    const above = rect.top - height - 4
    top = above >= margin ? above : Math.max(margin, window.innerHeight - height - margin)
  }
  pos.value = { top, left, minWidth: width }
}

async function toggle() {
  open.value = !open.value
  if (open.value) {
    await nextTick()
    place()
  }
}
function onDoc(e) { if (root.value && !root.value.contains(e.target)) open.value = false }
function onViewportChange() { if (open.value) place() }
onMounted(() => {
  document.addEventListener('click', onDoc)
  window.addEventListener('resize', onViewportChange)
  window.addEventListener('scroll', onViewportChange, true)
})
onBeforeUnmount(() => {
  document.removeEventListener('click', onDoc)
  window.removeEventListener('resize', onViewportChange)
  window.removeEventListener('scroll', onViewportChange, true)
})
</script>
<style scoped>
.more-menu { display: inline-block }
.more-panel {
  position: fixed; z-index: 65;
  display: flex; flex-direction: column; gap: 2px; padding: 4px;
  background: var(--panel); border: 1px solid var(--line-2);
  border-radius: var(--r-card); box-shadow: 0 12px 32px rgba(15, 23, 42, .18);
}
.more-panel :deep(.btn) { justify-content: flex-start; width: 100% }
</style>
