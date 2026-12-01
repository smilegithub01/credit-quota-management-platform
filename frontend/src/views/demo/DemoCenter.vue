<template>
  <div class="demo-page">
    <div class="page-head">
      <div>
        <h1 class="page-head__title">演示数据</h1>
        <p class="page-head__desc">
          模拟业务系统调用额度接口造数：走真实占额 / 释放链路，产出的流水与生产环境一致。
        </p>
      </div>
      <div class="page-head__actions">
        <el-button :loading="loadingStatus" @click="loadStatus">
          <el-icon><Refresh /></el-icon>刷新概览
        </el-button>
        <el-button type="danger" plain :loading="resetting" @click="handleReset">
          重置演示数据
        </el-button>
      </div>
    </div>

    <!-- 机制说明 -->
    <div class="panel">
      <div class="panel__head">
        <h2 class="panel__title">造数机制</h2>
        <span class="hint">DEMO ONLY</span>
      </div>
      <div class="panel__body">
        <div class="rule-grid">
          <div class="rule">
            <span class="rule__index">01</span>
            <b>走真实接口</b>
            <p>逐笔调用 <code>POST /api/v1/quotas/{id}/occupy</code> 与 <code>/release</code>，占用校验、幂等、额度扣减都真实发生，不直接写库。</p>
          </div>
          <div class="rule">
            <span class="rule__index">02</span>
            <b>时间回填</b>
            <p>造数成功后把 DEMO 标记流水的交易时间按历史时间线打散，让趋势类报表有曲线可看。</p>
          </div>
          <div class="rule">
            <span class="rule__index">03</span>
            <b>可整批回滚</b>
            <p>演示流水统一打 <code>created_by = DEMO</code> 标记，重置时先回滚已用额度再删除流水，可反复演示。</p>
          </div>
        </div>
      </div>
    </div>

    <!-- 造数参数 -->
    <div class="panel">
      <div class="panel__head">
        <h2 class="panel__title">造数参数</h2>
        <span class="hint">本次演示已生成 {{ status.demoEvents || 0 }} 条演示流水</span>
      </div>
      <div class="panel__body">
        <el-form :model="form" label-width="96px" class="demo-form">
          <el-row :gutter="20">
            <el-col :xs="24" :sm="12" :md="8">
              <el-form-item label="业务笔数">
                <el-input-number v-model="form.eventCount" :min="1" :max="300" :step="10" controls-position="right" />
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
              <el-form-item label="释放比例">
                <el-input-number v-model="releasePercent" :min="0" :max="100" :step="5" controls-position="right" />
                <span class="unit">%</span>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12" :md="8">
              <el-form-item label="随机种子">
                <el-input v-model="form.seed" placeholder="留空则每次不同" clearable />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="8">
              <el-form-item label="占额接口">
                <span class="static-value">{{ apiPreview }}</span>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="业务系统">
                <el-checkbox-group v-model="form.businessSystems">
                  <el-checkbox v-for="sys in status.businessSystems || []" :key="sys.code" :value="sys.code">
                    {{ sys.label }}
                  </el-checkbox>
                </el-checkbox-group>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item>
                <el-button type="primary" :loading="generating" @click="handleGenerate">
                  {{ generating ? '正在调用占额接口…' : '一键造数' }}
                </el-button>
                <span class="form-tip">笔数越多耗时越长，单笔约 10~30ms</span>
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>
      </div>
    </div>

    <!-- 本次结果 -->
    <div v-if="result" class="panel">
      <div class="panel__head">
        <h2 class="panel__title">本次造数结果</h2>
        <span class="hint">耗时 {{ result.elapsedMs }} ms</span>
      </div>
      <div class="panel__body">
        <el-alert :title="result.message" :type="result.success ? 'success' : 'warning'" show-icon :closable="false" />
        <div class="result-grid">
          <div class="stat">
            <span class="stat__label">占用成功</span>
            <b class="stat__value">{{ result.occupiedEvents }}</b>
            <small>{{ money(result.occupyAmount) }}</small>
          </div>
          <div class="stat">
            <span class="stat__label">部分释放</span>
            <b class="stat__value">{{ result.releasedEvents }}</b>
            <small>{{ money(result.releaseAmount) }}</small>
          </div>
          <div class="stat">
            <span class="stat__label">失败 / 跳过</span>
            <b class="stat__value">{{ result.failedEvents }}</b>
            <small>受可用额度约束</small>
          </div>
          <div class="stat">
            <span class="stat__label">参与额度</span>
            <b class="stat__value">{{ result.quotaCount }}</b>
            <small>窗口 {{ result.windowDays }} 天</small>
          </div>
        </div>
        <div v-if="result.failureMessages && result.failureMessages.length" class="failures">
          <div class="failures__title">失败样例</div>
          <ul>
            <li v-for="(msg, idx) in result.failureMessages" :key="idx">{{ msg }}</li>
          </ul>
        </div>
      </div>
    </div>

    <!-- 额度占用概览 -->
    <div class="panel">
      <div class="panel__head">
        <h2 class="panel__title">额度占用概览</h2>
        <span class="hint">{{ status.quotas ? status.quotas.length : 0 }} 条额度</span>
      </div>
      <div class="panel__body panel__body--flush">
        <div class="table-wrap" v-loading="loadingStatus">
          <el-table :data="status.quotas || []" size="small" empty-text="暂无额度数据">
            <el-table-column prop="quotaId" label="额度ID" width="80" />
            <el-table-column prop="customerName" label="客户" min-width="180" show-overflow-tooltip />
            <el-table-column prop="quotaType" label="额度类型" min-width="150" show-overflow-tooltip />
            <el-table-column prop="quotaLevel" label="层级" width="96" />
            <el-table-column label="总额度" width="130" align="right">
              <template #default="{ row }">{{ money(row.totalQuota) }}</template>
            </el-table-column>
            <el-table-column label="已用" width="130" align="right">
              <template #default="{ row }">{{ money(row.usedQuota) }}</template>
            </el-table-column>
            <el-table-column label="可用" width="130" align="right">
              <template #default="{ row }">{{ money(row.availableQuota) }}</template>
            </el-table-column>
            <el-table-column label="占用率" width="110" align="right">
              <template #default="{ row }">
                <span :class="['rate', { 'rate--high': row.usageRate >= 80, 'rate--over': row.overLimit }]">
                  {{ row.usageRate }}%
                </span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="96">
              <template #default="{ row }">
                <span class="status-tag" :class="row.quotaStatus === 'ACTIVE' ? 'status-tag--ok' : 'status-tag--muted'">
                  {{ row.quotaStatus }}
                </span>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>
    </div>

    <!-- 业务系统占用分布 -->
    <div class="panel">
      <div class="panel__head">
        <h2 class="panel__title">来源业务系统分布</h2>
        <span class="hint">按流水聚合</span>
      </div>
      <div class="panel__body">
        <div v-if="!status.bySystem || !status.bySystem.length" class="empty-hint">暂无流水，先点「一键造数」</div>
        <div v-else class="sys-list">
          <div v-for="sys in status.bySystem" :key="sys.code" class="sys-row">
            <span class="sys-row__name">{{ sys.label }}</span>
            <div class="sys-row__bar">
              <i :style="{ width: barWidth(sys.occupyAmount) + '%' }"></i>
            </div>
            <span class="sys-row__num">{{ sys.eventCount }} 笔 / {{ money(sys.occupyAmount) }}</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script>
import { getDemoStatus, generateDemoData, resetDemoData } from '@/api/demo'
import { ElMessage, ElMessageBox } from 'element-plus'

export default {
  name: 'DemoCenter',
  data() {
    return {
      loadingStatus: false,
      generating: false,
      resetting: false,
      status: { demoEvents: 0, quotas: [], businessSystems: [], bySystem: [] },
      result: null,
      form: {
        eventCount: 40,
        days: 14,
        quotaCount: 4,
        businessSystems: [],
        seed: ''
      },
      releasePercent: 35
    }
  },
  computed: {
    apiPreview() {
      return 'POST /api/v1/quotas/{id}/occupy'
    }
  },
  created() {
    this.loadStatus()
  },
  methods: {
    money(value) {
      const num = Number(value || 0)
      if (Math.abs(num) >= 100000000) return (num / 100000000).toFixed(2) + ' 亿'
      if (Math.abs(num) >= 10000) return (num / 10000).toFixed(2) + ' 万'
      return num.toFixed(2)
    },
    barWidth(amount) {
      const rows = this.status.bySystem || []
      const max = rows.reduce((acc, row) => Math.max(acc, Number(row.occupyAmount || 0)), 0)
      if (!max) return 0
      return Math.max(2, Math.round((Number(amount || 0) / max) * 100))
    },
    async loadStatus() {
      this.loadingStatus = true
      try {
        const res = await getDemoStatus()
        this.status = res.data || this.status
        if (!this.form.businessSystems.length) {
          this.form.businessSystems = (this.status.businessSystems || []).map(sys => sys.code)
        }
      } catch (e) {
        /* 错误提示已由请求拦截器统一处理 */
      } finally {
        this.loadingStatus = false
      }
    },
    async handleGenerate() {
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
          releaseRatio: Number((this.releasePercent / 100).toFixed(2)),
          businessSystems: this.form.businessSystems
        }
        if (this.form.seed !== '' && this.form.seed !== null) {
          payload.seed = Number(this.form.seed)
        }
        const res = await generateDemoData(payload)
        this.result = res.data
        ElMessage.success(res.data && res.data.success ? '造数完成' : '造数未产生流水')
        this.loadStatus()
      } catch (e) {
        /* 已统一提示 */
      } finally {
        this.generating = false
      }
    },
    async handleReset() {
      try {
        await ElMessageBox.confirm(
          '将删除全部 DEMO 标记的占用流水，并把已用额度回滚到造数前。该操作不可撤销，是否继续？',
          '重置演示数据',
          { type: 'warning', confirmButtonText: '确认重置', cancelButtonText: '取消' }
        )
      } catch (e) {
        return
      }
      this.resetting = true
      try {
        const res = await resetDemoData()
        this.result = null
        ElMessage.success((res.data && res.data.message) || '已重置')
        this.loadStatus()
      } catch (e) {
        /* 已统一提示 */
      } finally {
        this.resetting = false
      }
    }
  }
}
</script>

<style lang="scss" scoped>
.demo-page { max-width: 1360px; }

.hint {
  font-size: 11px;
  letter-spacing: 0.8px;
  color: var(--ld-ink-400);
  text-transform: uppercase;
}

.panel__body--flush { padding: 0; }

.rule-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 18px;
}
.rule {
  position: relative;
  padding: 14px 16px 14px 18px;
  border: 1px solid var(--ld-paper-200);
  border-radius: var(--ld-radius-md);
  background: var(--ld-paper-50);
  &__index {
    display: block;
    font-family: var(--ld-font-mono);
    font-size: 11px;
    color: var(--ld-brand-500);
    letter-spacing: 1px;
    margin-bottom: 6px;
  }
  b { display: block; font-size: 13px; color: var(--ld-ink-900); margin-bottom: 6px; }
  p { margin: 0; font-size: 12px; line-height: 1.65; color: var(--ld-ink-500); }
  code {
    font-family: var(--ld-font-mono);
    font-size: 11px;
    background: var(--ld-paper-100);
    padding: 1px 4px;
    border-radius: 3px;
  }
}

.demo-form {
  :deep(.el-form-item) { margin-bottom: 14px; }
}
.unit { margin-left: 6px; font-size: 12px; color: var(--ld-ink-500); }
.static-value {
  font-family: var(--ld-font-mono);
  font-size: 11.5px;
  color: var(--ld-ink-500);
  word-break: break-all;
}
.form-tip { margin-left: 12px; font-size: 12px; color: var(--ld-ink-400); }

.result-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 1px;
  margin-top: 16px;
  background: var(--ld-paper-200);
  border: 1px solid var(--ld-paper-200);
  border-radius: var(--ld-radius-sm);
  overflow: hidden;
}
.stat {
  background: var(--ld-paper-0);
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  &__label { font-size: 11.5px; color: var(--ld-ink-500); letter-spacing: 0.3px; }
  &__value {
    font-family: var(--ld-font-mono);
    font-size: 22px;
    font-weight: 600;
    color: var(--ld-ink-900);
    font-variant-numeric: tabular-nums;
  }
  small { font-size: 11px; color: var(--ld-ink-400); }
}

.failures {
  margin-top: 14px;
  padding: 12px 14px;
  border-left: 2px solid var(--ld-warning);
  background: #fdf8f0;
  border-radius: 0 var(--ld-radius-sm) var(--ld-radius-sm) 0;
  &__title { font-size: 12px; font-weight: 600; color: var(--ld-warning); margin-bottom: 6px; }
  ul { margin: 0; padding-left: 16px; }
  li { font-size: 12px; line-height: 1.7; color: var(--ld-ink-700); }
}

.rate {
  font-family: var(--ld-font-mono);
  font-variant-numeric: tabular-nums;
  color: var(--ld-ink-700);
  &--high { color: var(--ld-warning); font-weight: 600; }
  &--over { color: var(--ld-danger); font-weight: 600; }
}

.status-tag {
  display: inline-block;
  padding: 1px 7px;
  border-radius: 3px;
  font-size: 11px;
  border: 1px solid var(--ld-paper-300);
  color: var(--ld-ink-500);
  &--ok { color: var(--ld-success); border-color: #cfe6da; background: #f3faf6; }
  &--muted { color: var(--ld-ink-400); }
}

.sys-list { display: flex; flex-direction: column; gap: 12px; }
.sys-row {
  display: grid;
  grid-template-columns: 130px 1fr 190px;
  align-items: center;
  gap: 14px;
  &__name { font-size: 13px; color: var(--ld-ink-700); }
  &__bar {
    height: 8px;
    border-radius: 4px;
    background: var(--ld-paper-100);
    overflow: hidden;
    i { display: block; height: 100%; border-radius: 4px; background: linear-gradient(90deg, var(--ld-brand-600), var(--ld-brand-500)); }
  }
  &__num {
    font-family: var(--ld-font-mono);
    font-variant-numeric: tabular-nums;
    font-size: 12px;
    color: var(--ld-ink-500);
    text-align: right;
  }
}

@media (max-width: 900px) {
  .rule-grid { grid-template-columns: 1fr; }
  .result-grid { grid-template-columns: repeat(2, 1fr); }
}

@media (max-width: 767px) {
  .sys-row {
    grid-template-columns: 1fr;
    gap: 6px;
    &__num { text-align: left; }
  }
  .form-tip { display: block; margin: 8px 0 0; }
  :deep(.el-form-item__label) { width: 92px !important; }
}
</style>
