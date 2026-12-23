<template>
  <el-tree
    class="qht"
    :class="{ 'qht--compact': compact }"
    :data="data"
    :props="treeProps"
    default-expand-all
    :indent="16"
    :empty-text="emptyText"
  >
    <template #default="{ data: node }">
      <div class="qht-node">
        <QuotaTreeBadge kind="level" :label="node.quotaLevel" />
        <b class="qht-id">#{{ node.quotaId }}</b>
        <span class="qht-name">{{ displayName(node) }}</span>
        <QuotaTreeBadge v-if="showAllocation" kind="allocation" :allocation="node.allocationMode" />
        <span class="qht-amounts">
          <span class="qht-amt">总额 ¥{{ fmt(node.totalQuota) }}</span>
          <span v-if="!compact" class="qht-amt">已用 ¥{{ fmt(node.usedQuota) }}</span>
          <span class="qht-amt qht-amt--avail">可用 ¥{{ fmt(node.availableQuota) }}</span>
        </span>
        <QuotaTreeBadge kind="status" :status="node.quotaStatus" />
      </div>
    </template>
  </el-tree>
</template>

<script setup>
const props = defineProps({
  data: { type: Array, default: () => [] },
  showCustomer: { type: Boolean, default: false },
  showAllocation: { type: Boolean, default: true },
  compact: { type: Boolean, default: false },
  emptyText: { type: String, default: '暂无额度树数据' }
})

const treeProps = { label: 'quotaType', children: 'children' }
const fmt = (val) => Number(val || 0).toLocaleString('zh-CN', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2
})
const displayName = (node) => {
  if (props.showCustomer) {
    const who = node.customerName || node.customerId || ''
    return who ? `${who} · ${node.quotaType || ''}` : (node.quotaType || '-')
  }
  return node.quotaType || node.customerName || node.customerId || '-'
}
</script>

<style scoped>
.qht :deep(.el-tree-node__content) {
  min-height: 30px;
  padding-right: 8px;
}

.qht-node {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  width: 100%;
  min-width: 0;
  font-size: 12.5px;
  line-height: 1.4;
}

.qht--compact .qht-node {
  gap: 6px;
  font-size: 12px;
}

.qht-id {
  color: var(--text);
  font-variant-numeric: tabular-nums;
  flex: none;
}

.qht-name {
  color: var(--text-regular);
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.qht-amounts {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  margin-left: auto;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  flex: none;
}

.qht--compact .qht-amounts {
  gap: 8px;
}

.qht-amt {
  color: var(--text-regular);
}

.qht-amt--avail {
  color: var(--mitigation-solid);
  font-weight: 600;
}
</style>
