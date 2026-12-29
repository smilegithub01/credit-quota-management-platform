<template>
  <div class="quota-query-view">
    <div class="page-head">
      <div>
        <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
          <h2 class="page-head__title">多维查询视图</h2>
          <DemoOnlyBadge label="可新增授信试算仅演示" title="仅展示预占 / 审批预留 / 可新增授信试算口径，不落授信账本" />
        </div>
        <p class="page-head__desc">双层限额（客户限额 + 授信额度）· 独享/共享 · 集团成员汇总、多层额度树与用信流水下钻</p>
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
            placeholder="客户编号（如 CUST0001）"
            style="width: 310px; max-width: 100%"
            clearable
            @keyup.enter="queryCustomerTree"
          />
          <el-button type="primary" :loading="hierarchyLoading" @click="queryCustomerTree">查客户额度树</el-button>
          <el-input-number
            v-model="hierarchyQuery.quotaId"
            :min="1"
            :controls="false"
            placeholder="或输入额度ID"
            style="width: 150px"
          />
          <el-button :loading="hierarchyLoading" @click="querySingleQuotaHierarchy">查单笔层级链</el-button>
        </div>

        <el-alert
          v-if="hierarchyError"
          type="warning"
          :title="hierarchyError"
          show-icon
          closable
          style="margin-bottom: 12px"
          @close="hierarchyError = ''"
        />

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
              style="margin-right: 6px; cursor: pointer"
              @click="openDrilldown(anc.customerId)"
            >
              #{{ anc.quotaId }} ({{ levelLabel(anc.quotaLevel) }} · {{ anc.customerId }} · 可用 ¥{{ fmt(anc.availableQuota) }})
            </el-tag>
          </div>
          <QuotaHierarchyTree
            v-if="singleHierarchy.tree"
            :data="[singleHierarchy.tree]"
            show-customer
            style="margin-top: 10px"
          />
        </div>

        <div v-if="customerTrees.length" class="hierarchy-card">
          <div class="hierarchy-card__head">
            <span>客户 {{ hierarchyQuery.customerId }} 名下额度树</span>
            <el-button link type="primary" size="small" @click="openDrilldown(hierarchyQuery.customerId.trim())">
              打开客户下钻
            </el-button>
          </div>
          <QuotaHierarchyTree :data="customerTrees" />
        </div>
        <el-empty
          v-else-if="hierarchyEmptyText"
          :description="hierarchyEmptyText"
          :image-size="64"
          style="margin-bottom: 16px"
        />

        <div class="section-head">
          <h4 class="section-title">集团与成员对全账本的贡献</h4>
          <el-radio-group v-if="!groupsLoading && !groupsError" v-model="groupFilterType" size="small">
            <el-radio-button label="ALL">全部 ({{ groupsData.length }})</el-radio-button>
            <el-radio-button label="GROUP">仅集团 ({{ groupOnlyCount }})</el-radio-button>
            <el-radio-button label="SINGLE">独立客户 ({{ singleOnlyCount }})</el-radio-button>
          </el-radio-group>
        </div>
        <el-alert
          v-if="groupsError"
          type="error"
          :title="groupsError"
          show-icon
          :closable="false"
          style="margin-bottom: 12px"
        />
        <template v-if="groupTotals">
          <FilterBasisNote prefix="全账本" :basis="groupTotals.filterBasis" />
          <QuotaSubtotals label="集团与客户对账" :rows="groupBuckets" />
        </template>
        <el-table
          ref="groupsTableRef"
          :data="filteredGroupsData"
          row-key="groupId"
          v-loading="groupsLoading"
          stripe
          @row-click="onGroupRowClick"
        >
          <template #empty>{{ groupsLoading || groupsError ? '' : '暂无集团或客户额度数据' }}</template>
          <el-table-column type="expand">
            <template #default="{ row }">
              <div v-if="row.members && row.members.length" class="member-expand-box">
                <div class="member-expand-tip">
                  <span>{{ row.groupName }} 下属成员客户（点击“下钻”查看额度树与用信流水）</span>
                </div>
                <QuotaSubtotals label="集团本级" :rows="[{ label: '本级贡献', summary: row.parentSummary }]" />
                <el-table :data="row.members" row-key="customerId" size="small" border>
                  <el-table-column type="expand">
                    <template #default="{ row: m }">
                      <div v-if="m.products && m.products.length" class="product-expand-box">
                        <el-table :data="m.products" size="small" border>
                          <el-table-column prop="quotaId" label="额度ID" width="80" />
                          <el-table-column prop="quotaLevel" label="层级" width="86">
                            <template #default="{ row: p }"><QuotaTreeBadge kind="level" :label="p.quotaLevel" /></template>
                          </el-table-column>
                          <el-table-column prop="quotaType" label="产品/额度类型" min-width="140" />
                          <el-table-column label="总额度" width="125" align="right">
                            <template #default="{ row: p }"><span class="num">¥{{ fmt(p.totalQuota) }}</span></template>
                          </el-table-column>
                          <el-table-column label="已用额度" width="125" align="right">
                            <template #default="{ row: p }"><span class="num">¥{{ fmt(p.usedQuota) }}</span></template>
                          </el-table-column>
                          <el-table-column label="冻结占用" width="125" align="right">
                            <template #default="{ row: p }">¥{{ fmt(p.frozenQuota) }}</template>
                          </el-table-column>
                          <el-table-column label="可用额度" width="125" align="right">
                            <template #default="{ row: p }">¥{{ fmt(p.availableQuota) }}</template>
                          </el-table-column>
                          <el-table-column label="汇总口径" width="146">
                            <template #default="{ row: p }">{{ contributionLabel(p) }}</template>
                          </el-table-column>
                          <el-table-column label="占用率" width="90" align="right">
                            <template #default="{ row: p }"><span class="num" :class="{ 'over-limit': p.overLimit }">{{ fmtRate(p.usageRate) }}</span></template>
                          </el-table-column>
                        </el-table>
                      </div>
                      <span v-else class="muted" style="font-size: 12px">该成员暂无产品额度明细</span>
                    </template>
                  </el-table-column>
                  <el-table-column prop="customerId" label="成员编号" width="130" />
                  <el-table-column prop="customerName" label="成员名称" min-width="160">
                    <template #default="{ row: m }">
                      {{ m.customerName }}
                      <div v-if="m.contributionNote">{{ m.contributionNote }}</div>
                    </template>
                  </el-table-column>
                  <el-table-column prop="relationshipType" label="关系类型" width="110">
                    <template #default="{ row: m }">{{ m.relationshipType || '—' }}</template>
                  </el-table-column>
                  <el-table-column label="持股比例" width="95" align="right">
                    <template #default="{ row: m }">{{ m.controlRatio != null ? m.controlRatio + '%' : '—' }}</template>
                  </el-table-column>
                  <el-table-column label="总额度" width="130" align="right">
                    <template #default="{ row: m }"><span class="num">¥{{ fmt(m.totalQuota) }}</span></template>
                  </el-table-column>
                  <el-table-column label="已用额度" width="130" align="right">
                    <template #default="{ row: m }"><span class="num">¥{{ fmt(m.usedQuota) }}</span></template>
                  </el-table-column>
                  <el-table-column label="可用额度" width="130" align="right">
                    <template #default="{ row: m }"><span class="num">¥{{ fmt(m.availableQuota) }}</span></template>
                  </el-table-column>
                  <el-table-column label="占用率" width="95" align="right">
                    <template #default="{ row: m }">
                      <span class="num" :class="{ 'over-limit': m.overLimit }">{{ fmtRate(m.usageRate) }}</span>
                    </template>
                  </el-table-column>
                  <el-table-column label="操作" width="90" align="center">
                    <template #default="{ row: m }">
                      <el-button link type="primary" size="small" @click.stop="openDrilldown(m.customerId, row)">
                        下钻
                      </el-button>
                    </template>
                  </el-table-column>
                </el-table>
              </div>
              <el-empty
                v-else
                :description="row.groupType === 'GROUP' ? '该集团暂无有效成员客户关系' : '独立客户无下属成员，可直接点击右侧“客户下钻”'"
                :image-size="48"
              />
            </template>
          </el-table-column>
          <el-table-column prop="groupId" label="编号" width="135" />
          <el-table-column prop="groupName" label="集团 / 客户名称" min-width="180">
            <template #default="{ row }">
              <span>{{ row.groupName }}</span>
              <el-tag size="small" :type="row.groupType === 'GROUP' ? 'primary' : 'info'" style="margin-left: 8px">
                {{ row.groupType === 'GROUP' ? '集团' : '独立客户' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="memberCount" label="成员数" width="80" align="center" />
          <el-table-column label="汇总总额度" width="145" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.totalQuota) }}</span></template>
          </el-table-column>
          <el-table-column label="汇总已用" width="145" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.usedQuota) }}</span></template>
          </el-table-column>
          <el-table-column label="汇总可用" width="145" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.availableQuota) }}</span></template>
          </el-table-column>
          <el-table-column label="占用率" width="100" align="right">
            <template #default="{ row }">
              <span class="num" :class="{ 'over-limit': row.overLimit }">{{ fmtRate(row.usageRate) }}</span>
              <el-tag v-if="row.overLimit" size="small" type="danger" style="margin-left: 4px">超限</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120" align="center">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click.stop="openDrilldown(row.groupId, null)">
                {{ row.groupType === 'GROUP' ? '集团下钻' : '客户下钻' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- Tab 2: 客户 / 批复 / 限额三层全景视图 -->
      <el-tab-pane label="三层全景视图" name="layers">
        <div class="kpi-strip" v-if="layersData.summary">
          <div class="kpi-box"><span>客户总数</span><b class="num">{{ layersData.summary.customerCount ?? '—' }}</b></div>
          <div class="kpi-box"><span>授信批复数</span><b class="num">{{ layersData.summary.approvalCount ?? '—' }}</b></div>
          <div class="kpi-box"><span>计入总额笔数</span><b class="num">{{ layersData.summary.topLevelQuotaCount ?? '—' }}</b></div>
          <div class="kpi-box"><span>汇总授信总额</span><b class="num">¥{{ fmt(layersData.summary.totalQuota) }}</b></div>
          <div class="kpi-box"><span>汇总可用</span><b class="num">¥{{ fmt(layersData.summary.availableQuota) }}</b></div>
          <div class="kpi-box"><span>汇总已用</span><b class="num">¥{{ fmt(layersData.summary.usedQuota) }}</b></div>
        </div>
        <div v-if="layersData.summary" style="margin-bottom: 12px">
          <FilterBasisNote :basis="layersData.summary.filterBasis" />
        </div>

        <el-radio-group v-model="layerSubTab" style="margin-bottom: 12px">
          <el-radio-button label="quotas">限额层明细</el-radio-button>
          <el-radio-button label="approvals">批复层明细</el-radio-button>
          <el-radio-button label="customers">客户层贡献</el-radio-button>
        </el-radio-group>

        <QuotaSubtotals v-if="layerSubTab !== 'approvals' && layersData.summary" label="分项贡献" :rows="layerBuckets" />
        <el-table v-if="layerSubTab === 'quotas'" show-summary :summary-method="detailFooter" :data="layersData.quotas || []" v-loading="layersLoading" stripe empty-text="暂无限额数据">
          <el-table-column prop="quotaId" label="额度ID" width="90" />
          <el-table-column prop="customerId" label="客户编号" width="130" />
          <el-table-column prop="customerName" label="客户名称" min-width="150" show-overflow-tooltip />
          <el-table-column prop="quotaLevel" label="层级" width="90">
            <template #default="{ row }"><QuotaTreeBadge kind="level" :label="row.quotaLevel" /></template>
          </el-table-column>
          <el-table-column prop="quotaType" label="额度类型" width="140" />
          <el-table-column label="汇总口径" width="146">
            <template #default="{ row }">{{ contributionLabel(row) }}</template>
          </el-table-column>
          <el-table-column v-for="col in amountColumns" :key="col.key" :prop="col.key" :label="col.label" width="160" align="right">
            <template #default="{ row }"><span class="num">{{ moneyText(row[col.key]) }}</span></template>
          </el-table-column>
          <el-table-column prop="quotaStatus" label="状态" width="115">
            <template #default="{ row }"><QuotaTreeBadge kind="status" :status="row.quotaStatus" /></template>
          </el-table-column>
          <el-table-column label="操作" width="90" align="center">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openDrilldown(row.customerId)">下钻</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-table v-else-if="layerSubTab === 'approvals'" :data="layersData.approvals || []" v-loading="layersLoading" stripe empty-text="暂无批复数据">
          <el-table-column prop="applicationId" label="批复/申请ID" width="170" />
          <el-table-column prop="customerId" label="客户编号" width="130" />
          <el-table-column prop="customerName" label="客户名称" min-width="150" show-overflow-tooltip />
          <el-table-column prop="applicationType" label="授信类型" width="130" />
          <el-table-column label="批复金额" width="140" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.applicationAmount) }}</span></template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="110" />
          <el-table-column label="操作" width="90" align="center">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openDrilldown(row.customerId)">下钻</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-table v-else show-summary :summary-method="customerFooter" :data="layersData.customers || []" v-loading="layersLoading" stripe empty-text="暂无客户数据">
          <el-table-column prop="customerId" label="客户编号" width="130" />
          <el-table-column prop="customerName" label="客户名称" min-width="170" show-overflow-tooltip />
          <el-table-column prop="customerType" label="客户类型" width="110" />
          <el-table-column prop="customerLevel" label="客户等级" width="100">
            <template #default="{ row }">{{ row.customerLevel || '—' }}</template>
          </el-table-column>
          <el-table-column prop="quotaCount" label="额度数" width="80" align="center" />
          <el-table-column v-for="col in amountColumns" :key="col.key" :prop="col.key" :label="col.label" width="160" align="right">
            <template #default="{ row }"><span class="num">{{ moneyText(row[col.key]) }}</span></template>
          </el-table-column>
          <el-table-column label="占用率" width="95" align="right">
            <template #default="{ row }"><span class="num">{{ fmtRate(row.usageRate) }}</span></template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="95" />
          <el-table-column label="操作" width="90" align="center">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openDrilldown(row.customerId)">下钻</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- Tab 3: 业务用信流水明细查询 -->
      <el-tab-pane label="业务流水明细查询" name="usage">
        <UsageQueryTab ref="usageTabRef" :active="activeTab === 'usage'" />
      </el-tab-pane>
    </el-tabs>

    <!-- 单一客户下钻抽屉 -->
    <CustomerDrilldownDrawer
      v-model="drillTarget.visible"
      :customer-id="drillTarget.customerId"
      :from-group="drillTarget.fromGroup"
      :nonce="drillTarget.nonce"
      @jump-to-usage="jumpToUsageTab"
    />
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { getLayers, getGroups } from '@/api/view'
import { getQuotaHierarchy, getCustomerQuotaHierarchy } from '@/api/quota'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'
import QuotaSubtotals from '@/components/quota/QuotaSubtotals.vue'
import { amountColumns, amountText, contributionLabel, moneyText, pageFooter } from '@/utils/ledgerView'
import FilterBasisNote from '@/components/FilterBasisNote.vue'
import QuotaHierarchyTree from '@/components/quota/QuotaHierarchyTree.vue'
import QuotaTreeBadge from '@/components/quota/QuotaTreeBadge.vue'
import CustomerDrilldownDrawer from '@/components/quota/CustomerDrilldownDrawer.vue'
import UsageQueryTab from '@/components/quota/UsageQueryTab.vue'

const activeTab = ref('hierarchy')
const layerSubTab = ref('quotas')

const groupsTableRef = ref(null)
const groupsData = ref([])
const groupTotals = ref(null)
const groupsLoading = ref(true)
const groupsError = ref('')
const groupFilterType = ref('ALL')

const hierarchyQuery = reactive({
  customerId: '',
  quotaId: null
})
const hierarchyLoading = ref(false)
const hierarchyError = ref('')
const hierarchyEmptyText = ref('')
const singleHierarchy = ref(null)
const customerTrees = ref([])

const layersData = ref({})
const layersLoading = ref(false)

const usageTabRef = ref(null)
const drillTarget = reactive({ visible: false, customerId: '', fromGroup: null, nonce: 0 })

const fmt = amountText
const fmtRate = (val) => val == null ? '—' : `${Number(val).toFixed(2)}%`
const levelLabel = (lv) => ({ GROUP: '集团', CUSTOMER: '客户', PRODUCT: '产品' }[lv] || lv || '—')

const groupOnlyCount = computed(() => groupsData.value.filter(g => g.groupType === 'GROUP').length)
const singleOnlyCount = computed(() => groupsData.value.filter(g => g.groupType !== 'GROUP').length)
const filteredGroupsData = computed(() => {
  if (groupFilterType.value === 'GROUP') return groupsData.value.filter(g => g.groupType === 'GROUP')
  if (groupFilterType.value === 'SINGLE') return groupsData.value.filter(g => g.groupType !== 'GROUP')
  return groupsData.value
})

const groupBuckets = computed(() => {
  const data = groupTotals.value
  return [
    { label: '全账本', summary: data },
    { label: groupFilterType.value === 'SINGLE' ? '集团（筛选外）' : '集团', summary: data.groupSummary },
    { label: groupFilterType.value === 'GROUP' ? '独立客户（筛选外）' : '独立客户', summary: data.singleSummary },
    { label: '多集团关联', summary: data.multiGroupSummary },
    { label: '未关联客户档案', summary: data.unlinkedSummary }
  ]
})

const layerBuckets = computed(() => {
  const data = layersData.value
  if (layerSubTab.value === 'customers') {
    return [
      { label: '客户贡献', summary: data.customerSummary },
      { label: '客户档案缺失', summary: data.missingCustomerSummary }
    ]
  }
  return Object.entries(data.levelSummaries || {}).map(([level, summary]) => ({
    label: levelLabel(level) + '层',
    summary
  }))
})

const detailFooter = ({ columns }) => pageFooter(columns, layersData.value.summary, '明细合计')
const customerFooter = ({ columns }) => pageFooter(columns, layersData.value.customerSummary, '客户合计')

const onGroupRowClick = (row) => {
  if (!row) return
  if (row.groupType === 'GROUP' && groupsTableRef.value) {
    groupsTableRef.value.toggleRowExpansion(row)
  } else {
    openDrilldown(row.groupId, null)
  }
}

let groupsRequest = 0
const loadGroups = async () => {
  const request = ++groupsRequest
  groupsLoading.value = true
  groupsError.value = ''
  try {
    const res = await getGroups({ includeDemo: true })
    if (request !== groupsRequest) return
    groupTotals.value = res.data || res
    groupsData.value = groupTotals.value?.groups || []
  } catch (e) {
    if (request !== groupsRequest) return
    groupsError.value = e?.response?.data?.message || e?.message || '集团与成员额度加载失败'
    groupTotals.value = null
    groupsData.value = []
  } finally {
    if (request === groupsRequest) groupsLoading.value = false
  }
}

const queryCustomerTree = async () => {
  const cid = (hierarchyQuery.customerId || '').trim()
  if (!cid) return
  hierarchyLoading.value = true
  hierarchyError.value = ''
  hierarchyEmptyText.value = ''
  singleHierarchy.value = null
  customerTrees.value = []
  try {
    const res = await getCustomerQuotaHierarchy(cid)
    const list = Array.isArray(res) ? res : (res?.data || [])
    customerTrees.value = Array.isArray(list) ? list : []
    if (!customerTrees.value.length) {
      hierarchyEmptyText.value = `客户 ${cid} 暂无额度树数据`
    }
  } catch (e) {
    hierarchyError.value = e?.response?.data?.message || e?.message || `查询客户 ${cid} 额度树失败`
  } finally {
    hierarchyLoading.value = false
  }
}

const querySingleQuotaHierarchy = async () => {
  if (!hierarchyQuery.quotaId) return
  hierarchyLoading.value = true
  hierarchyError.value = ''
  hierarchyEmptyText.value = ''
  customerTrees.value = []
  singleHierarchy.value = null
  try {
    const res = await getQuotaHierarchy(hierarchyQuery.quotaId)
    const payload = res?.data || res
    if (payload && payload.currentQuota) {
      singleHierarchy.value = payload
    } else {
      hierarchyEmptyText.value = `未找到额度 #${hierarchyQuery.quotaId} 的层级链`
    }
  } catch (e) {
    hierarchyError.value = e?.response?.data?.message || e?.message || `查询额度 #${hierarchyQuery.quotaId} 层级链失败`
  } finally {
    hierarchyLoading.value = false
  }
}

const loadLayers = async () => {
  layersLoading.value = true
  try {
    const res = await getLayers({ includeDemo: true })
    layersData.value = res.data || res || {}
  } catch (e) {
    layersData.value = {}
  } finally {
    layersLoading.value = false
  }
}

const openDrilldown = (customerId, fromGroup = null) => {
  if (!customerId) return
  drillTarget.customerId = customerId
  drillTarget.fromGroup = fromGroup
  drillTarget.visible = true
  drillTarget.nonce += 1
}

const jumpToUsageTab = (customerId) => {
  drillTarget.visible = false
  activeTab.value = 'usage'
  usageTabRef.value?.filterByCustomer(customerId)
}

const onTabChange = (name) => {
  if (name === 'hierarchy' && !groupsData.value.length) loadGroups()
  if (name === 'layers' && !layersData.value.summary) loadLayers()
}

const refreshActiveTab = () => {
  if (activeTab.value === 'hierarchy') loadGroups()
  else if (activeTab.value === 'layers') loadLayers()
  else usageTabRef.value?.reload()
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
.page-head__actions {
  display: flex;
  align-items: center;
  gap: 12px;
}
.page-head__title { margin: 0 0 4px; font-size: 20px; color: var(--text, #0f172a); }
.page-head__desc { margin: 0; color: var(--muted, #64748b); font-size: 13px; }
.toolbar-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 16px;
}
.hierarchy-card {
  border: 1px solid var(--border, #e2e8f0);
  border-radius: 8px;
  padding: 14px;
  margin-bottom: 16px;
  background: var(--surface, #f8fafc);
}
.hierarchy-card__head {
  display: flex;
  align-items: center;
  gap: 10px;
  font-weight: 600;
  margin-bottom: 8px;
  color: var(--text, #0f172a);
}
.ancestor-chain,
.parent-group-bar,
.drill-breadcrumb {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 10px;
}
.chain-label { font-size: 13px; color: var(--muted, #475569); }
.crumb-sep { color: var(--muted, #64748b); }
.crumb-curr { font-size: 13px; font-weight: 600; color: var(--text, #0f172a); }
.avail { color: var(--mitigation-solid, #0F766E); font-weight: 600; }
.over-limit { color: var(--danger, #dc2626); font-weight: 600; }
.num { font-variant-numeric: tabular-nums; }
.section-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  justify-content: space-between;
  align-items: center;
  margin: 14px 0 8px;
}
.section-title { margin: 14px 0 8px; font-size: 15px; color: var(--text, #1e293b); }
.section-head .section-title { margin: 0; }
.member-expand-box {
  padding: 10px 16px;
  border-inline-start: 3px solid var(--accent-emphasis);
  background: var(--bg-subtle);
}
.member-expand-tip {
  font-size: 12px;
  color: var(--muted, #64748b);
  margin-bottom: 8px;
}
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(210px, 100%), 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.kpi-box {
  background: var(--surface, #f8fafc);
  border: 1px solid var(--border, #e2e8f0);
  border-radius: 8px;
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.kpi-box span { font-size: 12px; color: var(--muted, #64748b); }
.kpi-box b { overflow-wrap: anywhere; font-size: 18px; color: var(--text, #0f172a); }
.pagination-area { margin-top: 14px; display: flex; justify-content: flex-end; }

:deep(.el-tabs--border-card > .el-tabs__header .el-tabs__item) {
  color: var(--muted);
  font-weight: 500;
  border: 0;
}
:deep(.el-tabs--border-card > .el-tabs__header .el-tabs__item.is-active) {
  background: var(--surface);
  color: var(--text);
  font-weight: 600;
  box-shadow: inset 0 -2px var(--accent-emphasis);
}
</style>
