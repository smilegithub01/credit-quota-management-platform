<template>
  <div class="quota-list-container">
    <div class="page-head">
      <div>
        <div class="page-head__title-row">
          <h2 class="page-head__title">额度管理</h2>
          <span class="caliber-badge caliber-badge--story">
            <span class="caliber-badge__dot" />
            统一账本口径 · 全部记录
          </span>
        </div>
        <p class="page-head__desc">核定、占用与释放全行授信额度，与工作台、多维查询、预警及生命周期同口径可对账</p>
      </div>
      <div class="page-head__actions">
        <span style="display:inline-flex;align-items:center;gap:6px">
          <el-dropdown trigger="click" @command="handleFxRecalculate">
            <el-button :loading="recalculatingFx">
              <el-icon><Refresh /></el-icon>按最新牌价重算<el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="APPROVAL">按批复</el-dropdown-item>
                <el-dropdown-item command="CUSTOMER">按客户</el-dropdown-item>
                <el-dropdown-item command="GROUP">按集团</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <DemoOnlyBadge label="仅用于演示" title="牌价重算为演示触发入口，不替代日终批量任务" />
        </span>
        <span style="display:inline-flex;align-items:center;gap:6px">
          <el-button @click="handleExport"><el-icon><Download /></el-icon>导出</el-button>
          <DemoOnlyBadge label="仅用于演示" title="导出当前页展示记录用于演示核对" />
        </span>
        <span v-if="canMutateQuota" style="display:inline-flex;align-items:center;gap:6px">
          <el-button type="primary" @click="handleCreate"><el-icon><Plus /></el-icon>新建额度</el-button>
          <DemoOnlyBadge label="仅用于演示" title="授信设立归属信贷审批系统，本入口仅用于演示" />
        </span>
      </div>
    </div>
    <div class="search-area">
      <el-form :model="searchForm" inline label-width="80px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item :label="$t('message.quota.customer')">
              <el-input
                v-model="searchForm.customerId"
                :placeholder="$t('message.common.pleaseInput') + '客户编号'"
                clearable
                @keyup.enter="handleSearch"
              />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item :label="$t('message.quota.quotaType')">
              <el-select v-model="searchForm.quotaType" :placeholder="$t('message.common.pleaseSelect')" clearable style="width: 100%">
                <el-option v-for="item in quotaTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item :label="$t('message.quota.quotaStatus')">
              <el-select v-model="searchForm.quotaStatus" :placeholder="$t('message.common.pleaseSelect')" clearable style="width: 100%">
                <el-option v-for="item in quotaStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item>
              <el-button type="primary" @click="handleSearch">{{ $t('message.common.search') }}</el-button>
              <el-button @click="handleReset">{{ $t('message.common.reset') }}</el-button>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
    </div>

    <div class="table-area">
      <div class="table-caliber-bar">
        <FilterBasisNote :basis="serverFilterBasis" />
        <span class="table-caliber-hint">注：底部「本页合计」仅为当前分页可见行小计，全量总额请以工作台服务端汇总为准</span>
      </div>
      <el-table :data="quotaList" v-loading="loading" stripe show-summary :summary-method="getSummary" empty-text="暂无数据" style="width: 100%">
        <el-table-column prop="quotaId" label="额度ID" width="76"><template #default="{ row }"><span class="mono-num">{{ row.quotaId }}</span></template></el-table-column>
        <el-table-column prop="customerId" :label="$t('message.quota.customer')" min-width="126" show-overflow-tooltip><template #default="{ row }"><span class="mono-num">{{ row.customerId }}</span></template></el-table-column>
        <el-table-column prop="quotaType" :label="$t('message.quota.quotaType')" min-width="112" show-overflow-tooltip>
          <template #default="{ row }">{{ getQuotaTypeLabel(row.quotaType) }}</template>
        </el-table-column>
        <el-table-column label="循环属性" width="84" align="center">
          <template #default="{ row }">
            <span v-if="formatRevolving(row) === '—'" class="muted">—</span>
            <el-tag v-else size="small" :type="formatRevolving(row) === '循环' ? 'success' : 'info'" effect="plain">
              {{ formatRevolving(row) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="totalQuota" :label="$t('message.quota.totalQuota')" width="122" align="right">
          <template #default="{ row }"><span class="tabular">¥{{ formatCurrency(row.totalQuota) }}</span></template>
        </el-table-column>
        <el-table-column prop="usedQuota" :label="$t('message.quota.usedQuota')" width="122" align="right">
          <template #default="{ row }"><span class="tabular">¥{{ formatCurrency(row.usedQuota) }}</span></template>
        </el-table-column>
        <el-table-column prop="frozenQuota" :label="$t('message.quota.frozenQuota')" width="118" align="right">
          <template #default="{ row }"><span class="tabular">¥{{ formatCurrency(row.frozenQuota) }}</span></template>
        </el-table-column>
        <el-table-column prop="availableQuota" :label="$t('message.quota.availableQuota')" width="122" align="right">
          <template #header>
            <span title="可用 = max(0, 限额 − 占用 − 冻结占用)">{{ $t('message.quota.availableQuota') }}</span>
          </template>
          <template #default="{ row }"><span class="tabular">¥{{ formatCurrency(getRowAvailable(row)) }}</span></template>
        </el-table-column>
        <el-table-column label="额度构成" min-width="208">
          <template #default="{ row }">
            <QuotaCompositeBar
              :total-quota="row.totalQuota"
              :nominal-limit="row.nominalLimit ?? row.exposureLimitAmt ?? row.totalQuota"
              :used-quota="row.usedQuota"
              :exposure-used="row.exposureUsed ?? row.exposureOccupied ?? row.usedQuota"
              :mitigant-deducted="row.mitigantDeducted"
              :frozen-quota="row.frozenQuota"
              :available-quota="row.availableExposure ?? row.availableQuota"
              compact
            />
          </template>
        </el-table-column>
        <el-table-column label="三时间轴" min-width="156">
          <template #default="{ row }">
            <div class="timeline-tags num">
              <span class="timeline-tag">提 {{ formatTimelineDate(row.drawdownDeadline || row.withdrawalDeadline) }}</span>
              <span class="timeline-tag">到 {{ formatTimelineDate(row.latestLoanMaturity || row.maxMaturityDate) }}</span>
              <span class="timeline-tag">结 {{ formatTimelineDate(row.latestSettlementDate || row.finalSettlementDate || row.expireDate) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="quotaStatus" :label="$t('message.quota.quotaStatus')" min-width="112">
          <template #default="{ row }">
            <div class="status-stack">
              <span class="status-tag" :class="'status-' + getStatusTagType(row.quotaStatus)">{{ getStatusLabel(row.quotaStatus) }}</span>
              <div v-if="getLockBuckets(row).length" class="lock-bucket-list">
                <el-tag
                  v-for="bucket in getLockBuckets(row)"
                  :key="bucket"
                  size="small"
                  :type="getLockBucketTagType(bucket)"
                  effect="light"
                  class="lock-bucket-tag"
                  :title="bucket"
                >
                  {{ getLockBucketLabel(bucket) }}
                </el-tag>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column :label="$t('message.common.operate')" width="168" fixed="right">
          <template #default="{ row }">
            <div class="action-cell">
              <el-button link type="primary" size="small" @click="handleView(row)">{{ $t('message.common.view') }}</el-button>
              <el-button v-if="canMutateQuota" link type="primary" size="small" @click="handleEdit(row)">{{ $t('message.common.edit') }}</el-button>
              <el-dropdown @command="(cmd) => handleOperate(row, cmd)">
                <el-button link type="primary" size="small">
                  更多<el-icon><ArrowDown /></el-icon>
                </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="hierarchy">查看层级树</el-dropdown-item>
                  <el-dropdown-item v-if="canMutateQuota && row.quotaLevel === 'GROUP'" command="distribute">集团额度分配</el-dropdown-item>
                  <el-dropdown-item v-if="canMutateQuota" command="adjust">{{ $t('message.quota.quotaAdjustment') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canMutateQuota" command="occupy">{{ $t('message.quota.occupy') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canMutateQuota" command="release">{{ $t('message.quota.release') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canMutateQuota" command="freeze">{{ $t('message.quota.freeze') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canMutateQuota" command="unfreeze">{{ $t('message.quota.unfreeze') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canMutateQuota" command="enable">{{ $t('message.quota.enable') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canMutateQuota" command="disable">{{ $t('message.quota.disable') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canMutateQuota" command="delete" divided>{{ $t('message.common.delete') }}</el-dropdown-item>
                </el-dropdown-menu>
              </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-area">
        <el-pagination
          v-model:current-page="pagination.currentPage"
          v-model:page-size="pagination.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="pagination.total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
        />
      </div>
    </div>

    <!-- 新建 / 编辑额度 -->
    <QuotaFormDialog
      ref="formDialogRef"
      :visible="formVisible"
      :mode="formMode"
      :form="quotaForm"
      :rules="quotaRules"
      :quota-level-options="quotaLevelOptions"
      :quota-status-options="quotaStatusOptions"
      :quota-type-options="quotaTypeOptions"
      :group-options="groupOptions"
      :saving="saving"
      @update:visible="formVisible = $event"
      @save="handleSave"
    />

    <!-- 额度操作 -->
    <QuotaOperationDialog
      v-model="operationVisible"
      :operation="operationType"
      :row="operationRow"
      @success="getQuotaListData"
    />

    <!-- 额度层级树弹窗 -->
    <el-dialog v-model="hierarchyVisible" title="多层额度管控层级树" width="660px" destroy-on-close>
      <div v-if="hierarchyData">
        <div style="margin-bottom: 10px; display: flex; gap: 10px; align-items: center">
          <el-tag :type="hierarchyData.allocationMode === 'PRE_ALLOCATED' ? 'warning' : 'success'">
            {{ hierarchyData.allocationMode === 'PRE_ALLOCATED' ? '预分配模式' : '共享上限模式' }}
          </el-tag>
          <span class="hierarchy-summary tabular">直接子额度合计: ¥{{ formatCurrency(hierarchyData.totalChildQuota) }}（有效 {{ hierarchyData.activeChildCount }} 笔）</span>
        </div>
        <QuotaHierarchyTree v-if="hierarchyData.tree" :data="[hierarchyData.tree]" show-customer compact />
      </div>
    </el-dialog>

    <!-- 额度详情 -->
    <QuotaDetailDrawer
      :visible="detailVisible"
      :row="detailRow"
      :get-type-label="getQuotaTypeLabel"
      :get-level-label="getQuotaLevelLabel"
      :get-status-label="getStatusLabel"
      :get-lock-bucket-label="getLockBucketLabel"
      :get-lock-bucket-tag-type="getLockBucketTagType"
      @update:visible="detailVisible = $event"
    />
  </div>
</template>

<script>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getQuotaList,
  createQuota,
  updateQuota,
  deleteQuota,
  getQuotaHierarchy,
  recalculateFxQuotas
} from '@/api/quota'
import { getActiveProductQuotas } from '@/api/productQuota'
import { exportCsv, formatDateTime } from '@/utils/export'
import { getGroupOptions, validateGroupQuota } from '@/api/customer'
import QuotaCompositeBar from '@/components/QuotaCompositeBar.vue'
import QuotaHierarchyTree from '@/components/quota/QuotaHierarchyTree.vue'
import QuotaDetailDrawer from '@/components/quota/QuotaDetailDrawer.vue'
import QuotaFormDialog from '@/components/quota/QuotaFormDialog.vue'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'
import FilterBasisNote from '@/components/FilterBasisNote.vue'
import { canMutateQuota } from '@/utils/roleView'
import { emptyQuotaForm, OPERATION_META, FX_DIMENSION_LABELS, LOCK_BUCKET_META } from '@/views/quota/quotaMeta'
import QuotaOperationDialog from '@/components/quota/QuotaOperationDialog.vue'

export default {
  name: 'QuotaList',
  components: { QuotaCompositeBar, DemoOnlyBadge, FilterBasisNote, QuotaHierarchyTree, QuotaDetailDrawer, QuotaFormDialog, QuotaOperationDialog },
  setup() {
    const searchForm = reactive({
      customerId: '',
      quotaType: '',
      quotaStatus: ''
    })

    const quotaList = ref([])
    const serverFilterBasis = ref(null)
    const loading = ref(false)
    const saving = ref(false)
    const recalculatingFx = ref(false)

    const pagination = reactive({
      currentPage: 1,
      pageSize: 10,
      total: 0
    })

    const detailVisible = ref(false)
    const detailRow = ref(null)
    const hierarchyVisible = ref(false)
    const hierarchyData = ref(null)

    const quotaTypeOptions = ref([
      { value: 'CREDIT_LINE', label: '综合授信' },
      { value: 'TRADE_FINANCE', label: '贸易融资' },
      { value: 'WORKING_CAPITAL', label: '流动资金贷款' },
      { value: 'GUARANTEE_QUOTA', label: '担保额度' },
      { value: 'FIXED_ASSET_LOAN', label: '固定资产贷款' }
    ])

    const loadProductOptions = async () => {
      try {
        const res = await getActiveProductQuotas()
        const list = res.data || []
        if (list.length > 0) {
          quotaTypeOptions.value = list.map(p => ({ value: p.productCode, label: p.productName }))
        }
      } catch (e) {
        // 降级使用默认产品选项
      }
    }

    const quotaStatusOptions = [
      { value: 'ACTIVE', label: '激活' },
      { value: 'INACTIVE', label: '停用' },
      { value: 'FROZEN', label: '冻结' },
      { value: 'EXPIRED', label: '已过期' }
    ]

    const quotaLevelOptions = [
      { value: 'GROUP', label: '集团' },
      { value: 'CUSTOMER', label: '客户' },
      { value: 'PRODUCT', label: '产品' }
    ]

    const formVisible = ref(false)
    const formMode = ref('create')
    const formDialogRef = ref(null)
    const quotaForm = ref(emptyQuotaForm())
    const groupOptions = ref([])
    const loadGroupOptions = async () => {
      try {
        const res = await getGroupOptions({ includeDemo: true })
        groupOptions.value = (res && res.data) || []
      } catch (e) { /* 静默 */ }
    }

    const quotaRules = {
      customerId: [{ required: true, message: '请输入客户编号', trigger: 'blur' }],
      quotaType: [{ required: true, message: '请选择额度类型', trigger: 'change' }],
      totalQuota: [{ required: true, message: '请输入总额度', trigger: 'blur' }],
      quotaStatus: [{ required: true, message: '请选择额度状态', trigger: 'change' }]
    }

    const operationVisible = ref(false)
    const operationType = ref('')
    const operationRow = ref(null)

    const showDemoData = ref(true)

    const isDemoOrSimPrefix = (value) => {
      if (!value) return false
      const upper = String(value).trim().toUpperCase()
      return upper.startsWith('DEMO_') || upper.startsWith('SIM_')
    }

    const isDemoOrSimRecord = (row) => {
      if (!row) return false
      if (String(row.dataRealm || '').trim().toUpperCase() === 'SIM') return true
      return [
        row.quotaType,
        row.quotaSubtype,
        row.nodeCode,
        row.productCode,
        row.approvalNo,
        row.customerId,
        row.customerName
      ].some(isDemoOrSimPrefix)
    }

    let listReqSeq = 0
    const BACKEND_MAX_PAGE_SIZE = 200

    const getQuotaListData = async () => {
      const reqSeq = ++listReqSeq
      loading.value = true
      try {
        const baseFilter = {}
        if (searchForm.customerId) baseFilter.customerId = searchForm.customerId
        if (searchForm.quotaType) baseFilter.quotaType = searchForm.quotaType
        if (searchForm.quotaStatus) baseFilter.quotaStatus = searchForm.quotaStatus

        if (showDemoData.value) {
          const response = await getQuotaList({
            page: pagination.currentPage,
            size: pagination.pageSize,
            ...baseFilter
          })
          if (reqSeq !== listReqSeq) return
          const rawList = (response.data && response.data.list) || []
          quotaList.value = rawList
          serverFilterBasis.value = (response.data && response.data.filterBasis) || null
          pagination.total = (response.data && response.data.total) || rawList.length
        } else {
          // 后端 pageQuotas 单页上限为 200，这里按页拉全再过滤 SIM/DEMO_，避免截断丢行
          const allRows = []
          let page = 1
          let totalFromServer = 0
          do {
            const response = await getQuotaList({
              page,
              size: BACKEND_MAX_PAGE_SIZE,
              ...baseFilter
            })
            if (reqSeq !== listReqSeq) return
            const batch = (response.data && response.data.list) || []
            totalFromServer = Number((response.data && response.data.total) || batch.length)
            allRows.push(...batch)
            if (batch.length < BACKEND_MAX_PAGE_SIZE) break
            page += 1
          } while (allRows.length < totalFromServer && page <= 20)

          const filtered = allRows.filter(row => !isDemoOrSimRecord(row))
          pagination.total = filtered.length
          const maxPage = Math.max(1, Math.ceil(filtered.length / pagination.pageSize))
          if (pagination.currentPage > maxPage) {
            pagination.currentPage = maxPage
          }
          const start = (pagination.currentPage - 1) * pagination.pageSize
          quotaList.value = filtered.slice(start, start + pagination.pageSize)
        }
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        if (reqSeq === listReqSeq) {
          loading.value = false
        }
      }
    }

    const handleSearch = () => {
      pagination.currentPage = 1
      getQuotaListData()
    }

    const handleReset = () => {
      Object.keys(searchForm).forEach(key => {
        searchForm[key] = ''
      })
      pagination.currentPage = 1
      getQuotaListData()
    }

    const handleCreate = () => {
      formMode.value = 'create'
      quotaForm.value = emptyQuotaForm()
      loadGroupOptions()
      formVisible.value = true
    }

    const handleEdit = (row) => {
      formMode.value = 'edit'
      quotaForm.value = { ...emptyQuotaForm(), ...row }
      formVisible.value = true
    }

    const handleView = (row) => {
      detailRow.value = row
      detailVisible.value = true
    }

    const handleSave = async () => {
      if (!formDialogRef.value) return
      const valid = await formDialogRef.value.validate().catch(() => false)
      if (!valid) return
      saving.value = true
      try {
        const payload = { ...quotaForm.value }
        if (payload.quotaLevel === 'GROUP' || payload.parentQuotaId) {
          await validateGroupQuota({
            customerId: payload.customerId,
            quotaLevel: payload.quotaLevel,
            parentQuotaId: payload.parentQuotaId || null,
            requestedUsedAmt: Number(payload.usedQuota || 0)
          })
        }
        if (formMode.value === 'create') {
          payload.availableQuota = payload.totalQuota
          payload.usedQuota = 0
          payload.frozenQuota = 0
          await createQuota(payload)
          ElMessage.success('创建成功')
        } else {
          const used = Number(payload.usedQuota || 0)
          const frozen = Number(payload.frozenQuota || 0)
          payload.availableQuota = Number(payload.totalQuota || 0) - used - frozen
          await updateQuota(payload.quotaId, payload)
          ElMessage.success('更新成功')
        }
        formVisible.value = false
        getQuotaListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        saving.value = false
      }
    }

    const handleViewHierarchy = async (row) => {
      try {
        const res = await getQuotaHierarchy(row.quotaId)
        hierarchyData.value = res.data || null
        hierarchyVisible.value = true
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      }
    }

    const handleOperate = (row, operation) => {
      if (operation === 'delete') {
        handleDelete(row)
        return
      }
      if (operation === 'hierarchy') {
        handleViewHierarchy(row)
        return
      }
      if (!OPERATION_META[operation]) return
      operationType.value = operation
      operationRow.value = row
      operationVisible.value = true
    }

    const handleDelete = async (row) => {
      try {
        await ElMessageBox.confirm(`确定要删除额度 ${row.quotaId}（${row.customerId}）吗？`, '删除确认', {
          confirmButtonText: '确定',
          cancelButtonText: '取消',
          type: 'warning'
        })
      } catch (error) {
        return
      }
      try {
        await deleteQuota(row.quotaId)
        ElMessage.success('删除成功')
        getQuotaListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      }
    }

    const handleExport = () => {
      const ok = exportCsv(
        '额度列表',
        [
          { label: '额度ID', prop: 'quotaId' },
          { label: '客户编号', prop: 'customerId' },
          { label: '额度类型', formatter: row => getQuotaTypeLabel(row.quotaType) },
          { label: '总额度', formatter: row => formatCurrency(row.totalQuota) },
          { label: '已用额度', formatter: row => formatCurrency(row.usedQuota) },
          { label: '冻结额度', formatter: row => formatCurrency(row.frozenQuota) },
          { label: '可用额度', formatter: row => formatCurrency(row.availableQuota) },
          { label: '状态', formatter: row => getStatusLabel(row.quotaStatus) },
          { label: '生效日期', formatter: row => formatDateTime(row.effectiveDate) },
          { label: '到期日期', formatter: row => formatDateTime(row.expireDate) }
        ],
        quotaList.value
      )
      if (!ok) ElMessage.warning('当前没有可导出的数据')
    }

    const handleSizeChange = (size) => {
      pagination.pageSize = size
      pagination.currentPage = 1
      getQuotaListData()
    }

    const handleCurrentChange = (page) => {
      pagination.currentPage = page
      getQuotaListData()
    }

    const getQuotaTypeLabel = (type) => {
      const option = quotaTypeOptions.value.find(item => item.value === type)
      return option ? option.label : (type || '-')
    }

    const getQuotaLevelLabel = (level) => {
      const option = quotaLevelOptions.find(item => item.value === level)
      return option ? option.label : (level || '-')
    }

    const getStatusTagType = (status) => {
      switch (status) {
        case 'ACTIVE': return 'success'
        case 'INACTIVE': return 'info'
        case 'FROZEN': return 'warning'
        case 'EXPIRED': return 'danger'
        default: return 'info'
      }
    }

    const getStatusLabel = (status) => {
      const option = quotaStatusOptions.find(item => item.value === status)
      return option ? option.label : (status || '-')
    }

    const handleFxRecalculate = async (dimension) => {
      const label = FX_DIMENSION_LABELS[dimension] || dimension
      recalculatingFx.value = true
      try {
        const res = await recalculateFxQuotas(dimension, {
          customerId: searchForm.customerId || undefined
        })
        if (res.ok) {
          ElMessage.success(`已完成「${label}」牌价重算`)
          getQuotaListData()
        } else if (!res.ready) {
          ElMessage.info(`「${label}」重算入口已就绪，后端牌价重算服务暂未上线`)
        } else {
          ElMessage.warning(res.message || `「${label}」重算暂不可用`)
        }
      } catch (e) {
        ElMessage.info(`「${label}」重算服务暂未就绪`)
      } finally {
        recalculatingFx.value = false
      }
    }

    const formatTimelineDate = (value) => {
      if (!value) return '—'
      const str = String(value)
      const matched = str.match(/^(\d{4}-\d{2}-\d{2})/)
      return matched ? matched[1] : str
    }

    const getLockBuckets = (row) => {
      if (!row) return []
      const raw = row.lockBuckets || row.lockSources || row.lockReasons || []
      if (Array.isArray(raw)) {
        return raw.map(item => String(item || '').trim()).filter(Boolean)
      }
      if (typeof raw === 'string') {
        return raw.split(/[,，;\s]+/).map(item => item.trim()).filter(Boolean)
      }
      return []
    }

    const getLockBucketLabel = (bucket) => {
      const meta = LOCK_BUCKET_META[bucket]
      return meta ? meta.label : bucket
    }

    const getLockBucketTagType = (bucket) => {
      const meta = LOCK_BUCKET_META[bucket]
      return meta ? meta.type : 'info'
    }

    const getRowAvailable = (row) => {
      if (!row) return 0
      const raw = row.availableExposure ?? row.availableQuota
      if (raw !== null && raw !== undefined && raw !== '' && Number.isFinite(Number(raw))) {
        return Number(raw)
      }
      const limit = Number(row.nominalLimit ?? row.exposureLimitAmt ?? row.totalQuota ?? 0)
      const occupied = Number(row.exposureUsed ?? row.exposureOccupied ?? row.usedQuota ?? 0)
      const frozen = Number(row.frozenQuota ?? 0)
      return Math.max(0, limit - occupied - frozen)
    }

    const formatCurrency = (value) => {
      const num = Number(value || 0)
      return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    }

    const formatRevolving = (row) => {
      if (!row) return '—'
      const raw = row.revolvingFlag ?? row.isRevolving ?? row.revolving
      if (raw === true || raw === 1 || raw === '1' || raw === 'Y' || raw === 'YES' || raw === 'REVOLVING') return '循环'
      if (raw === false || raw === 0 || raw === '0' || raw === 'N' || raw === 'NO' || raw === 'NON_REVOLVING') return '非循环'
      return '—'
    }

    const getSummary = ({ columns, data }) => {
      const sums = []
      const sumKeys = new Set(['totalQuota', 'usedQuota', 'frozenQuota', 'availableQuota'])
      columns.forEach((column, index) => {
        if (index === 0) {
          sums[index] = '本页合计'
          return
        }
        const prop = column.property
        if (sumKeys.has(prop)) {
          const valid = (data || [])
            .map(row => (prop === 'availableQuota' ? getRowAvailable(row) : row[prop]))
            .filter(v => v !== null && v !== undefined && v !== '' && Number.isFinite(Number(v)))
          if (!valid.length) {
            sums[index] = '—'
          } else {
            const total = valid.reduce((acc, v) => acc + Number(v), 0)
            sums[index] = `¥${formatCurrency(total)}`
          }
          return
        }
        if (column.label === '额度构成') {
          const validExp = (data || [])
            .map(row => row.exposureOccupied ?? row.exposureUsed)
            .filter(v => v !== null && v !== undefined && v !== '' && Number.isFinite(Number(v)))
          sums[index] = validExp.length
            ? `敞口合计 ¥${formatCurrency(validExp.reduce((acc, v) => acc + Number(v), 0))}`
            : '敞口合计 —'
          return
        }
        sums[index] = ''
      })
      return sums
    }

    onMounted(() => {
      loadProductOptions()
      getQuotaListData()
    })

    return {
      showDemoData,
      searchForm,
      canMutateQuota,
      quotaList,
      serverFilterBasis,
      loading,
      saving,
      recalculatingFx,
      pagination,
      detailVisible,
      detailRow,
      hierarchyVisible,
      hierarchyData,
      operationType,
      quotaTypeOptions,
      quotaStatusOptions,
      quotaLevelOptions,
      formVisible,
      formMode,
      quotaForm,
      groupOptions,
      formDialogRef,
      quotaRules,
      operationVisible,
      handleSearch,
      handleReset,
      handleCreate,
      handleEdit,
      handleView,
      handleSave,
      handleOperate,
      handleExport,
      handleSizeChange,
      handleCurrentChange,
      getQuotaTypeLabel,
      getQuotaLevelLabel,
      getStatusTagType,
      getStatusLabel,
      handleFxRecalculate,
      formatTimelineDate,
      getLockBuckets,
      getLockBucketLabel,
      getLockBucketTagType,
      formatRevolving,
      getSummary,
      getRowAvailable,
      formatCurrency,
      formatDateTime
    }
  }
}
</script>

<style lang="scss" scoped src="./QuotaList.scss"></style>
