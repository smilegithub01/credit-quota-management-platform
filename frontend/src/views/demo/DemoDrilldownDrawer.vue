<template>
  <el-drawer :model-value="modelValue" :size="drawerSize" direction="rtl" @update:model-value="$emit('update:modelValue', $event)">
    <template #header>
      <div class="drill-header">
        <b>{{ data ? data.customerName : '客户下钻' }}</b>
        <span class="hint" v-if="data">客户ID · {{ data.customerId }}</span>
      </div>
    </template>

    <div class="drill-body" v-loading="loading">
      <template v-if="data">
        <!-- ① 客户基本信息 + 所属集团 -->
        <section class="drill-section">
          <h3 class="drill-section__title">客户基本信息</h3>
          <div class="drill-kv">
            <div class="drill-kv__item">
              <span class="drill-kv__label">客户名称</span>
              <span class="drill-kv__value">{{ data.customerName || '—' }}</span>
            </div>
            <div class="drill-kv__item">
              <span class="drill-kv__label">客户类型</span>
              <span class="drill-kv__value">{{ data.customerType || '—' }}</span>
            </div>
            <div class="drill-kv__item">
              <span class="drill-kv__label">客户等级</span>
              <span class="drill-kv__value">{{ data.customerLevel || '—' }}</span>
            </div>
            <div class="drill-kv__item">
              <span class="drill-kv__label">所属行业</span>
              <span class="drill-kv__value">{{ data.industryType || '—' }}</span>
            </div>
          </div>
          <div v-if="(data.parentGroups || []).length" class="group-tags">
            <span class="group-tag" v-for="g in data.parentGroups" :key="g.groupId">
              {{ g.groupName }} · 控股 {{ g.controlRatio }}%
            </span>
          </div>
          <p v-else class="drill-muted">无所属集团</p>
        </section>

        <!-- ② 授信批复列表 -->
        <section class="drill-section">
          <h3 class="drill-section__title">
            授信批复 <span class="hint">{{ (data.approvals || []).length }} 笔</span>
          </h3>
          <div class="table-wrap">
            <el-table :data="data.approvals || []" size="small" empty-text="暂无批复">
              <el-table-column prop="applicationId" label="申请ID" width="130" />
              <el-table-column prop="applicationType" label="申请类型" width="130" />
              <el-table-column label="申请金额" width="120" align="right">
                <template #default="{ row }">{{ money(row.applicationAmount) }}</template>
              </el-table-column>
              <el-table-column prop="approveResult" label="批复结果" width="110" />
              <el-table-column prop="status" label="状态" width="100" />
              <el-table-column label="批复日期" width="150">
                <template #default="{ row }">{{ shortTime(row.approveDate) }}</template>
              </el-table-column>
            </el-table>
          </div>
        </section>

        <!-- ③ 额度树（父子层级） -->
        <section class="drill-section">
          <h3 class="drill-section__title">
            额度分层树 <span class="hint">父子层级 · 层层下钻</span>
          </h3>
          <div class="table-wrap">
            <el-table :data="data.quotaTree || []" size="small" row-key="quotaId"
                      :tree-props="{ children: 'children' }" default-expand-all empty-text="暂无额度">
              <el-table-column prop="quotaLevel" label="层级" width="100">
                <template #default="{ row }">
                  <span class="level-tag" :class="'level-' + String(row.quotaLevel || '').toLowerCase()">{{ row.quotaLevel }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="quotaType" label="额度类型" min-width="140" show-overflow-tooltip />
              <el-table-column prop="quotaSubtype" label="子类型" width="110" />
              <el-table-column label="总额度" width="120" align="right">
                <template #default="{ row }">{{ money(row.totalQuota) }}</template>
              </el-table-column>
              <el-table-column label="已用" width="120" align="right">
                <template #default="{ row }">{{ money(row.usedQuota) }}</template>
              </el-table-column>
              <el-table-column label="可用" width="120" align="right">
                <template #default="{ row }">{{ money(row.availableQuota) }}</template>
              </el-table-column>
              <el-table-column label="冻结" width="110" align="right">
                <template #default="{ row }">{{ money(row.frozenQuota) }}</template>
              </el-table-column>
              <el-table-column label="占用率" width="100" align="right">
                <template #default="{ row }">
                  <span :class="['rate', { 'rate--high': row.usageRate >= 80, 'rate--over': row.overLimit }]">
                    {{ row.usageRate }}%
                  </span>
                </template>
              </el-table-column>
              <el-table-column prop="quotaStatus" label="状态" width="100" />
            </el-table>
          </div>
        </section>

        <!-- ④ 业务流水明细 -->
        <section class="drill-section">
          <h3 class="drill-section__title">
            业务流水明细 <span class="hint">{{ (data.usages || []).length }} 笔</span>
          </h3>
          <div class="table-wrap">
            <el-table :data="data.usages || []" size="small" empty-text="暂无流水">
              <el-table-column prop="detailId" label="ID" width="70" />
              <el-table-column label="交易类型" width="140">
                <template #default="{ row }"><span class="type-tag">{{ actionLabel(row.transactionType) }}</span></template>
              </el-table-column>
              <el-table-column label="金额" width="120" align="right">
                <template #default="{ row }">{{ money(row.transactionAmount) }}</template>
              </el-table-column>
              <el-table-column prop="businessRefNo" label="业务单号" min-width="170" show-overflow-tooltip />
              <el-table-column label="来源系统" width="120">
                <template #default="{ row }">{{ systemLabel(row.businessSystem) }}</template>
              </el-table-column>
              <el-table-column label="交易时间" width="150">
                <template #default="{ row }">{{ shortTime(row.transactionTime) }}</template>
              </el-table-column>
              <el-table-column prop="remark" label="备注" min-width="150" show-overflow-tooltip />
            </el-table>
          </div>
        </section>
      </template>

      <div v-else-if="!loading" class="empty-hint">
        <div>{{ error ? '下钻数据加载失败，请重试' : '暂无下钻数据' }}</div>
        <el-button v-if="error" link type="primary" style="margin-top: 8px" @click="$emit('retry')">重试</el-button>
      </div>
    </div>
  </el-drawer>
</template>

<script>
export default {
  name: 'DemoDrilldownDrawer',
  props: {
    modelValue: { type: Boolean, default: false },
    data: { type: Object, default: null },
    loading: { type: Boolean, default: false },
    error: { type: Boolean, default: false },
    actions: { type: Array, default: () => [] },
    businessSystems: { type: Array, default: () => [] }
  },
  emits: ['update:modelValue', 'retry'],
  computed: {
    drawerSize() {
      return typeof window !== 'undefined' && window.innerWidth <= 767 ? '100%' : '60%'
    }
  },
  methods: {
    money(value) {
      const num = Number(value || 0)
      if (Math.abs(num) >= 100000000) return (num / 100000000).toFixed(2) + ' 亿'
      if (Math.abs(num) >= 10000) return (num / 10000).toFixed(2) + ' 万'
      return num.toFixed(2)
    },
    shortTime(value) {
      if (!value) return '—'
      return String(value).replace('T', ' ').slice(0, 19)
    },
    actionLabel(code) {
      const action = (this.actions || []).find(a => a.code === code)
      return action ? action.label : code
    },
    systemLabel(code) {
      if (!code) return '—'
      const sys = (this.businessSystems || []).find(s => s.code === code)
      return sys ? sys.label : code
    }
  }
}
</script>

<style lang="scss" scoped src="./DemoDrilldownDrawer.scss"></style>
