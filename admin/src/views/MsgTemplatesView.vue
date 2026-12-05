<template>
  <div>
    <ViewHead title="消息模板" sub="微信订阅消息通知模板 · 与「检查项模板」区分（此为通知消息）">
      <template #meta><PageMeta perm="config:manage" :extra="[{ k: '模板数', v: 0, icon: 'message', cls: 'count' }]" /></template>
    </ViewHead>
    <div class="card mt16">
      <div class="card-body">
        <div class="col gap8">
          <b>暂无消息模板</b>
        </div>
      </div>
    </div>
  </div>
</template>
<script setup>
// 消息模板：后端无模板 CRUD 端点，页面保持空态，不伪造数据
import ViewHead from '../ui/ViewHead.vue'
import PageMeta from '../ui/PageMeta.vue'
</script>
