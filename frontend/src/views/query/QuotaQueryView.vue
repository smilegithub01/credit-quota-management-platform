<template>
  <div class="quota-query-view">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">多维查询视图</h2>
        <p class="page-head__desc">集团成员汇总、多层额度管控树（集团→客户→产品）、批复台账与业务用信流水全景查询</p>
      </div>
      <div class="page-head__actions">
        <el-button @click="refreshActiveTab">
          <el-icon><Refresh /></el-icon>刷新数据
        </el-button>
      </div>
    </div>

    <el-tabs v-model="activeTab" type="border-card" @tab-change="onTabChange">
      <!-- Tab 1: 多层管控树 & 集团成员视图 -->
      <el-tab-pane label="多层管控树与集团视图" name="hierarchy">
        <div class="toolbar-row">
          <el-input
            v-model="hierarchyQuery.customerId"
            placeholder="输入客户编号查询额度树（如 CUST0001）"
            style="width: 280px"
            clearable
            @keyup.enter="queryCustomerTree"
          />
          <el-button type="primary" @click="queryCustomerTree">查客户额度树</el-button>
          <el-input-number
            v-model="hierarchyQuery.quotaId"
            :min="1"
            :controls="false"
            placeholder="或输入额度ID"
            style="width: 150px"
          />
          <el-button @click="querySingleQuotaHierarchy">查单笔层级链</el-button>
        </div>

        <div v-if="singleHierarchy" class="hierarchy-card">
          <div class="hierarchy-card__head">
            <span>额度 #{{ singleHierarchy.currentQuota?.quotaId }} 层级链</span>
            <el-tag size="small" :type="singleHierarchy.allocationMode === 'PRE_ALLOCATED' ? 'warning' : 'success'">
              {{ singleHierarchy.allocationMode === 'PRE_ALLOCATED' ? '预分配模式' : '共享上限模式' }}
            </el-tag>
          </div>
          <div class="ancestor-chain" v-if="singleHierarchy.ancestors && singleHierarchy.ancestors.length">
            <span class="chain-label">上级管控链：</span>
            <el-tag
              v-for="anc in singleHierarchy.ancestors"
              :key="anc.quotaId"
              size="small"
              style="margin-right: 6px"
            >
              #{{ anc.quotaId }} ({{ anc.quotaLevel }} · {{ anc.customerId }} · 可用 ¥{{ fmt(anc.availableQuota) }})
            </el-tag>
          </div>
          <el-tree
            v-if="singleHierarchy.tree"
            :data="[singleHierarchy.tree]"
            :props="{ label: 'quotaType', children: 'children' }"
            default-expand-all
            style="margin-top: 10px"
          >
            <template #default="{ data }">
              <div class="tree-node">
                <el-tag size="small" effect="dark">{{ levelLabel(data.quotaLevel) }}</el-tag>
                <b>#{{ data.quotaId }}</b>
                <span>{{ data.customerName || data.customerId }}</span>
                <span class="muted">({{ data.quotaType }})</span>
                <span>总额 ¥{{ fmt(data.totalQuota) }}</span>
                <span>已用 ¥{{ fmt(data.usedQuota) }}</span>
                <span class="avail">可用 ¥{{ fmt(data.availableQuota) }}</span>
                <el-tag size="small" :type="data.quotaStatus === 'ACTIVE' ? 'success' : 'danger'">{{ data.quotaStatus }}</el-tag>
              </div>
            </template>
          </el-tree>
        </div>

        <div v-if="customerTrees.length" class="hierarchy-card">
          <div class="hierarchy-card__head">
            <span>客户 {{ hierarchyQuery.customerId }} 名下额度树</span>
          </div>
          <el-tree
            :data="customerTrees"
            :props="{ label: 'quotaType', children: 'children' }"
            default-expand-all
          >
            <template #default="{ data }">
              <div class="tree-node">
                <el-tag size="small">{{ levelLabel(data.quotaLevel) }}</el-tag>
                <b>#{{ data.quotaId }}</b>
                <span>{{ data.quotaType }}</span>
                <el-tag size="small" effect="plain">{{ data.allocationMode === 'PRE_ALLOCATED' ? '预分配' : '共享上限' }}</el-tag>
                <span>总额 ¥{{ fmt(data.totalQuota) }}</span>
                <span>已用 ¥{{ fmt(data.usedQuota) }}</span>
                <span class="avail">可用 ¥{{ fmt(data.availableQuota) }}</span>
                <el-tag size="small" :type="data.quotaStatus === 'ACTIVE' ? 'success' : 'danger'">{{ data.quotaStatus }}</el-tag>
              </div>
            </template>
          </el-tree>
        </div>

        <h4 class="section-title">集团与成员额度逐层汇总</h4>
        <el-table :data="groupsData" v-loading="groupsLoading" stripe empty-text="暂无集团关系数据">
          <el-table-column type="expand">
            <template #default="{ row }">
              <el-table :data="row.members || []" size="small" border style="margin: 8px 24px; width: calc(100% - 48px)">
                <el-table-column prop="customerId" label="成员编号" width="130" />
                <el-table-column prop="customerName" label="成员名称" min-width="160" />
                <el-table-column prop="relationshipType" label="关系类型" width="110" />
                <el-table-column label="持股比例" width="100" align="right">
                  <template #default="{ row: m }">{{ m.controlRatio != null ? m.controlRatio + '%' : '-' }}</template>
                </el-table-column>
                <el-table-column label="总额度" width="130" align="right">
                  <template #default="{ row: m }">¥{{ fmt(m.totalQuota) }}</template>
                </el-table-column>
                <el-table-column label="已用额度" width="130" align="right">
                  <template #default="{ row: m }">¥{{ fmt(m.usedQuota) }}</template>
                </el-table-column>
                <el-table-column label="可用额度" width="130" align="right">
                  <template #default="{ row: m }">¥{{ fmt(m.availableQuota) }}</template>
                </el-table-column>
                <el-table-column label="操作" width="100">
                  <template #default="{ row: m }">
                    <el-button link type="primary" size="small" @click="openDrilldown(m.customerId)">下钻</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </template>
          </el-table-column>
          <el-table-column prop="groupId" label="集团编号" width="140" />
          <el-table-column prop="groupName" label="集团名称" min-width="180" />
          <el-table-column prop="memberCount" label="成员数" width="90" align="center" />
          <el-table-column label="集团总额度" width="150" align="right">
            <template #default="{ row }">¥{{ fmt(row.totalQuota) }}</template>
          </el-table-column>
          <el-table-column label="集团已用" width="150" align="right">
            <template #default="{ row }">¥{{ fmt(row.usedQuota) }}</template>
          </el-table-column>
          <el-table-column label="集团可用" width="150" align="right">
            <template #default="{ row }">¥{{ fmt(row.availableQuota) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="110">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openDrilldown(row.groupId)">集团下钻</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- Tab 2: 客户 / 批复 / 限额三层全景视图 -->
      <el-tab-pane label="三层全景视图" name="layers">
        <div class="kpi-strip" v-if="layersData.summary">
          <div class="kpi-box"><span>客户总数</span><b>{{ layersData.summary.customerCount || 0 }}</b></div>
          <div class="kpi-box"><span>授信批复数</span><b>{{ layersData.summary.approvalCount || 0 }}</b></div>
          <div class="kpi-box"><span>有效额度数</span><b>{{ layersData.summary.quotaCount || 0 }}</b></div>
          <div class="kpi-box"><span>全行授信总额</span><b>¥{{ fmt(layersData.summary.totalQuota) }}</b></div>
          <div class="kpi-box"><span>全行已用</span><b>¥{{ fmt(layersData.summary.usedQuota) }}</b></div>
        </div>

        <el-radio-group v-model="layerSubTab" style="margin-bottom: 12px">
          <el-radio-button label="quotas">限额层明细</el-radio-button>
          <el-radio-button label="approvals">批复层明细</el-radio-button>
          <el-radio-button label="customers">客户层明细</el-radio-button>
        </el-radio-group>

        <el-table v-if="layerSubTab === 'quotas'" :data="layersData.quotas || []" v-loading="layersLoading" stripe>
          <el-table-column prop="quotaId" label="额度ID" width="90" />
          <el-table-column prop="customerId" label="客户编号" width="130" />
          <el-table-column prop="customerName" label="客户名称" min-width="150" show-overflow-tooltip />
          <el-table-column prop="quotaLevel" label="层级" width="100">
            <template #default="{ row }">{{ levelLabel(row.quotaLevel) }}</template>
          </el-table-column>
          <el-table-column prop="quotaType" label="额度类型" width="140" />
          <el-table-column label="总额度" width="135" align="right">
            <template #default="{ row }">¥{{ fmt(row.totalQuota) }}</template>
          </el-table-column>
          <el-table-column label="可用额度" width="135" align="right">
            <template #default="{ row }">¥{{ fmt(row.availableQuota) }}</template>
          </el-table-column>
          <el-table-column prop="quotaStatus" label="状态" width="95" />
          <el-table-column label="操作" width="100">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openDrilldown(row.customerId)">下钻</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-table v-else-if="layerSubTab === 'approvals'" :data="layersData.approvals || []" v-loading="layersLoading" stripe>
          <el-table-column prop="applicationId" label="批复/申请ID" width="170" />
          <el-table-column prop="customerId" label="客户编号" width="130" />
          <el-table-column prop="applicationType" label="授信类型" width="130" />
          <el-table-column label="批复金额" width="140" align="right">
            <template #default="{ row }">¥{{ fmt(row.applicationAmount) }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="110" />
          <el-table-column label="操作" width="100">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openDrilldown(row.customerId)">下钻</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-table v-else :data="layersData.customers || []" v-loading="layersLoading" stripe>
          <el-table-column prop="customerId" label="客户编号" width="140" />
          <el-table-column prop="customerName" label="客户名称" min-width="170" />
          <el-table-column prop="customerType" label="客户类型" width="120" />
          <el-table-column prop="creditRating" label="信用评级" width="100" />
          <el-table-column prop="status" label="状态" width="100" />
          <el-table-column label="操作" width="100">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openDrilldown(row.customerId)">下钻</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- Tab 3: 业务用信流水明细查询 -->
      <el-tab-pane label="业务流水明细查询" name="usage">
        <el-form :model="usageFilter" inline label-width="76px" style="margin-bottom: 12px">
          <el-form-item label="客户编号">
            <el-input v-model="usageFilter.customerId" placeholder="客户编号" clearable style="width: 140px" />
          </el-form-item>
          <el-form-item label="额度ID">
            <el-input-number v-model="usageFilter.quotaId" :min="1" :controls="false" placeholder="额度ID" style="width: 110px" />
          </el-form-item>
          <el-form-item label="交易类型">
            <el-select v-model="usageFilter.transactionType" placeholder="全部" clearable style="width: 135px">
              <el-option label="占用 OCCUPY" value="OCCUPY" />
              <el-option label="释放 RELEASE" value="RELEASE" />
              <el-option label="预占 PRE_OCCUPY" value="PRE_OCCUPY" />
              <el-option label="取消预占" value="CANCEL_PRE_OCCUPY" />
              <el-option label="冻结 FREEZE" value="FREEZE" />
              <el-option label="解冻 UNFREEZE" value="UNFREEZE" />
              <el-option label="调整 ADJUST" value="ADJUST" />
              <el-option label="停用 DISABLE" value="DISABLE" />
              <el-option label="启用 ENABLE" value="ENABLE" />
            </el-select>
          </el-form-item>
          <el-form-item label="来源系统">
            <el-select v-model="usageFilter.businessSystem" placeholder="全部" clearable style="width: 135px">
              <el-option label="信贷核心 LOAN_SYS" value="LOAN_SYS" />
              <el-option label="贸易系统 TRADE_SYS" value="TRADE_SYS" />
              <el-option label="票据系统 BILL_SYS" value="BILL_SYS" />
              <el-option label="手工管理 MANUAL" value="MANUAL" />
            </el-select>
          </el-form-item>
          <el-form-item label="关键字">
            <el-input v-model="usageFilter.keyword" placeholder="流水号 / 备注" clearable style="width: 150px" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="searchUsage">查询</el-button>
            <el-button @click="resetUsage">重置</el-button>
            <el-button @click="exportUsage">导出CSV</el-button>
          </el-form-item>
        </el-form>

        <el-table :data="usageList" v-loading="usageLoading" stripe>
          <el-table-column prop="detailId" label="流水ID" width="90" />
          <el-table-column prop="quotaId" label="额度ID" width="90" />
          <el-table-column prop="customerId" label="客户编号" width="120" />
          <el-table-column prop="transactionType" label="交易类型" width="140" />
          <el-table-column label="交易金额" width="130" align="right">
            <template #default="{ row }">¥{{ fmt(row.transactionAmount) }}</template>
          </el-table-column>
          <el-table-column label="交易后余额" width="135" align="right">
            <template #default="{ row }">¥{{ fmt(row.afterBalance) }}</template>
          </el-table-column>
          <el-table-column prop="businessSystem" label="来源系统" width="120" />
          <el-table-column prop="businessRefNo" label="业务参考号" min-width="150" show-overflow-tooltip />
          <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
          <el-table-column label="交易时间" width="165">
            <template #default="{ row }">{{ formatDateTime(row.transactionTime) }}</template>
          </el-table-column>
        </el-table>

        <div class="pagination-area">
          <el-pagination
            v-model:current-page="usagePage.pageNum"
            v-model:page-size="usagePage.pageSize"
            :page-sizes="[10, 20, 50, 100]"
            :total="usagePage.total"
            layout="total, sizes, prev, pager, next"
            @size-change="loadUsage"
            @current-change="loadUsage"
          />
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 单一客户下钻抽屉 -->
    <el-drawer v-model="drillVisible" title="客户授信全景下钻" size="620px">
      <div v-if="drillData" v-loading="drillLoading">
        <el-descriptions :column="2" border size="small" style="margin-bottom: 16px">
          <el-descriptions-item label="客户编号">{{ drillData.customer?.customerId }}</el-descriptions-item>
          <el-descriptions-item label="客户名称">{{ drillData.customer?.customerName }}</el-descriptions-item>
          <el-descriptions-item label="客户类型">{{ drillData.customer?.customerType }}</el-descriptions-item>
          <el-descriptions-item label="信用评级">{{ drillData.customer?.creditRating || '-' }}</el-descriptions-item>
        </el-descriptions>

        <h4 class="section-title">名下额度 ({{ (drillData.quotas || []).length }})</h4>
        <el-table :data="drillData.quotas || []" size="small" border style="margin-bottom: 16px">
          <el-table-column prop="quotaId" label="ID" width="70" />
          <el-table-column prop="quotaLevel" label="层级" width="90" />
          <el-table-column prop="quotaType" label="产品/类型" min-width="120" />
          <el-table-column label="总额度" width="110" align="right">
            <template #default="{ row }">¥{{ fmt(row.totalQuota) }}</template>
          </el-table-column>
          <el-table-column label="可用" width="110" align="right">
            <template #default="{ row }">¥{{ fmt(row.availableQuota) }}</template>
          </el-table-column>
          <el-table-column prop="quotaStatus" label="状态" width="85" />
        </el-table>

        <h4 class="section-title">近期用信流水 ({{ (drillData.usageDetails || []).length }})</h4>
        <el-table :data="drillData.usageDetails || []" size="small" border>
          <el-table-column prop="transactionType" label="类型" width="120" />
          <el-table-column label="金额" width="105" align="right">
            <template #default="{ row }">¥{{ fmt(row.transactionAmount) }}</template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" show-overflow-tooltip />
        </el-table>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { getLayers, getGroups, getUsageDetails, getCustomerDrilldown } from '@/api/view'
import { getQuotaHierarchy, getCustomerQuotaHierarchy } from '@/api/quota'
import { exportCsv, formatDateTime } from '@/utils/export'

const activeTab = ref('hierarchy')
const layerSubTab = ref('quotas')

const groupsData = ref([])
const groupsLoading = ref(false)

const hierarchyQuery = reactive({
  customerId: '',
  quotaId: null
})
const singleHierarchy = ref(null)
const customerTrees = ref([])

const layersData = ref({})
const layersLoading = ref(false)

const usageFilter = reactive({
  customerId: '',
  quotaId: null,
  transactionType: '',
  businessSystem: '',
  keyword: ''
})
const usageList = ref([])
const usageLoading = ref(false)
const usagePage = reactive({ pageNum: 1, pageSize: 20, total: 0 })

const drillVisible = ref(false)
const drillLoading = ref(false)
const drillData = ref(null)

const fmt = (val) => Number(val || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const levelLabel = (lv) => ({ GROUP: '集团', CUSTOMER: '客户', PRODUCT: '产品' }[lv] || lv || '-')

const loadGroups = async () => {
  groupsLoading.value = true
  try {
    const res = await getGroups()
    groupsData.value = (res.data && res.data.groups) || res.groups || []
  } catch (e) {
    // 拦截器处理
  } finally {
    groupsLoading.value = false
  }
}

const queryCustomerTree = async () => {
  if (!hierarchyQuery.customerId) return
  singleHierarchy.value = null
  try {
    const res = await getCustomerQuotaHierarchy(hierarchyQuery.customerId.trim())
    customerTrees.value = res.data || res || []
  } catch (e) {
    // 拦截器处理
  }
}

const querySingleQuotaHierarchy = async () => {
  if (!hierarchyQuery.quotaId) return
  customerTrees.value = []
  try {
    const res = await getQuotaHierarchy(hierarchyQuery.quotaId)
    singleHierarchy.value = res.data || res
  } catch (e) {
    // 拦截器处理
  }
}

const loadLayers = async () => {
  layersLoading.value = true
  try {
    const res = await getLayers()
    layersData.value = res.data || res || {}
  } catch (e) {
    // 拦截器处理
  } finally {
    layersLoading.value = false
  }
}

const loadUsage = async () => {
  usageLoading.value = true
  try {
    const res = await getUsageDetails({
      customerId: usageFilter.customerId || undefined,
      quotaId: usageFilter.quotaId || undefined,
      transactionType: usageFilter.transactionType || undefined,
      businessSystem: usageFilter.businessSystem || undefined,
      keyword: usageFilter.keyword || undefined,
      pageNum: usagePage.pageNum,
      pageSize: usagePage.pageSize
    })
    const payload = res.data || res || {}
    usageList.value = payload.list || []
    usagePage.total = payload.total || 0
  } catch (e) {
    // 拦截器处理
  } finally {
    usageLoading.value = false
  }
}

const searchUsage = () => {
  usagePage.pageNum = 1
  loadUsage()
}

const resetUsage = () => {
  usageFilter.customerId = ''
  usageFilter.quotaId = null
  usageFilter.transactionType = ''
  usageFilter.businessSystem = ''
  usageFilter.keyword = ''
  searchUsage()
}

const exportUsage = () => {
  exportCsv('业务用信流水明细', usageList.value, [
    { key: 'detailId', label: '流水ID' },
    { key: 'quotaId', label: '额度ID' },
    { key: 'customerId', label: '客户编号' },
    { key: 'transactionType', label: '交易类型' },
    { key: 'transactionAmount', label: '交易金额' },
    { key: 'afterBalance', label: '交易后余额' },
    { key: 'businessSystem', label: '来源系统' },
    { key: 'businessRefNo', label: '业务参考号' },
    { key: 'remark', label: '备注' }
  ])
}

const openDrilldown = async (customerId) => {
  if (!customerId) return
  drillVisible.value = true
  drillLoading.value = true
  try {
    const res = await getCustomerDrilldown(customerId)
    drillData.value = res.data || res
  } catch (e) {
    // 拦截器处理
  } finally {
    drillLoading.value = false
  }
}

const onTabChange = (name) => {
  if (name === 'hierarchy' && !groupsData.value.length) loadGroups()
  if (name === 'layers' && !layersData.value.summary) loadLayers()
  if (name === 'usage' && !usageList.value.length) loadUsage()
}

const refreshActiveTab = () => {
  if (activeTab.value === 'hierarchy') loadGroups()
  else if (activeTab.value === 'layers') loadLayers()
  else loadUsage()
}

onMounted(loadGroups)
</script>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
.page-head__title { margin: 0 0 4px; font-size: 20px; }
.page-head__desc { margin: 0; color: #64748b; font-size: 13px; }
.toolbar-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 16px;
}
.hierarchy-card {
  border: 1px solid var(--border, #E5E8EE);
  border-radius: 8px;
  padding: 14px;
  margin-bottom: 16px;
  background: var(--surface-sunken, #F8FAFC);
}
.hierarchy-card__head {
  display: flex;
  align-items: center;
  gap: 10px;
  font-weight: 600;
  margin-bottom: 8px;
}
.ancestor-chain {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  margin-bottom: 8px;
}
.chain-label { font-size: 13px; color: var(--muted, #5A6577); }
.tree-node {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
}
.tree-node .muted { color: #64748b; }
.tree-node .avail { color: #059669; font-weight: 600; }
.section-title { margin: 16px 0 10px; font-size: 15px; color: var(--text, #0B1221); }
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.kpi-box {
  background: var(--surface-sunken, #F8FAFC);
  border: 1px solid var(--border, #E5E8EE);
  border-radius: 8px;
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.kpi-box span { font-size: 12px; color: #64748b; }
.kpi-box b { font-size: 18px; color: var(--text, #0B1221); }
.pagination-area { margin-top: 14px; display: flex; justify-content: flex-end; }
</style>
