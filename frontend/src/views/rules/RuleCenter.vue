<template>
  <div class="fusion-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">规则管理（控制与规则合并）</h2>
        <p class="page-head__desc">
          按强弱控分级（刚性拦截 / 柔性提示 / 白名单）统一展示额度控制规则与产品额度配置口径。
        </p>
      </div>
      <div class="page-head__actions">
        <el-button @click="$router.push('/preflight')">规则试算</el-button>
        <el-button v-if="isAdmin" type="primary" @click="$router.push('/quota/product-config')">配置产品规则</el-button>
      </div>
    </div>

    <div class="panel">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="强弱控分级矩阵" name="matrix">
          <div class="level-strip">
            <div class="level-chip level-chip--block">
              <strong>刚性拦截 (BLOCK)</strong>
              <span>硬约束未通过时直接拒绝提交或预占</span>
            </div>
            <div class="level-chip level-chip--warn">
              <strong>柔性提示 (WARN)</strong>
              <span>生成预警并记录跟踪，不阻断合法还款</span>
            </div>
            <div class="level-chip level-chip--allow">
              <strong>白名单 (ALLOW)</strong>
              <span>豁免须走运维复核（Maker-Checker）留痕</span>
            </div>
          </div>

          <el-table :data="controlRules" size="small">
            <el-table-column label="规则码" width="160">
              <template #default="{ row }"><span class="mono-cell">{{ row.code }}</span></template>
            </el-table-column>
            <el-table-column label="控制环节" prop="stage" width="130" />
            <el-table-column label="检查项与口径" prop="desc" min-width="240" />
            <el-table-column label="分级策略" width="120">
              <template #default="{ row }">
                <el-tag size="small" :type="levelTag(row.mode)" effect="plain">{{ modeLabel(row.mode) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="验证入口" width="110" align="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="$router.push(row.path)">查看 →</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="产品额度配置快照" name="products">
          <el-table :data="productRules" v-loading="loading" empty-text="暂无已启用的产品额度配置" size="small">
            <el-table-column label="产品编码" width="150">
              <template #default="{ row }"><span class="mono-cell">{{ row.productCode || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="产品名称" prop="productName" min-width="180" />
            <el-table-column label="默认币种" prop="currency" width="90" />
            <el-table-column label="是否循环" width="90">
              <template #default="{ row }">{{ row.revolving ? '循环' : '非循环' }}</template>
            </el-table-column>
            <el-table-column label="分配模式" width="120">
              <template #default="{ row }">{{ row.allocationMode === 'PRE_ALLOCATED' ? '独享(预分配)' : '共享上限' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'info'" effect="plain">
                  {{ row.status || 'ACTIVE' }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<script>
import { ref, computed, onMounted } from 'vue'
import { useStore } from 'vuex'
import { getActiveProductQuotas } from '@/api/productQuota'

const CONTROL_RULES = [
  { code: 'CP_GATE_BLOCK', stage: '用信前门控', desc: '批复生效前提条件（CP）未落实前禁止正式占用', mode: 'BLOCK', path: '/preflight' },
  { code: 'EXPIRY_STOP_NEW', stage: '到期控制', desc: '批复到期后自动停止新增预占与提款，允许还款释放', mode: 'BLOCK', path: '/lifecycle' },
  { code: 'LIMIT_EXPOSURE', stage: '敞口余额', desc: '校验 敞口 = 名义 − 低风险缓释 后的可用敞口余额', mode: 'BLOCK', path: '/preflight' },
  { code: 'TEMP_EXPIRED_LOCK', stage: '临时额度', desc: '临时额度到期后存量超基础额不动存量，仅挂锁停新增', mode: 'BLOCK', path: '/lifecycle' },
  { code: 'RESERVE_TIMEOUT', stage: '预占超时', desc: '核心预占超过阈值未收到回执时提示核实，不盲目释放', mode: 'WARN', path: '/alerts' },
  { code: 'USAGE_RATIO_WARN', stage: '使用率监测', desc: '授信使用率达到 85% / 95% 时分别触发关注与重点预警', mode: 'WARN', path: '/alerts' },
  { code: 'OPS_WHITELIST', stage: '白名单豁免', desc: '特殊情形白名单/调账/解冻须经 Maker-Checker 双人运维复核', mode: 'ALLOW', path: '/approval' }
]

export default {
  name: 'RuleCenter',
  setup() {
    const store = useStore()
    const activeTab = ref('matrix')
    const loading = ref(false)
    const productRules = ref([])
    const isAdmin = computed(() => store.getters.isAdmin)

    const levelTag = (mode) => (mode === 'BLOCK' ? 'danger' : mode === 'WARN' ? 'warning' : 'success')
    const modeLabel = (mode) => (mode === 'BLOCK' ? '刚性拦截' : mode === 'WARN' ? '柔性提示' : '白名单')

    const loadProducts = async () => {
      loading.value = true
      try {
        const res = await getActiveProductQuotas()
        const data = res?.data
        productRules.value = Array.isArray(data) ? data : (data?.records || data?.list || [])
      } catch (e) {
        productRules.value = []
      } finally {
        loading.value = false
      }
    }

    onMounted(loadProducts)

    return {
      activeTab,
      loading,
      productRules,
      controlRules: CONTROL_RULES,
      isAdmin,
      levelTag,
      modeLabel
    }
  }
}
</script>

<style scoped>
.fusion-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.page-head__title {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
  color: var(--text, #0b1221);
}

.page-head__desc {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--muted, #5a6577);
}

.page-head__actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.panel {
  background: var(--surface, #ffffff);
  border: 1px solid var(--border, #e5e8ee);
  border-radius: 12px;
  padding: 6px 18px 18px;
}

.level-strip {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}

.level-chip {
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid var(--border, #e5e8ee);
  background: var(--surface-sunken, #f8fafc);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.level-chip strong {
  font-size: 13px;
  color: var(--text, #0b1221);
}

.level-chip span {
  font-size: 12px;
  color: var(--muted, #5a6577);
}

.level-chip--block {
  border-left: 3px solid var(--danger, #dc2626);
}

.level-chip--warn {
  border-left: 3px solid var(--warn, #d97706);
}

.level-chip--allow {
  border-left: 3px solid var(--mitigation-solid, #0f766e);
}

.mono-cell {
  font-family: var(--font-mono, 'JetBrains Mono', ui-monospace, monospace);
  font-size: 12px;
}

@media (max-width: 900px) {
  .level-strip {
    grid-template-columns: 1fr;
  }
}
</style>
