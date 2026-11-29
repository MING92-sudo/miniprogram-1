<template>
  <template v-if="open">
    <div class="drawer-scrim open" @click="$emit('close')" />
    <aside class="drawer" role="dialog" aria-modal="true" :aria-label="title" tabindex="-1" @keydown.esc="$emit('close')">
      <div class="drawer-head">
        <div class="dh-top">
          <div class="grow">
            <h2>{{ title }}</h2>
            <div v-if="sub" class="dh-sub">{{ sub }}</div>
          </div>
          <button class="icon-btn dh-x" aria-label="关闭" @click="$emit('close')">
            <svg class="ic" aria-hidden="true"><use href="#i-x" /></svg>
          </button>
        </div>
        <div v-if="hasMeta" class="drawer-meta">
          <slot name="meta">
            <span v-if="meta.role" class="scope-pill">{{ meta.role }}</span>
            <span v-if="meta.perm" class="scope-pill" :title="'所需权限 ' + meta.perm">{{ permLabel }}</span>
            <span v-if="meta.scope" :class="['scope-pill', { all: meta.scope === 'ALL' }]">{{ meta.scope }}</span>
          </slot>
        </div>
      </div>
      <div class="drawer-body"><slot /></div>
      <div class="drawer-foot">
        <span v-if="note" class="ff-note" :title="note">
          <template v-if="noteHint">{{ noteHint }}</template>
          <svg v-else class="ic" aria-hidden="true"><use href="#i-lock" /></svg>
        </span>
        <slot name="footer" />
      </div>
    </aside>
  </template>
</template>
<script setup>
// 抽屉（原型 openDrawer/drawerHead 对齐）：右 620px + 元信息条 + Esc 关闭
import { computed, watch, nextTick, useSlots } from 'vue'
import { splitPermNote } from './perm-note'
const props = defineProps({
  open: Boolean, title: { type: String, default: '' }, sub: { type: String, default: '' },
  meta: { type: Object, default: () => ({}) }, note: { type: String, default: '' }
})
defineEmits(['close'])
const slots = useSlots()
// 权限码收进 title 悬停提示，只留中文说明（无说明时显示锁图标）
const noteHint = computed(() => splitPermNote(props.note).hint)
// 元信息条：查看类权限码显示「只读」，其余显示「需权限」，权限码本身仅悬停可见
const permLabel = computed(() => {
  const p = props.meta.perm || ''
  if (!p) return ''
  return /:(view|read|list)$/.test(p) ? '只读' : '需权限'
})
const hasMeta = computed(() => Boolean(props.meta.role || props.meta.perm || props.meta.scope) || Boolean(slots.meta))
watch(() => props.open, async (o) => { if (o) { await nextTick(); document.querySelector('.drawer')?.focus() } })
</script>