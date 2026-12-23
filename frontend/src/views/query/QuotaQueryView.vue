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
            placeholder="输入客户编号查询额度树（如 CUST0001）"
            style="width: 280px"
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
                <span class="num">总额 ¥{{ fmt(data.totalQuota) }}</span>
                <span class="num">已用 ¥{{ fmt(data.usedQuota) }}</span>
                <span class="avail num">可用 ¥{{ fmt(data.availableQuota) }}</span>
                <el-tag size="small" :type="data.quotaStatus === 'ACTIVE' ? 'success' : 'danger'">{{ data.quotaStatus }}</el-tag>
              </div>
            </template>
          </el-tree>
        </div>

        <div v-if="customerTrees.length" class="hierarchy-card">
          <div class="hierarchy-card__head">
            <span>客户 {{ hierarchyQuery.customerId }} 名下额度树</span>
            <el-button link type="primary" size="small" @click="openDrilldown(hierarchyQuery.customerId.trim())">
              打开客户下钻
            </el-button>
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
                <span class="num">总额 ¥{{ fmt(data.totalQuota) }}</span>
                <span class="num">已用 ¥{{ fmt(data.usedQuota) }}</span>
                <span class="avail num">可用 ¥{{ fmt(data.availableQuota) }}</span>
                <el-tag size="small" :type="data.quotaStatus === 'ACTIVE' ? 'success' : 'danger'">{{ data.quotaStatus }}</el-tag>
              </div>
            </template>
          </el-tree>
        </div>
        <el-empty
          v-else-if="hierarchyEmptyText"
          :description="hierarchyEmptyText"
          :image-size="64"
          style="margin-bottom: 16px"
        />

        <div class="section-head">
          <h4 class="section-title">集团与成员额度逐层汇总</h4>
          <el-radio-group v-model="groupFilterType" size="small">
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
        <el-table
          ref="groupsTableRef"
          :data="filteredGroupsData"
          row-key="groupId"
          v-loading="groupsLoading"
          stripe
          empty-text="暂无集团或客户额度数据"
          @row-click="onGroupRowClick"
        >
          <el-table-column type="expand">
            <template #default="{ row }">
              <div v-if="row.members && row.members.length" class="member-expand-box">
                <div class="member-expand-tip">
                  <span>{{ row.groupName }} 下属成员客户（点击“下钻”查看额度树与用信流水）</span>
                </div>
                <el-table :data="row.members" row-key="customerId" size="small" border>
                  <el-table-column type="expand">
                    <template #default="{ row: m }">
                      <div v-if="m.products && m.products.length" class="product-expand-box">
                        <el-table :data="m.products" size="small" border>
                          <el-table-column prop="quotaId" label="额度ID" width="80" />
                          <el-table-column prop="quotaLevel" label="层级" width="86">
                            <template #default="{ row: p }">{{ levelLabel(p.quotaLevel) }}</template>
                          </el-table-column>
                          <el-table-column prop="quotaType" label="产品/额度类型" min-width="140" />
                          <el-table-column label="总额度" width="125" align="right">
                            <template #default="{ row: p }"><span class="num">¥{{ fmt(p.totalQuota) }}</span></template>
                          </el-table-column>
                          <el-table-column label="已用额度" width="125" align="right">
                            <template #default="{ row: p }"><span class="num">¥{{ fmt(p.usedQuota) }}</span></template>
                          </el-table-column>
                          <el-table-column label="占用率" width="90" align="right">
                            <template #default="{ row: p }"><span class="num" :class="{ 'over-limit': p.overLimit }">{{ fmtRate(p.usageRate) }}</span></template>
                          </el-table-column>
                          <el-table-column prop="dataRealm" label="数据域" width="80" align="center">
                            <template #default="{ row: p }">
                              <el-tag size="small" :type="p.isDemo ? 'warning' : 'success'">{{ p.dataRealm || 'STORY' }}</el-tag>
                            </template>
                          </el-table-column>
                        </el-table>
                      </div>
                      <span v-else class="muted" style="font-size: 12px">该成员暂无产品额度明细</span>
                    </template>
                  </el-table-column>
                  <el-table-column prop="customerId" label="成员编号" width="130" />
                  <el-table-column prop="customerName" label="成员名称" min-width="160" />
                  <el-table-column prop="relationshipType" label="关系类型" width="110">
                    <template #default="{ row: m }">{{ m.relationshipType || '-' }}</template>
                  </el-table-column>
                  <el-table-column label="持股比例" width="95" align="right">
                    <template #default="{ row: m }">{{ m.controlRatio != null ? m.controlRatio + '%' : '-' }}</template>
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
              <el-tag v-if="row.isDemo" size="small" type="warning" style="margin-left: 4px">
                演练(SIM)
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
          <div class="kpi-box"><span>客户总数</span><b class="num">{{ layersData.summary.customerCount || 0 }}</b></div>
          <div class="kpi-box"><span>授信批复数</span><b class="num">{{ layersData.summary.approvalCount || 0 }}</b></div>
          <div class="kpi-box"><span>有效额度数</span><b class="num">{{ layersData.summary.quotaCount || 0 }}</b></div>
          <div class="kpi-box"><span>汇总授信总额</span><b class="num">¥{{ fmt(layersData.summary.totalQuota) }}</b></div>
          <div class="kpi-box"><span>汇总已用</span><b class="num">¥{{ fmt(layersData.summary.usedQuota) }}</b></div>
        </div>
        <div v-if="layersData.summary" style="margin-bottom: 12px">
          <FilterBasisNote :basis="layersData.filterBasis || layersData.summary.filterBasis || null" />
        </div>

        <el-radio-group v-model="layerSubTab" style="margin-bottom: 12px">
          <el-radio-button label="quotas">限额层明细</el-radio-button>
          <el-radio-button label="approvals">批复层明细</el-radio-button>
          <el-radio-button label="customers">客户层明细</el-radio-button>
        </el-radio-group>

        <el-table v-if="layerSubTab === 'quotas'" :data="layersData.quotas || []" v-loading="layersLoading" stripe empty-text="暂无限额数据">
          <el-table-column prop="quotaId" label="额度ID" width="90" />
          <el-table-column prop="customerId" label="客户编号" width="130" />
          <el-table-column prop="customerName" label="客户名称" min-width="150" show-overflow-tooltip />
          <el-table-column prop="quotaLevel" label="层级" width="90">
            <template #default="{ row }">{{ levelLabel(row.quotaLevel) }}</template>
          </el-table-column>
          <el-table-column prop="quotaType" label="额度类型" width="140" />
          <el-table-column label="总额度" width="135" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.totalQuota) }}</span></template>
          </el-table-column>
          <el-table-column label="可用额度" width="135" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.availableQuota) }}</span></template>
          </el-table-column>
          <el-table-column prop="dataRealm" label="数据域" width="85" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="row.isDemo ? 'warning' : 'success'">{{ row.dataRealm || 'STORY' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="quotaStatus" label="状态" width="95" />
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

        <el-table v-else :data="layersData.customers || []" v-loading="layersLoading" stripe empty-text="暂无客户数据">
          <el-table-column prop="customerId" label="客户编号" width="130" />
          <el-table-column prop="customerName" label="客户名称" min-width="170" show-overflow-tooltip />
          <el-table-column prop="customerType" label="客户类型" width="110" />
          <el-table-column prop="customerLevel" label="客户等级" width="100">
            <template #default="{ row }">{{ row.customerLevel || '-' }}</template>
          </el-table-column>
          <el-table-column prop="quotaCount" label="额度数" width="80" align="center" />
          <el-table-column label="授信总额" width="135" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.totalQuota) }}</span></template>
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
            <DemoOnlyBadge label="仅用于演示" title="导出当前筛选流水用于演示核对" style="margin-left: 8px" />
          </el-form-item>
        </el-form>

        <el-table :data="usageList" v-loading="usageLoading" stripe empty-text="暂无符合条件的用信流水">
          <el-table-column prop="detailId" label="流水ID" width="90" />
          <el-table-column prop="quotaId" label="额度ID" width="90" />
          <el-table-column prop="customerId" label="客户编号" width="120" />
          <el-table-column prop="transactionType" label="交易类型" width="140" />
          <el-table-column label="交易金额" width="130" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.transactionAmount) }}</span></template>
          </el-table-column>
          <el-table-column label="交易后余额" width="135" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.afterBalance) }}</span></template>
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
    <el-drawer v-model="drillVisible" title="客户授信全景下钻" size="720px">
      <div v-loading="drillLoading" style="min-height: 160px">
        <el-alert
          v-if="drillError"
          type="error"
          :title="drillError"
          show-icon
          :closable="false"
          style="margin-bottom: 12px"
        >
          <template #default>
            <el-button link type="primary" size="small" @click="openDrilldown(drillCustomerId, drillFromGroup)">重试</el-button>
          </template>
        </el-alert>

        <template v-else-if="drillData">
          <!-- 返回/面包屑导航 -->
          <div class="drill-breadcrumb" v-if="drillFromGroup || (drillData.parentGroups && drillData.parentGroups.length)">
            <span class="chain-label">路径：</span>
            <el-button
              v-if="drillFromGroup"
              link
              type="primary"
              size="small"
              @click="openDrilldown(drillFromGroup.groupId, null)"
            >
              ← 返回 {{ drillFromGroup.groupName || drillFromGroup.groupId }}
            </el-button>
            <span v-if="drillFromGroup" class="crumb-sep">/</span>
            <span class="crumb-curr">{{ drillProfile.customerName }} ({{ drillProfile.customerId }})</span>
          </div>

          <el-descriptions :column="2" border size="small" style="margin-bottom: 14px">
            <el-descriptions-item label="客户编号">{{ drillProfile.customerId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="客户名称">{{ drillProfile.customerName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="客户类型">{{ drillProfile.customerType || '-' }}</el-descriptions-item>
            <el-descriptions-item label="客户等级">{{ drillProfile.customerLevel || '-' }}</el-descriptions-item>
            <el-descriptions-item label="所属行业" :span="2">{{ drillProfile.industryType || '-' }}</el-descriptions-item>
          </el-descriptions>

          <!-- 所属集团 -->
          <div v-if="drillData.parentGroups && drillData.parentGroups.length" class="parent-group-bar">
            <span class="chain-label">所属集团：</span>
            <el-tag
              v-for="pg in drillData.parentGroups"
              :key="pg.groupId"
              size="small"
              style="margin-right: 6px; cursor: pointer"
              @click="openDrilldown(pg.groupId, null)"
            >
              {{ pg.groupName || pg.groupId }}
              <template v-if="pg.relationshipType"> · {{ pg.relationshipType }}</template>
              <template v-if="pg.controlRatio != null"> ({{ pg.controlRatio }}%)</template>
            </el-tag>
          </div>

          <!-- 批复列表 -->
          <h4 class="section-title">授信批复 ({{ (drillData.approvals || []).length }})</h4>
          <el-table :data="drillData.approvals || []" size="small" border empty-text="该客户暂无批复记录" style="margin-bottom: 16px">
            <el-table-column prop="applicationId" label="批复/申请编号" min-width="140" show-overflow-tooltip />
            <el-table-column prop="applicationType" label="类型" width="105" />
            <el-table-column label="批复金额" width="120" align="right">
              <template #default="{ row }"><span class="num">¥{{ fmt(row.applicationAmount) }}</span></template>
            </el-table-column>
            <el-table-column prop="approveResult" label="审批结论" width="90" />
            <el-table-column prop="status" label="状态" width="90" />
          </el-table>

          <!-- 额度树 -->
          <h4 class="section-title">名下额度层级树 ({{ drillQuotaCount }})</h4>
          <el-table
            :data="drillQuotaTree"
            row-key="quotaId"
            :tree-props="{ children: 'children' }"
            default-expand-all
            size="small"
            border
            empty-text="该客户暂无关联额度记录"
            style="margin-bottom: 16px"
          >
            <el-table-column prop="quotaId" label="ID" width="80" />
            <el-table-column prop="quotaLevel" label="层级" width="75">
              <template #default="{ row }">{{ levelLabel(row.quotaLevel) }}</template>
            </el-table-column>
            <el-table-column prop="quotaType" label="产品/类型" min-width="125" show-overflow-tooltip />
            <el-table-column label="总额度" width="110" align="right">
              <template #default="{ row }"><span class="num">¥{{ fmt(row.totalQuota) }}</span></template>
            </el-table-column>
            <el-table-column label="已用" width="105" align="right">
              <template #default="{ row }"><span class="num">¥{{ fmt(row.usedQuota) }}</span></template>
            </el-table-column>
            <el-table-column label="可用" width="105" align="right">
              <template #default="{ row }"><span class="num avail">¥{{ fmt(row.availableQuota) }}</span></template>
            </el-table-column>
            <el-table-column label="占用率" width="75" align="right">
              <template #default="{ row }">
                <span class="num" :class="{ 'over-limit': row.overLimit }">{{ fmtRate(row.usageRate) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="quotaStatus" label="状态" width="80" />
          </el-table>

          <!-- 近期用信流水 -->
          <div class="section-head">
            <h4 class="section-title">近期用信流水 ({{ drillUsages.length }})</h4>
            <el-button link type="primary" size="small" @click="jumpToUsageTab(drillProfile.customerId)">
              在流水中筛选全部 →
            </el-button>
          </div>
          <el-table :data="drillUsages" size="small" border empty-text="该客户暂无近期用信流水">
            <el-table-column prop="transactionType" label="类型" width="115" />
            <el-table-column label="金额" width="110" align="right">
              <template #default="{ row }"><span class="num">¥{{ fmt(row.transactionAmount) }}</span></template>
            </el-table-column>
            <el-table-column prop="businessRefNo" label="业务参考号" min-width="140" show-overflow-tooltip />
            <el-table-column prop="businessSystem" label="来源系统" width="100" />
            <el-table-column label="交易时间" width="150">
              <template #default="{ row }">{{ formatDateTime(row.transactionTime) }}</template>
            </el-table-column>
          </el-table>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { getLayers, getGroups, getUsageDetails, getCustomerDrilldown } from '@/api/view'
import { getQuotaHierarchy, getCustomerQuotaHierarchy } from '@/api/quota'
import { exportCsv, formatDateTime } from '@/utils/export'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'
import FilterBasisNote from '@/components/FilterBasisNote.vue'

const activeTab = ref('hierarchy')
const layerSubTab = ref('quotas')
const showDemoData = ref(true)

const groupsTableRef = ref(null)
const groupsData = ref([])
const groupsLoading = ref(false)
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
const drillError = ref('')
const drillCustomerId = ref('')
const drillFromGroup = ref(null)
const drillData = ref(null)

const fmt = (val) => Number(val || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const fmtRate = (val) => val == null ? '-' : `${Number(val).toFixed(2)}%`
const levelLabel = (lv) => ({ GROUP: '集团', CUSTOMER: '客户', PRODUCT: '产品' }[lv] || lv || '-')

const groupOnlyCount = computed(() => groupsData.value.filter(g => g.groupType === 'GROUP').length)
const singleOnlyCount = computed(() => groupsData.value.filter(g => g.groupType !== 'GROUP').length)
const filteredGroupsData = computed(() => {
  if (groupFilterType.value === 'GROUP') return groupsData.value.filter(g => g.groupType === 'GROUP')
  if (groupFilterType.value === 'SINGLE') return groupsData.value.filter(g => g.groupType !== 'GROUP')
  return groupsData.value
})

const drillProfile = computed(() => {
  const d = drillData.value || {}
  const nested = d.customer || {}
  return {
    customerId: d.customerId || nested.customerId || drillCustomerId.value,
    customerName: d.customerName || nested.customerName || '-',
    customerType: d.customerType || nested.customerType || '-',
    customerLevel: d.customerLevel || nested.customerLevel || '-',
    industryType: d.industryType || nested.industryType || '-'
  }
})

const drillQuotaTree = computed(() => {
  const d = drillData.value || {}
  return d.quotaTree || d.quotas || []
})

const countTreeNodes = (nodes) => {
  if (!Array.isArray(nodes)) return 0
  return nodes.reduce((sum, n) => sum + 1 + countTreeNodes(n.children), 0)
}
const drillQuotaCount = computed(() => countTreeNodes(drillQuotaTree.value))

const drillUsages = computed(() => {
  const d = drillData.value || {}
  return d.usages || d.usageDetails || []
})

const onGroupRowClick = (row) => {
  if (!row) return
  if (row.groupType === 'GROUP' && groupsTableRef.value) {
    groupsTableRef.value.toggleRowExpansion(row)
  } else {
    openDrilldown(row.groupId, null)
  }
}

const loadGroups = async () => {
  groupsLoading.value = true
  groupsError.value = ''
  try {
    const res = await getGroups({ includeDemo: true })
    groupsData.value = (res.data && res.data.groups) || res.groups || []
  } catch (e) {
    groupsError.value = e?.response?.data?.message || e?.message || '集团与成员额度加载失败'
    groupsData.value = []
  } finally {
    groupsLoading.value = false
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
    usageList.value = []
    usagePage.total = 0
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

const openDrilldown = async (customerId, fromGroup = null) => {
  if (!customerId) return
  drillCustomerId.value = customerId
  drillFromGroup.value = fromGroup
  drillVisible.value = true
  drillLoading.value = true
  drillError.value = ''
  drillData.value = null
  try {
    const res = await getCustomerDrilldown(customerId, { includeDemo: true })
    drillData.value = res.data || res
  } catch (e) {
    drillError.value = e?.response?.data?.message || e?.message || `加载客户 ${customerId} 下钻数据失败`
  } finally {
    drillLoading.value = false
  }
}

const jumpToUsageTab = (customerId) => {
  drillVisible.value = false
  usageFilter.customerId = customerId || ''
  usageFilter.quotaId = null
  activeTab.value = 'usage'
  searchUsage()
}

const onDemoToggle = () => {
  if (activeTab.value === 'hierarchy') loadGroups()
  else if (activeTab.value === 'layers') loadLayers()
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
.tree-node {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
}
.tree-node .muted { color: var(--muted, #64748b); }
.tree-node .avail,
.avail { color: var(--mitigation, #059669); font-weight: 600; }
.over-limit { color: var(--danger, #dc2626); font-weight: 600; }
.num { font-variant-numeric: tabular-nums; }
.section-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin: 14px 0 8px;
}
.section-title { margin: 14px 0 8px; font-size: 15px; color: var(--text, #1e293b); }
.section-head .section-title { margin: 0; }
.member-expand-box {
  padding: 8px 20px 12px;
}
.member-expand-tip {
  font-size: 12px;
  color: var(--muted, #64748b);
  margin-bottom: 8px;
}
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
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
.kpi-box b { font-size: 18px; color: var(--text, #0f172a); }
.pagination-area { margin-top: 14px; display: flex; justify-content: flex-end; }
</style>
