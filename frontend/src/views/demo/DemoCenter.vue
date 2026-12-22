<template>
  <div class="demo-page">
    <div class="page-head">
      <div>
        <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap">
          <h1 class="page-head__title">演示数据与业务视图</h1>
          <DemoOnlyBadge label="仅用于演示" title="造数与重置工具仅用于演示演练，非生产账本操作" />
        </div>
        <p class="page-head__desc">
          按真实接口造数，逐笔查看业务流水，并分别查看客户 / 批复 / 限额三层数据。
        </p>
      </div>
      <div class="page-head__actions">
        <el-button :loading="loadingStatus" @click="loadStatus">
          <el-icon><Refresh /></el-icon>刷新概览
        </el-button>
        <el-button type="danger" plain :loading="resetting" @click="handleReset">重置演示数据</el-button>
      </div>
    </div>

    <div class="panel">
      <div class="panel__head">
        <h2 class="panel__title">数据总览</h2>
        <span class="hint">DEMO EVENTS · {{ status.demoEvents || 0 }}</span>
      </div>
      <div class="panel__body panel__body--flush">
        <div class="overview-grid">
          <div class="stat">
            <span class="stat__label">演示流水</span>
            <b class="stat__value">{{ status.demoEvents || 0 }}</b>
            <small>created_by = DEMO</small>
          </div>
          <div class="stat" v-for="item in status.byAction || []" :key="item.type">
            <span class="stat__label">{{ actionLabel(item.type) }}</span>
            <b class="stat__value">{{ item.count }}</b>
            <small>{{ item.type }}</small>
          </div>
        </div>
      </div>
    </div>

    <el-tabs v-model="activeTab" class="demo-tabs" @tab-change="onTabChange">
      <!-- ============ 造数中心 ============ -->
      <el-tab-pane name="generate">
        <template #label><span class="tab-label">造数中心</span></template>
        <div class="panel">
          <div class="panel__head">
            <h2 class="panel__title">全接口造数</h2>
            <span class="hint">勾选接口 · 走真实 HTTP · 成对执行可回滚</span>
          </div>
          <div class="panel__body">
            <el-form :model="form" label-width="96px" class="demo-form">
              <el-row :gutter="20">
                <el-col :xs="24" :sm="12" :md="8">
                  <el-form-item label="每组笔数">
                    <el-input-number v-model="form.eventCount" :min="1" :max="30" :step="1" controls-position="right" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12" :md="8">
                  <el-form-item label="回溯天数">
                    <el-input-number v-model="form.days" :min="1" :max="180" controls-position="right" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12" :md="8">
                  <el-form-item label="参与额度数">
                    <el-input-number v-model="form.quotaCount" :min="1" :max="20" controls-position="right" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12" :md="8">
                  <el-form-item label="随机种子">
                    <el-input v-model="form.seed" placeholder="留空则每次不同" clearable />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :md="16">
                  <el-form-item label="业务系统">
                    <el-checkbox-group v-model="form.businessSystems">
                      <el-checkbox v-for="sys in status.businessSystems || []" :key="sys.code" :value="sys.code">
                        {{ sys.label }}
                      </el-checkbox>
                    </el-checkbox-group>
                  </el-form-item>
                </el-col>
              </el-row>

              <div class="action-section">
                <div class="action-section__head">
                  <b>选择要造数的接口</b>
                  <span>
                    <el-button link type="primary" @click="selectAllActions">全选</el-button>
                    <el-button link @click="clearActions">清空</el-button>
                  </span>
                </div>
                <div class="action-grid">
                  <label v-for="action in status.actions || []" :key="action.code" class="action-card"
                         :class="{ 'is-checked': form.actions.includes(action.code) }">
                    <input type="checkbox" :value="action.code" v-model="form.actions" />
                    <span class="action-card__body">
                      <b>{{ action.label }}</b>
                      <code>{{ action.path }}</code>
                    </span>
                  </label>
                </div>
                <p class="action-note">
                  释放 / 撤销预占 / 解冻 / 启用会先自动造出前置流水并成对执行，净状态回到原状；重置即可整批回滚。
                </p>
              </div>

              <el-form-item>
                <span style="display:inline-flex;align-items:center;gap:6px">
                  <el-button type="primary" :loading="generating" @click="handleGenerate">
                    {{ generating ? '正在调用接口…' : '一键造数' }}
                  </el-button>
                  <DemoOnlyBadge label="仅用于演示" title="批量生成演示流水，仅用于演示验证" />
                </span>
                <span class="form-tip">每个接口按「每组笔数」执行一组</span>
              </el-form-item>
            </el-form>
          </div>
        </div>

        <div v-if="result" class="panel">
          <div class="panel__head">
            <h2 class="panel__title">本次造数结果</h2>
            <span class="hint">耗时 {{ result.elapsedMs }} ms</span>
          </div>
          <div class="panel__body">
            <el-alert :title="result.message" :type="result.success ? 'success' : 'warning'" show-icon :closable="false" />
            <div class="action-result">
              <div v-for="row in result.actionResults || []" :key="row.code" class="action-result__row">
                <span class="action-result__name">{{ row.label }}</span>
                <code>{{ row.code }}</code>
                <span class="action-result__ok">成功 {{ row.success }}</span>
                <span class="action-result__fail" :class="{ 'has-fail': row.failed > 0 }">失败 {{ row.failed }}</span>
              </div>
            </div>
            <div v-if="result.failureMessages && result.failureMessages.length" class="failures">
              <div class="failures__title">失败样例</div>
              <ul><li v-for="(msg, idx) in result.failureMessages" :key="idx">{{ msg }}</li></ul>
            </div>
          </div>
        </div>
      </el-tab-pane>

      <!-- ============ 业务明细 ============ -->
      <el-tab-pane name="details">
        <template #label><span class="tab-label">业务明细</span></template>
        <div class="panel">
          <div class="panel__head">
            <h2 class="panel__title">占用 / 释放 / 预占流水明细</h2>
            <span class="hint">共 {{ detailPage.total }} 条</span>
          </div>
          <div class="panel__body">
            <el-form :model="detailQuery" inline label-width="72px">
              <el-form-item label="关键词">
                <el-input v-model="detailQuery.keyword" placeholder="业务单号 / 客户名" clearable
                          style="width: 190px" @keyup.enter="loadDetails(1)" />
              </el-form-item>
              <el-form-item label="交易类型">
                <el-select v-model="detailQuery.transactionType" placeholder="全部" clearable style="width: 160px">
                  <el-option v-for="a in status.actions || []" :key="a.code"
                             :label="a.label + ' (' + a.code + ')'" :value="a.code" />
                </el-select>
              </el-form-item>
              <el-form-item label="业务系统">
                <el-select v-model="detailQuery.businessSystem" placeholder="全部" clearable style="width: 150px">
                  <el-option v-for="sys in status.businessSystems || []" :key="sys.code"
                             :label="sys.label" :value="sys.code" />
                </el-select>
              </el-form-item>
              <el-form-item label="额度ID">
                <el-input v-model="detailQuery.quotaId" placeholder="如 1" clearable style="width: 110px" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" @click="loadDetails(1)">查询</el-button>
                <el-button @click="resetDetailQuery">清空</el-button>
              </el-form-item>
            </el-form>
          </div>
          <div class="panel__body panel__body--flush">
            <div class="table-wrap" v-loading="loadingDetails">
              <el-table :data="detailPage.list || []" size="small" empty-text="暂无流水，先去造数中心生成">
                <el-table-column prop="detailId" label="ID" width="70" />
                <el-table-column prop="transactionTime" label="交易时间" width="150">
                  <template #default="{ row }">{{ shortTime(row.transactionTime) }}</template>
                </el-table-column>
                <el-table-column prop="transactionType" label="交易类型" width="150">
                  <template #default="{ row }">
                    <span class="type-tag">{{ actionLabel(row.transactionType) }}</span>
                  </template>
                </el-table-column>
                <el-table-column prop="businessRefNo" label="业务单号" min-width="190" show-overflow-tooltip />
                <el-table-column prop="customerName" label="客户" min-width="170" show-overflow-tooltip />
                <el-table-column prop="quotaType" label="额度类型" min-width="140" show-overflow-tooltip />
                <el-table-column prop="businessSystem" label="来源系统" width="130">
                  <template #default="{ row }">{{ systemLabel(row.businessSystem) }}</template>
                </el-table-column>
                <el-table-column prop="businessType" label="业务类型" width="120" />
                <el-table-column label="金额" width="130" align="right">
                  <template #default="{ row }">{{ money(row.transactionAmount) }}</template>
                </el-table-column>
                <el-table-column label="交易后可用" width="130" align="right">
                  <template #default="{ row }">{{ money(row.afterBalance) }}</template>
                </el-table-column>
                <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
              </el-table>
            </div>
            <div class="pager">
              <el-pagination background layout="total, sizes, prev, pager, next" :total="detailPage.total"
                             :page-size="detailPage.pageSize" :current-page="detailPage.pageNum"
                             :page-sizes="[10, 20, 50, 100]" @current-change="loadDetails"
                             @size-change="handleSizeChange" />
            </div>
          </div>
        </div>
      </el-tab-pane>

      <!-- ============ 客户维度 ============ -->
      <el-tab-pane name="customers">
        <template #label><span class="tab-label">客户维度</span></template>
        <div class="panel">
          <div class="panel__head">
            <h2 class="panel__title">客户授信全景</h2>
            <span class="hint">{{ (layers.customers || []).length }} 位客户</span>
          </div>
          <div class="panel__body panel__body--flush">
            <div class="table-wrap" v-loading="loadingLayers">
              <el-table :data="layers.customers || []" size="small" empty-text="暂无客户">
                <el-table-column prop="customerId" label="客户ID" width="110" />
                <el-table-column label="客户名称" min-width="200" show-overflow-tooltip>
                  <template #default="{ row }">
                    <el-button link type="primary" class="drill-link" @click="openDrilldown(row)">
                      {{ row.customerName }}
                    </el-button>
                  </template>
                </el-table-column>
                <el-table-column prop="customerType" label="类型" width="120" />
                <el-table-column prop="customerLevel" label="等级" width="70" />
                <el-table-column prop="industryType" label="行业" min-width="120" show-overflow-tooltip />
                <el-table-column prop="quotaCount" label="额度数" width="80" align="right" />
                <el-table-column prop="applicationCount" label="批复数" width="80" align="right" />
                <el-table-column label="总额度" width="130" align="right">
                  <template #default="{ row }">{{ money(row.totalQuota) }}</template>
                </el-table-column>
                <el-table-column label="已用" width="130" align="right">
                  <template #default="{ row }">{{ money(row.usedQuota) }}</template>
                </el-table-column>
                <el-table-column label="占用率" width="100" align="right">
                  <template #default="{ row }">
                    <span :class="['rate', { 'rate--high': row.usageRate >= 80, 'rate--over': row.overLimit }]">
                      {{ row.usageRate }}%
                    </span>
                  </template>
                </el-table-column>
                <el-table-column prop="status" label="状态" width="100" />
              </el-table>
            </div>
          </div>
        </div>
      </el-tab-pane>

      <!-- ============ 批复维度 ============ -->
      <el-tab-pane name="approvals">
        <template #label><span class="tab-label">批复维度</span></template>
        <div class="panel">
          <div class="panel__head">
            <h2 class="panel__title">授信批复明细</h2>
            <span class="hint">{{ (layers.approvals || []).length }} 笔申请</span>
          </div>
          <div class="panel__body panel__body--flush">
            <div class="table-wrap" v-loading="loadingLayers">
              <el-table :data="layers.approvals || []" size="small" empty-text="暂无批复">
                <el-table-column prop="applicationId" label="申请ID" width="140" />
                <el-table-column prop="customerName" label="客户" min-width="180" show-overflow-tooltip />
                <el-table-column prop="applicationType" label="申请类型" width="130" />
                <el-table-column label="申请金额" width="130" align="right">
                  <template #default="{ row }">{{ money(row.applicationAmount) }}</template>
                </el-table-column>
                <el-table-column prop="termMonths" label="期限(月)" width="90" align="right" />
                <el-table-column prop="guaranteeMethod" label="担保方式" min-width="140" show-overflow-tooltip />
                <el-table-column prop="approveResult" label="批复结果" width="110" />
                <el-table-column prop="status" label="状态" width="110" />
                <el-table-column prop="applicationDate" label="申请日期" width="150">
                  <template #default="{ row }">{{ shortTime(row.applicationDate) }}</template>
                </el-table-column>
              </el-table>
            </div>
          </div>
        </div>
      </el-tab-pane>

      <!-- ============ 限额分层 ============ -->
      <el-tab-pane name="quotas">
        <template #label><span class="tab-label">限额分层</span></template>
        <div class="panel">
          <div class="panel__head">
            <h2 class="panel__title">六级额度分层视图</h2>
            <span class="hint">按 GROUP / CUSTOMER / PRODUCT 分层，parentQuotaId 体现父子链路</span>
          </div>
          <div class="panel__body">
            <el-radio-group v-model="quotaLevelFilter" size="small">
              <el-radio-button value="ALL">全部 ({{ (layers.quotas || []).length }})</el-radio-button>
              <el-radio-button value="GROUP">集团级 ({{ (layers.quotaLevels?.GROUP || []).length }})</el-radio-button>
              <el-radio-button value="CUSTOMER">客户级 ({{ (layers.quotaLevels?.CUSTOMER || []).length }})</el-radio-button>
              <el-radio-button value="PRODUCT">产品级 ({{ (layers.quotaLevels?.PRODUCT || []).length }})</el-radio-button>
            </el-radio-group>
          </div>
          <div class="panel__body panel__body--flush">
            <div class="table-wrap" v-loading="loadingLayers">
              <el-table :data="filteredQuotas" size="small" empty-text="该层级暂无额度">
                <el-table-column prop="quotaId" label="额度ID" width="90" />
                <el-table-column prop="quotaLevel" label="层级" width="100">
                  <template #default="{ row }">
                    <span class="level-tag" :class="'level-' + String(row.quotaLevel).toLowerCase()">{{ row.quotaLevel }}</span>
                  </template>
                </el-table-column>
                <el-table-column prop="parentQuotaId" label="父额度ID" width="100">
                  <template #default="{ row }">{{ row.parentQuotaId || '—' }}</template>
                </el-table-column>
                <el-table-column prop="customerName" label="客户" min-width="180" show-overflow-tooltip />
                <el-table-column prop="quotaType" label="额度类型" min-width="140" show-overflow-tooltip />
                <el-table-column prop="quotaSubtype" label="子类型" width="120" />
                <el-table-column label="总额度" width="130" align="right">
                  <template #default="{ row }">{{ money(row.totalQuota) }}</template>
                </el-table-column>
                <el-table-column label="已用" width="130" align="right">
                  <template #default="{ row }">{{ money(row.usedQuota) }}</template>
                </el-table-column>
                <el-table-column label="冻结" width="120" align="right">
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
          </div>
        </div>

        <div class="panel" v-if="(layers.groupRelations || []).length">
          <div class="panel__head"><h2 class="panel__title">集团关系链路</h2></div>
          <div class="panel__body panel__body--flush">
            <div class="table-wrap">
              <el-table :data="layers.groupRelations" size="small">
                <el-table-column prop="parentCustomerName" label="集团客户" min-width="200" />
                <el-table-column prop="childCustomerName" label="成员客户" min-width="200" />
                <el-table-column prop="relationshipType" label="关系类型" width="130" />
                <el-table-column prop="controlRatio" label="控股比例" width="110" align="right">
                  <template #default="{ row }">{{ row.controlRatio }}%</template>
                </el-table-column>
                <el-table-column prop="status" label="状态" width="100" />
              </el-table>
            </div>
          </div>
        </div>
      </el-tab-pane>

      <!-- ============ 集团维度 ============ -->
      <el-tab-pane name="groups">
        <template #label><span class="tab-label">集团维度</span></template>

        <div class="panel">
          <div class="panel__head">
            <h2 class="panel__title">集团 / 单一客户分层总览</h2>
            <span class="hint">展开行查看成员客户 · GROUP / SINGLE 分层</span>
          </div>
          <div class="panel__body panel__body--flush">
            <div class="overview-grid">
              <div class="stat">
                <span class="stat__label">集团数</span>
                <b class="stat__value">{{ groupsSummary.groupCount }}</b>
                <small>groupCount</small>
              </div>
              <div class="stat">
                <span class="stat__label">覆盖客户数</span>
                <b class="stat__value">{{ groupsSummary.coveredCustomers }}</b>
                <small>集团头 + 成员 + 单一客户</small>
              </div>
              <div class="stat">
                <span class="stat__label">总授信</span>
                <b class="stat__value">{{ money(groupsSummary.totalQuota) }}</b>
                <small>groups.totalQuota 汇总</small>
              </div>
            </div>
          </div>
        </div>

        <div class="panel">
          <div class="panel__head">
            <h2 class="panel__title">集团汇总与成员</h2>
            <span class="hint">{{ groups.length }} 组</span>
          </div>
          <div class="panel__body panel__body--flush">
            <div class="table-wrap" v-loading="loadingGroups">
              <el-table :data="groups" size="small" row-key="groupId" empty-text="暂无集团数据，先去造数中心生成">
                <el-table-column type="expand">
                  <template #default="{ row }">
                    <div class="group-members">
                      <div class="group-members__head">
                        <b>{{ row.groupName }} · {{ row.groupType === 'SINGLE' ? '单一客户' : '成员客户' }}</b>
                        <span class="hint">{{ row.groupType === 'SINGLE' ? '本行即该客户额度汇总' : (row.members || []).length + ' 位' }}</span>
                      </div>
                      <div class="table-wrap">
                        <el-table :data="row.members || []" size="small"
                                  :empty-text="row.groupType === 'SINGLE' ? '单一客户组，本行即该客户额度汇总，无下级成员' : '该集团暂无成员客户'">
                          <el-table-column prop="customerName" label="客户名称" min-width="170" show-overflow-tooltip />
                          <el-table-column label="控股比例" width="100" align="right">
                            <template #default="{ row: m }">{{ m.controlRatio }}%</template>
                          </el-table-column>
                          <el-table-column prop="quotaCount" label="额度数" width="80" align="right" />
                          <el-table-column prop="approvalCount" label="批复数" width="80" align="right" />
                          <el-table-column label="总额度" width="120" align="right">
                            <template #default="{ row: m }">{{ money(m.totalQuota) }}</template>
                          </el-table-column>
                          <el-table-column label="已用" width="120" align="right">
                            <template #default="{ row: m }">{{ money(m.usedQuota) }}</template>
                          </el-table-column>
                          <el-table-column label="可用" width="120" align="right">
                            <template #default="{ row: m }">{{ money(m.availableQuota) }}</template>
                          </el-table-column>
                          <el-table-column label="占用率" width="100" align="right">
                            <template #default="{ row: m }">
                              <span :class="['rate', { 'rate--high': m.usageRate >= 80, 'rate--over': m.overLimit }]">
                                {{ m.usageRate }}%
                              </span>
                            </template>
                          </el-table-column>
                        </el-table>
                      </div>
                    </div>
                  </template>
                </el-table-column>
                <el-table-column prop="groupName" label="集团名称" min-width="200" show-overflow-tooltip />
                <el-table-column label="类型" width="100">
                  <template #default="{ row }">
                    <span class="level-tag" :class="row.groupType === 'GROUP' ? 'level-group' : 'level-customer'">
                      {{ row.groupType === 'GROUP' ? '集团' : '单一' }}
                    </span>
                  </template>
                </el-table-column>
                <el-table-column prop="memberCount" label="成员数" width="80" align="right" />
                <el-table-column label="总额度" width="130" align="right">
                  <template #default="{ row }">{{ money(row.totalQuota) }}</template>
                </el-table-column>
                <el-table-column label="已用" width="130" align="right">
                  <template #default="{ row }">{{ money(row.usedQuota) }}</template>
                </el-table-column>
                <el-table-column label="可用" width="130" align="right">
                  <template #default="{ row }">{{ money(row.availableQuota) }}</template>
                </el-table-column>
                <el-table-column label="占用率" width="100" align="right">
                  <template #default="{ row }">
                    <span :class="['rate', { 'rate--high': row.usageRate >= 80, 'rate--over': row.overLimit }]">
                      {{ row.usageRate }}%
                    </span>
                  </template>
                </el-table-column>
              </el-table>
            </div>
          </div>
        </div>
      </el-tab-pane>
      <!-- ============ 外部系统演练台 ============ -->
      <el-tab-pane name="simulator">
        <template #label><span class="tab-label">外部系统演练台</span></template>
        <ExternalSimulatorPanel />
      </el-tab-pane>
    </el-tabs>

    <!-- ============ 客户下钻抽屉 ============ -->
    <el-drawer v-model="drillDrawerVisible" :size="drillSize" direction="rtl">
      <template #header>
        <div class="drill-header">
          <b>{{ drillData ? drillData.customerName : '客户下钻' }}</b>
          <span class="hint" v-if="drillData">客户ID · {{ drillData.customerId }}</span>
        </div>
      </template>

      <div class="drill-body" v-loading="drillLoading">
        <template v-if="drillData">
          <!-- ① 客户基本信息 + 所属集团 -->
          <section class="drill-section">
            <h3 class="drill-section__title">客户基本信息</h3>
            <div class="drill-kv">
              <div class="drill-kv__item">
                <span class="drill-kv__label">客户名称</span>
                <span class="drill-kv__value">{{ drillData.customerName || '—' }}</span>
              </div>
              <div class="drill-kv__item">
                <span class="drill-kv__label">客户类型</span>
                <span class="drill-kv__value">{{ drillData.customerType || '—' }}</span>
              </div>
              <div class="drill-kv__item">
                <span class="drill-kv__label">客户等级</span>
                <span class="drill-kv__value">{{ drillData.customerLevel || '—' }}</span>
              </div>
              <div class="drill-kv__item">
                <span class="drill-kv__label">所属行业</span>
                <span class="drill-kv__value">{{ drillData.industryType || '—' }}</span>
              </div>
            </div>
            <div v-if="(drillData.parentGroups || []).length" class="group-tags">
              <span class="group-tag" v-for="g in drillData.parentGroups" :key="g.groupId">
                {{ g.groupName }} · 控股 {{ g.controlRatio }}%
              </span>
            </div>
            <p v-else class="drill-muted">无所属集团</p>
          </section>

          <!-- ② 授信批复列表 -->
          <section class="drill-section">
            <h3 class="drill-section__title">
              授信批复 <span class="hint">{{ (drillData.approvals || []).length }} 笔</span>
            </h3>
            <div class="table-wrap">
              <el-table :data="drillData.approvals || []" size="small" empty-text="暂无批复">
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
              <el-table :data="drillData.quotaTree || []" size="small" row-key="quotaId"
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
              业务流水明细 <span class="hint">{{ (drillData.usages || []).length }} 笔</span>
            </h3>
            <div class="table-wrap">
              <el-table :data="drillData.usages || []" size="small" empty-text="暂无流水">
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

        <div v-else-if="!drillLoading" class="empty-hint">
          <div>{{ drillError ? '下钻数据加载失败，请重试' : '暂无下钻数据' }}</div>
          <el-button v-if="drillError" link type="primary" style="margin-top: 8px" @click="loadDrilldown">重试</el-button>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script>
import { getDemoStatus, generateDemoData, resetDemoData } from '@/api/demo'
import { getLayers, getUsageDetails, getGroups, getCustomerDrilldown } from '@/api/view'
import { ElMessage, ElMessageBox } from 'element-plus'
import ExternalSimulatorPanel from './ExternalSimulatorPanel.vue'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'

export default {
  name: 'DemoCenter',
  components: { ExternalSimulatorPanel, DemoOnlyBadge },
  data() {
    return {
      activeTab: 'generate',
      loadingStatus: false,
      generating: false,
      resetting: false,
      loadingDetails: false,
      loadingLayers: false,
      status: { demoEvents: 0, quotas: [], businessSystems: [], actions: [], byAction: [] },
      result: null,
      form: {
        eventCount: 2,
        days: 14,
        quotaCount: 3,
        businessSystems: [],
        seed: '',
        actions: []
      },
      detailQuery: { keyword: '', transactionType: '', businessSystem: '', quotaId: '', pageNum: 1, pageSize: 20 },
      detailPage: { list: [], total: 0, pageNum: 1, pageSize: 20 },
      layers: { customers: [], approvals: [], quotas: [], quotaLevels: {}, groupRelations: [] },
      layersLoaded: false,
      quotaLevelFilter: 'ALL',
      // 集团维度
      groups: [],
      groupCount: 0,
      loadingGroups: false,
      groupsLoaded: false,
      // 客户下钻抽屉
      drillDrawerVisible: false,
      drillLoading: false,
      drillError: false,
      drillData: null,
      drillCustomerId: null,
      drillSize: '60%'
    }
  },
  computed: {
    filteredQuotas() {
      const all = this.layers.quotas || []
      if (this.quotaLevelFilter === 'ALL') return all
      return all.filter(q => String(q.quotaLevel || '').toUpperCase() === this.quotaLevelFilter)
    },
    groupsSummary() {
      const groups = this.groups || []
      let coveredCustomers = 0
      let totalQuota = 0
      groups.forEach(g => {
        // 每个客户只出现一次：集团头（仅作为 GROUP 行，groupId 即其 customerId）、成员、单一客户三者互斥
        if (g.groupType === 'SINGLE') {
          // SINGLE 组代表独立客户自身（memberCount=0、members=[]）
          coveredCustomers += 1
        } else {
          // GROUP 行 = 集团头客户 1 位 + 其 members
          coveredCustomers += (Number(g.memberCount != null ? g.memberCount : (g.members || []).length) || 0) + 1
        }
        totalQuota += Number(g.totalQuota || 0)
      })
      return {
        groupCount: this.groupCount != null ? this.groupCount : groups.length,
        coveredCustomers,
        totalQuota
      }
    }
  },
  created() {
    this.loadStatus()
    this.loadLayers()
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
      const action = (this.status.actions || []).find(a => a.code === code)
      return action ? action.label : code
    },
    systemLabel(code) {
      if (!code) return '—'
      const sys = (this.status.businessSystems || []).find(s => s.code === code)
      return sys ? sys.label : code
    },
    selectAllActions() {
      this.form.actions = (this.status.actions || []).map(a => a.code)
    },
    clearActions() {
      this.form.actions = []
    },
    onTabChange(name) {
      if (name === 'details') this.loadDetails(1)
      if ((name === 'customers' || name === 'approvals' || name === 'quotas') && !this.layersLoaded) {
        this.loadLayers()
      }
      if (name === 'groups' && !this.groupsLoaded) {
        this.loadGroups()
      }
    },
    async loadStatus() {
      this.loadingStatus = true
      try {
        const res = await getDemoStatus()
        this.status = res.data || this.status
        if (!this.form.businessSystems.length) {
          this.form.businessSystems = (this.status.businessSystems || []).map(sys => sys.code)
        }
        if (!this.form.actions.length) {
          this.form.actions = (this.status.actions || []).map(a => a.code)
        }
      } catch (e) { /* 已统一提示 */ } finally {
        this.loadingStatus = false
      }
    },
    async loadLayers() {
      this.loadingLayers = true
      try {
        const res = await getLayers()
        this.layers = res.data || this.layers
        this.layersLoaded = true
      } catch (e) { /* 已统一提示 */ } finally {
        this.loadingLayers = false
      }
    },
    async loadGroups() {
      this.loadingGroups = true
      try {
        const res = await getGroups()
        const data = res.data || {}
        this.groups = data.groups || []
        this.groupCount = data.groupCount != null ? data.groupCount : this.groups.length
        this.groupsLoaded = true
      } catch (e) { /* 已统一提示 */ } finally {
        this.loadingGroups = false
      }
    },
    openDrilldown(row) {
      this.drillCustomerId = row.customerId
      this.drillData = null
      this.drillError = false
      // 移动端全宽，桌面端约 60%
      this.drillSize = window.innerWidth <= 767 ? '100%' : '60%'
      this.drillDrawerVisible = true
      this.loadDrilldown()
    },
    async loadDrilldown() {
      if (!this.drillCustomerId) return
      this.drillLoading = true
      this.drillError = false
      try {
        const res = await getCustomerDrilldown(this.drillCustomerId)
        this.drillData = res.data || null
      } catch (e) {
        this.drillData = null
        this.drillError = true
      } finally {
        this.drillLoading = false
      }
    },
    async loadDetails(pageNum) {
      this.loadingDetails = true
      try {
        const params = {
          pageNum: pageNum || 1,
          pageSize: this.detailQuery.pageSize,
          keyword: this.detailQuery.keyword || undefined,
          transactionType: this.detailQuery.transactionType || undefined,
          businessSystem: this.detailQuery.businessSystem || undefined,
          quotaId: this.detailQuery.quotaId || undefined
        }
        const res = await getUsageDetails(params)
        this.detailPage = res.data || this.detailPage
      } catch (e) { /* 已统一提示 */ } finally {
        this.loadingDetails = false
      }
    },
    handleSizeChange(size) {
      this.detailQuery.pageSize = size
      this.loadDetails(1)
    },
    resetDetailQuery() {
      this.detailQuery = { keyword: '', transactionType: '', businessSystem: '', quotaId: '', pageNum: 1, pageSize: this.detailQuery.pageSize }
      this.loadDetails(1)
    },
    async handleGenerate() {
      if (!this.form.actions.length) {
        ElMessage.warning('请至少选择一个接口')
        return
      }
      if (!this.form.businessSystems.length) {
        ElMessage.warning('请至少选择一个业务系统')
        return
      }
      this.generating = true
      try {
        const payload = {
          eventCount: this.form.eventCount,
          days: this.form.days,
          quotaCount: this.form.quotaCount,
          businessSystems: this.form.businessSystems,
          actions: this.form.actions
        }
        if (this.form.seed !== '' && this.form.seed !== null) {
          payload.seed = Number(this.form.seed)
        }
        const res = await generateDemoData(payload)
        this.result = res.data
        ElMessage.success(res.data && res.data.success ? '造数完成' : '造数未产生流水')
        this.loadStatus()
        this.layersLoaded = false
        this.loadLayers()
        this.groupsLoaded = false
        if (this.activeTab === 'groups') this.loadGroups()
        if (this.activeTab === 'details') this.loadDetails(1)
      } catch (e) { /* 已统一提示 */ } finally {
        this.generating = false
      }
    },
    async handleReset() {
      try {
        await ElMessageBox.confirm(
          '将删除全部 DEMO 标记的流水与演示额度，并把已用 / 冻结 / 总额度回滚到造数前。该操作不可撤销，是否继续？',
          '重置演示数据',
          { type: 'warning', confirmButtonText: '确认重置', cancelButtonText: '取消' }
        )
      } catch (e) { return }
      this.resetting = true
      try {
        const res = await resetDemoData()
        this.result = null
        ElMessage.success((res.data && res.data.message) || '已重置')
        this.loadStatus()
        this.layersLoaded = false
        this.loadLayers()
        this.groupsLoaded = false
        if (this.activeTab === 'groups') this.loadGroups()
        if (this.activeTab === 'details') this.loadDetails(1)
      } catch (e) { /* 已统一提示 */ } finally {
        this.resetting = false
      }
    }
  }
}
</script>

<style lang="scss" scoped>
.demo-page { max-width: 1480px; }

.hint { font-size: 11px; letter-spacing: 0.8px; color: var(--muted, #5A6577); text-transform: uppercase; }
.panel__body--flush { padding: 0; }
.demo-tabs { margin-top: 16px; }
.tab-label { font-size: 14px; font-weight: 600; }

.overview-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 1px;
  background: var(--border, #E5E8EE);
}
.stat {
  background: var(--surface, #FFFFFF);
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  &__label { font-size: 11.5px; color: var(--muted, #5A6577); }
  &__value {
    font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace;
    font-size: 22px;
    font-weight: 600;
    color: var(--text, #0B1221);
    font-variant-numeric: tabular-nums;
  }
  small { font-size: 11px; color: var(--muted, #5A6577); font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace; }
}

.demo-form :deep(.el-form-item) { margin-bottom: 14px; }
.form-tip { margin-left: 12px; font-size: 12px; color: var(--muted, #5A6577); }

.action-section {
  margin: 6px 0 18px;
  padding: 14px 16px;
  border: 1px solid var(--border, #E5E8EE);
  border-radius: var(--ld-radius-md);
  background: var(--bg, #F7F8FA);
  &__head {
    display: flex; align-items: center; justify-content: space-between;
    margin-bottom: 12px; font-size: 13px; color: var(--text, #0B1221);
  }
}
.action-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(215px, 1fr));
  gap: 8px;
}
.action-card {
  display: flex; align-items: flex-start; gap: 8px;
  padding: 9px 11px;
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--border, #E5E8EE);
  border-radius: var(--ld-radius-sm);
  cursor: pointer;
  transition: border-color 140ms, background 140ms;
  &.is-checked { border-color: var(--exposure-solid, #1D4ED8); background: rgba(29, 78, 216, 0.10); }
  input { margin-top: 3px; accent-color: var(--exposure-solid, #1D4ED8); }
  &__body { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
  b { font-size: 12.5px; color: var(--text, #0B1221); }
  code {
    font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace;
    font-size: 10px;
    color: var(--muted, #5A6577);
    word-break: break-all;
  }
}
.action-note { margin: 12px 0 0; font-size: 11.5px; line-height: 1.6; color: var(--muted, #5A6577); }

.action-result { margin-top: 14px; border: 1px solid var(--border, #E5E8EE); border-radius: var(--ld-radius-sm); overflow: hidden; }
.action-result__row {
  display: grid;
  grid-template-columns: 130px 1fr 90px 90px;
  align-items: center;
  gap: 12px;
  padding: 8px 14px;
  border-bottom: 1px solid var(--track, #E9EDF2);
  font-size: 12px;
  &:last-child { border-bottom: none; }
  &:nth-child(odd) { background: var(--bg, #F7F8FA); }
  code { font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 10.5px; color: var(--muted, #5A6577); }
}
.action-result__ok { color: var(--mitigation-solid, #0F766E); font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace; }
.action-result__fail { color: var(--muted, #5A6577); font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace; &.has-fail { color: var(--danger, #DC2626); } }

.failures {
  margin-top: 14px; padding: 12px 14px;
  border-left: 2px solid var(--warn, #D97706); background: rgba(217, 119, 6, 0.12);
  border-radius: 0 var(--ld-radius-sm) var(--ld-radius-sm) 0;
  &__title { font-size: 12px; font-weight: 600; color: var(--warn, #D97706); margin-bottom: 6px; }
  ul { margin: 0; padding-left: 16px; }
  li { font-size: 12px; line-height: 1.7; color: var(--text, #0B1221); }
}

.pager { padding: 12px 16px; text-align: right; border-top: 1px solid var(--border, #E5E8EE); }
.type-tag {
  display: inline-block; padding: 1px 6px; border-radius: 3px;
  background: rgba(29, 78, 216, 0.10); color: var(--exposure-solid, #1D4ED8); font-size: 11px;
}
.rate {
  font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace; font-variant-numeric: tabular-nums; color: var(--text, #0B1221);
  &--high { color: var(--warn, #D97706); font-weight: 600; }
  &--over { color: var(--danger, #DC2626); font-weight: 600; }
}
.level-tag {
  display: inline-block; padding: 1px 7px; border-radius: 3px; font-size: 11px;
  background: var(--track, #E9EDF2); color: var(--muted, #5A6577);
  &.level-group { background: rgba(29, 78, 216, 0.14); color: var(--exposure-solid, #1D4ED8); }
  &.level-customer { background: rgba(29, 78, 216, 0.10); color: var(--exposure-solid, #1D4ED8); }
  &.level-product { background: var(--track, #E9EDF2); color: var(--text, #0B1221); }
}

// 集团展开行：成员客户
.group-members {
  padding: 12px 16px;
  background: var(--bg, #F7F8FA);
  &__head {
    display: flex; align-items: center; justify-content: space-between;
    gap: 12px; margin-bottom: 8px; font-size: 12px; color: var(--text, #0B1221);
  }
}
// 客户名下钻入口：与表格文字同尺寸，不占额外行高
.drill-link.el-button {
  height: auto; padding: 0; font-size: inherit; font-weight: 500; vertical-align: baseline;
}

// 客户下钻抽屉
.drill-header {
  display: flex; flex-direction: column; gap: 2px;
  b { font-size: 16px; font-weight: 650; color: var(--text, #0B1221); }
}
.drill-body { padding-bottom: 8px; }
.drill-section {
  margin-bottom: 22px;
  &__title {
    display: flex; align-items: center; gap: 8px;
    margin: 0 0 10px; padding-bottom: 8px;
    border-bottom: 1px solid var(--border, #E5E8EE);
    font-size: 13px; font-weight: 600; color: var(--text, #0B1221);
    &::before { content: ''; width: 3px; height: 13px; border-radius: 2px; background: var(--exposure-solid, #1D4ED8); }
  }
}
.drill-kv {
  display: grid; grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 1px; overflow: hidden;
  border: 1px solid var(--border, #E5E8EE); border-radius: var(--ld-radius-sm);
  background: var(--border, #E5E8EE);
  &__item {
    display: flex; flex-direction: column; gap: 3px; min-width: 0;
    padding: 10px 12px; background: var(--surface, #FFFFFF);
  }
  &__label { font-size: 11px; color: var(--muted, #5A6577); }
  &__value { font-size: 13px; font-weight: 500; color: var(--text, #0B1221); word-break: break-all; }
}
.group-tags { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 10px; }
.group-tag {
  display: inline-flex; align-items: center; padding: 3px 9px; border-radius: 4px;
  background: rgba(29, 78, 216, 0.10); color: var(--exposure-solid, #1D4ED8); font-size: 11.5px;
}
.drill-muted { margin: 10px 0 0; font-size: 12px; color: var(--muted, #5A6577); }

@media (max-width: 900px) {
  .action-result__row { grid-template-columns: 110px 1fr 76px 76px; gap: 6px; }
}
@media (max-width: 767px) {
  .action-grid { grid-template-columns: 1fr; }
  .action-result__row { grid-template-columns: 1fr 1fr; }
  .action-result__row code { grid-column: 1 / -1; }
  .form-tip { display: block; margin: 8px 0 0; }
  :deep(.el-form-item__label) { width: 92px !important; }
  .group-members { padding: 10px; }
  .drill-section { margin-bottom: 18px; }
}

.demo-page :deep(.el-table) {
  --el-table-bg-color: var(--surface, #FFFFFF);
  --el-table-tr-bg-color: var(--surface, #FFFFFF);
  --el-table-header-bg-color: var(--bg, #F7F8FA);
  --el-table-header-text-color: var(--muted, #5A6577);
  --el-table-text-color: var(--text, #0B1221);
  --el-table-border-color: var(--border, #E5E8EE);
  --el-table-row-hover-bg-color: var(--track, #E9EDF2);
}
</style>
