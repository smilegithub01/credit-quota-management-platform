<template>
  <main class="pane-center">
    <template v-if="!result">
      <div class="pf-card empty-card">
        <div class="empty-icon-wrap">
          <el-icon><Aim /></el-icon>
        </div>
        <h3>等待发起业务前预检试算</h3>
        <p>在左侧配置客户、授信产品与拟申请金额，点击“立即执行预检试算”，即可获得逐条规则对账与三层额度链路卡点分析。</p>
        <div class="empty-chips">
          <span>余额与共享上限联动</span>
          <span>产品规则实时校验</span>
          <span>零副作用不锁库</span>
        </div>
      </div>
    </template>

    <template v-else>
      <!-- 同页口径一致性自检告警（非阻断） -->
      <div
        v-if="consistencyWarnings.length > 0"
        class="consistency-warn-strip"
        role="alert"
      >
        <el-icon><WarningFilled /></el-icon>
        <div>
          <strong>口径一致性自检提示：</strong>
          <span>{{ consistencyWarnings.join('；') }}</span>
        </div>
      </div>

      <!-- 结论横幅 -->
      <section class="verdict-banner" :class="`verdict--${result.verdict.toLowerCase()}`">
        <div class="verdict-icon-box">
          <el-icon v-if="result.verdict === 'PASS'"><CircleCheckFilled /></el-icon>
          <el-icon v-else-if="result.verdict === 'WARN'"><WarningFilled /></el-icon>
          <el-icon v-else><WarningFilled /></el-icon>
        </div>
        <div class="verdict-content">
          <div class="verdict-pill-line">
            <span class="verdict-pill">
              预检结果：
              <template v-if="result.blockCount">{{ result.blockCount }} 项阻断 · </template>
              <template v-if="result.warnCount">{{ result.warnCount }} 项提示 · </template>
              {{ result.passCount }} 项通过
            </span>
          </div>
          <div class="verdict-headline">{{ result.summary }}</div>
          <div class="verdict-sub">
            目标对象：{{ result.customerName || result.customerId }} · {{ result.productName || result.productType }}
            <template v-if="result.quotaId">（额度 #{{ result.quotaId }}）</template>
            <span class="basis-pill">{{ exposureBasisLabel(activeExposureBasis) }}</span>
            <span class="basis-pill">循环属性：{{ revolvingTypeLabel(result.revolvingType) }}</span>
          </div>
          <div v-if="result.blockedLayer" class="blocked-highlight tabular">
            阻断层级：<b>{{ result.blockedLayer }}</b>
            <template v-if="hasNumber(result.blockedShortfall)">
              · 缺口：<b>¥{{ formatMoney(result.blockedShortfall) }}</b>
            </template>
          </div>
          <div class="snapshot-meta-line">
            <span v-if="snapshotNo" class="snapshot-pill snapshot-pill--ok tabular">
              快照号：{{ snapshotNo }}
            </span>
            <span v-else class="snapshot-pill snapshot-pill--pending">
              快照号：暂未生成（导出时将使用本次试算时间戳留痕）
            </span>
          </div>
          <div class="verdict-links">
            <button type="button" class="link-btn" @click="$emit('view-panorama')">查看额度全景</button>
            <span class="link-sep">|</span>
            <span class="export-label">核对单导出：</span>
            <button type="button" class="export-chip" @click="$emit('export-html')">打印版 HTML</button>
            <button type="button" class="export-chip" @click="$emit('export-csv')">CSV</button>
            <button type="button" class="export-chip" @click="$emit('export-json')">JSON</button>
          </div>
        </div>
      </section>

      <!-- 三段条 + ghostAmount 幽灵增量预演 -->
      <section v-if="ghostBarData" class="pf-card ghost-bar-card">
        <div class="ghost-bar-head">
          <div class="card-title-wrap">
            <el-icon class="card-icon"><DataAnalysis /></el-icon>
            <h3>额度构成与拟投放预演</h3>
          </div>
          <span class="ghost-node-pill mono-code">
            {{ levelLabel(ghostBarData.level) }} #{{ ghostBarData.quotaId }}
          </span>
        </div>
        <QuotaCompositeBar
          :total-quota="ghostBarData.totalQuota"
          :nominal-limit="ghostBarData.nominalLimit"
          :used-quota="ghostBarData.usedQuota"
          :exposure-used="ghostBarData.exposureUsed"
          :mitigant-deducted="ghostBarData.mitigantDeducted"
          :frozen-quota="ghostBarData.frozenQuota"
          :available-quota="ghostBarData.availableQuota"
          :ghost-amount="ghostBarData.ghostAmount"
          show-legend
        />
        <div class="ghost-bar-foot">
          <span>拟投放金额（斜纹段）按确定性账本叠加试算，不修改真实占用余额</span>
          <span class="tabular">拟投放：<b>¥{{ formatMoney(ghostBarData.ghostAmount) }}</b></span>
        </div>
      </section>

      <!-- 最低保证金比例对比条 -->
      <section
        v-if="marginMetrics.visible"
        class="pf-card margin-bar-card"
        :class="{ 'is-below': marginMetrics.isBelow }"
      >
        <div class="margin-bar-head">
          <div class="card-title-wrap">
            <el-icon class="card-icon" :class="{ 'icon-danger': marginMetrics.isBelow }"><Coin /></el-icon>
            <h3>最低保证金比例对比</h3>
          </div>
          <span class="margin-status-pill" :class="marginMetrics.isBelow ? 'pill--block' : 'pill--pass'">
            {{ marginMetrics.isBelow ? `低于阈值（缺口 ${formatCompactRmb(marginMetrics.shortfallAmount)}）` : '已达最低要求' }}
          </span>
        </div>

        <div class="margin-caliber-line">口径：名义 − 低风险缓释 = 敞口（与预检引擎保持同一权威可用口径）</div>
        <div class="margin-stats-row tabular">
          <span>实际保证金比例：<b :class="{ 'text-danger': marginMetrics.isBelow }">{{ marginMetrics.actualPct.toFixed(2) }}%</b></span>
          <span>最低要求阈值：<b>{{ marginMetrics.requiredPct.toFixed(2) }}%</b></span>
          <span>当前保证金：<b>¥{{ formatMoney(marginMetrics.currentMargin) }}</b></span>
          <span>应补足至：<b>¥{{ formatMoney(marginMetrics.requiredMargin) }}</b></span>
        </div>

        <div class="margin-track" role="meter" :aria-valuenow="marginMetrics.actualPct.toFixed(2)" aria-valuemin="0" aria-valuemax="100">
          <div
            class="margin-fill"
            :class="marginMetrics.isBelow ? 'fill--danger' : 'fill--ok'"
            :style="{ width: `${Math.min(100, Math.max(0, marginMetrics.actualPct))}%` }"
          ></div>
          <div
            class="margin-threshold"
            :style="{ left: `${Math.min(100, Math.max(0, marginMetrics.requiredPct))}%` }"
            :title="`最低要求 ${marginMetrics.requiredPct.toFixed(2)}%`"
          >
            <span class="threshold-tag tabular">最低 {{ marginMetrics.requiredPct.toFixed(0) }}%</span>
          </div>
        </div>

        <div v-if="marginMetrics.isBelow" class="margin-bar-foot">
          <span>差额 <b>¥{{ formatMoney(marginMetrics.shortfallAmount) }}</b>（折合 {{ (marginMetrics.requiredPct - marginMetrics.actualPct).toFixed(2) }} 个百分点）</span>
          <button type="button" class="link-btn" @click="$emit('supplement-margin', marginMetrics.requiredMargin)">
            一键补足保证金并重检 →
          </button>
        </div>
      </section>

      <!-- 候选额度列表（未指定 quotaId 返回多笔候选时点选） -->
      <section v-if="candidates.length > 0" class="pf-card recon-card">
        <div class="card-head recon-head">
          <div>
            <div class="card-title-wrap">
              <el-icon class="card-icon"><Operation /></el-icon>
              <h3>候选额度点选</h3>
            </div>
            <p class="card-sub">共 {{ candidates.length }} 笔可选额度，点击「选用并重检」回填指定额度ID</p>
          </div>
        </div>
        <div class="table-scroll">
          <table class="recon-table recon-table--candidates">
            <thead>
              <tr>
                <th>额度编号</th>
                <th>品种</th>
                <th>层级</th>
                <th>限额</th>
                <th>可用</th>
                <th>状态</th>
                <th>循环属性</th>
                <th class="col-status">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="cand in candidates" :key="cand.quotaId" class="row--pass candidate-row" @click="onSelectCandidate(cand)">
                <td class="mono-code cell-strong nowrap-cell">#{{ cand.quotaId }}</td>
                <td class="nowrap-cell">{{ cand.productType || '—' }}</td>
                <td class="cell-muted nowrap-cell">{{ levelLabel(cand.quotaLevel) }}</td>
                <td class="tabular nowrap-cell">{{ formatMaybeMoney(cand.limit) }}</td>
                <td class="tabular cell-strong nowrap-cell">{{ formatMaybeMoney(cand.availableExposure ?? cand.available) }}</td>
                <td class="nowrap-cell">
                  <span class="status-pill" :class="cand.quotaStatus === 'ACTIVE' ? 'pill--pass' : 'pill--warn'">
                    {{ quotaStatusLabel(cand.quotaStatus) }}
                  </span>
                </td>
                <td class="nowrap-cell">{{ revolvingTypeLabel(cand.revolvingType) }}</td>
                <td class="col-status">
                  <button
                    type="button"
                    class="link-btn"
                    :disabled="loading"
                    @click.stop="onSelectCandidate(cand)"
                  >
                    选用并重检
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <!-- 四层额度逐层校验明细 -->
      <section v-if="layerResults.length > 0" class="pf-card recon-card">
        <div class="card-head recon-head">
          <div>
            <div class="card-title-wrap">
              <el-icon class="card-icon"><List /></el-icon>
              <h3>四层额度逐层校验明细</h3>
            </div>
            <p class="card-sub">按 产品 / 批复 / 单户 / 集团 顺序逐层核验（共 {{ layerResults.length }} 层）</p>
          </div>
        </div>
        <div class="table-scroll">
          <table class="recon-table recon-table--layers">
            <thead>
              <tr>
                <th>层级</th>
                <th>限额</th>
                <th>占用</th>
                <th>冻结</th>
                <th>可用</th>
                <th>拟占用</th>
                <th>剩余</th>
                <th class="col-status">结论</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="(layer, idx) in layerResults"
                :key="layer.layerCode || idx"
                :class="[
                  layerRowClass(layer),
                  { 'row--bottleneck': !isLayerNotApplicable(layer) && result.blockedLayer && layer.layerCode === result.blockedLayer }
                ]"
              >
                <td>
                  <div class="rule-name-row">
                    <span class="rule-name">{{ layer.layerName || layer.layerCode || '—' }}</span>
                    <span v-if="layer.layerCode" class="rule-code mono-code">{{ layer.layerCode }}</span>
                    <span v-if="result.blockedLayer && layer.layerCode === result.blockedLayer" class="bottleneck-badge">阻断层</span>
                    <span v-if="layer.quotaId" class="cell-muted mono-code">#{{ layer.quotaId }}</span>
                  </div>
                  <div v-if="layer.transferFromQuotaId || (hasNumber(layer.transferAmount) && Number(layer.transferAmount) > 0)" class="transfer-note tabular">
                    串用调剂：来源额度 <b>#{{ layer.transferFromQuotaId || '—' }}</b> · 调剂金额 <b>{{ formatMaybeMoney(layer.transferAmount) }}</b>
                  </div>
                  <div v-if="hasNumber(layer.shortfall) && Number(layer.shortfall) > 0" class="shortfall-note tabular">
                    本层缺口：<b>{{ formatMaybeMoney(layer.shortfall) }}</b>
                  </div>
                  <div v-if="layer.note" class="rule-msg">{{ layer.note }}</div>
                </td>
                <td class="tabular nowrap-cell">{{ formatMaybeMoney(layer.limit) }}</td>
                <td class="tabular nowrap-cell">{{ formatMaybeMoney(layer.occupied) }}</td>
                <td class="tabular nowrap-cell">{{ formatMaybeMoney(layer.frozenOccupied) }}</td>
                <td class="tabular cell-strong nowrap-cell">{{ formatMaybeMoney(layer.availableExposure ?? layer.available) }}</td>
                <td class="tabular nowrap-cell">{{ formatMaybeMoney(layer.requestedExposure) }}</td>
                <td class="tabular cell-proj nowrap-cell">{{ formatMaybeMoney(layer.projectedRemaining) }}</td>
                <td class="col-status">
                  <span class="status-pill" :class="layerPillClass(layer)">
                    <span class="dot"></span>
                    {{ layerStatusText(layer) }}
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <!-- 规则与数据对账明细 -->
      <section class="pf-card recon-card">
        <div class="card-head recon-head">
          <div>
            <div class="card-title-wrap">
              <el-icon class="card-icon"><Document /></el-icon>
              <h3>规则与数据对账明细</h3>
            </div>
            <p class="card-sub">规则触发与数据溯源比对表（共 {{ result.rules.length }} 项规则）</p>
          </div>
          <div class="max-pass-chip" v-if="result.maxPassingAmount !== null && result.maxPassingAmount !== undefined">
            最大可通过 <b class="tabular">¥{{ formatMoney(result.maxPassingAmount) }}</b>
          </div>
        </div>

        <div class="table-scroll">
          <table class="recon-table recon-table--rules">
            <thead>
              <tr>
                <th class="col-rule">规则项</th>
                <th class="col-cur">当前真实数据</th>
                <th class="col-thr">规则阈值 / 来源</th>
                <th class="col-proj">试算后结果</th>
                <th class="col-status">结论</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="rule in result.rules"
                :key="rule.ruleCode"
                :class="[
                  `row--${rule.status.toLowerCase()}`,
                  { 'row--bottleneck': primaryBottleneckRule && primaryBottleneckRule.ruleCode === rule.ruleCode }
                ]"
              >
                <td>
                  <div class="rule-name-row">
                    <span class="rule-name">{{ rule.ruleName }}</span>
                    <span v-if="rule.ruleCode" class="rule-code mono-code">{{ rule.ruleCode }}</span>
                    <span
                      v-if="primaryBottleneckRule && primaryBottleneckRule.ruleCode === rule.ruleCode"
                      class="bottleneck-badge"
                    >
                      {{ bottleneckCount === 1 ? '唯一卡点' : '首要卡点' }}
                    </span>
                  </div>
                  <div class="rule-msg">{{ rule.message }}</div>
                </td>
                <td class="tabular cell-strong">{{ rule.currentValue }}</td>
                <td class="cell-muted">{{ rule.thresholdAndSource }}</td>
                <td class="tabular cell-proj">{{ rule.projectedValue }}</td>
                <td class="col-status">
                  <span class="status-pill" :class="`pill--${rule.status.toLowerCase()}`">
                    <span class="dot"></span>
                    {{ statusLabel(rule.status) }}
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
  </main>
</template>

<script>
import { computed } from 'vue'
import QuotaCompositeBar from '@/components/QuotaCompositeBar.vue'
import {
  formatMoney,
  formatCompactRmb,
  statusLabel,
  levelLabel,
  exposureBasisLabel,
  revolvingTypeLabel,
  quotaStatusLabel
} from './preflightUtils'

export default {
  name: 'PreflightResultPanel',
  components: { QuotaCompositeBar },
  props: {
    result: { type: Object, default: null },
    snapshotNo: { type: String, default: '' },
    activeExposureBasis: { type: String, default: 'CONFIRMED_ONLY' },
    ghostBarData: { type: Object, default: null },
    marginMetrics: { type: Object, default: () => ({ visible: false }) },
    primaryBottleneckRule: { type: Object, default: null },
    bottleneckCount: { type: Number, default: 0 },
    loading: { type: Boolean, default: false },
    consistencyWarnings: { type: Array, default: () => [] }
  },
  emits: ['view-panorama', 'export-html', 'export-csv', 'export-json', 'supplement-margin', 'select-candidate'],
  setup(props, { emit }) {
    const onSelectCandidate = (cand) => {
      if (props.loading) return
      emit('select-candidate', cand)
    }
    const layerResults = computed(() => (
      props.result && Array.isArray(props.result.layerResults) ? props.result.layerResults : []
    ))
    const candidates = computed(() => (
      props.result && Array.isArray(props.result.candidates) ? props.result.candidates : []
    ))
    const hasNumber = (val) => val !== null && val !== undefined && val !== '' && Number.isFinite(Number(val))
    const formatMaybeMoney = (val) => (hasNumber(val) ? `¥${formatMoney(val)}` : '—')
    const isLayerNotApplicable = (layer) => {
      if (!layer) return true
      const status = String(layer.status || '').trim().toUpperCase()
      if (status === 'NOT_APPLICABLE' || status === 'N/A') return true
      return [layer.limit, layer.occupied, layer.frozenOccupied, layer.availableExposure ?? layer.available, layer.projectedRemaining]
        .every(val => !hasNumber(val))
    }
    const layerRowClass = (layer) => (
      isLayerNotApplicable(layer)
        ? 'row--na'
        : `row--${String(layer.status || 'PASS').toLowerCase()}`
    )
    const layerPillClass = (layer) => (
      isLayerNotApplicable(layer)
        ? 'pill--na'
        : `pill--${String(layer.status || 'PASS').toLowerCase()}`
    )
    const layerStatusText = (layer) => (
      isLayerNotApplicable(layer) ? '无挂接' : (statusLabel(layer.status) || '—')
    )

    return {
      layerResults,
      candidates,
      hasNumber,
      formatMaybeMoney,
      isLayerNotApplicable,
      layerRowClass,
      layerPillClass,
      layerStatusText,
      onSelectCandidate,
      formatMoney,
      formatCompactRmb,
      statusLabel,
      levelLabel,
      exposureBasisLabel,
      revolvingTypeLabel,
      quotaStatusLabel
    }
  }
}
</script>

<style scoped src="./preflight.css"></style>
<style scoped>
.pane-center {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.empty-card {
  text-align: center;
  padding: 72px 24px;
}

.empty-icon-wrap {
  width: 56px;
  height: 56px;
  border-radius: 16px;
  background: rgba(29, 78, 216, 0.10);
  color: var(--exposure-solid, #1D4ED8);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 26px;
  margin-bottom: 14px;
}

.empty-card h3 {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 700;
  color: var(--text, #0B1221);
}

.empty-card p {
  margin: 0 auto;
  max-width: 400px;
  font-size: 13px;
  color: var(--muted, #5A6577);
  line-height: 1.65;
}

.empty-chips {
  display: flex;
  justify-content: center;
  gap: 8px;
  margin-top: 18px;
  flex-wrap: wrap;
}

.empty-chips span {
  font-size: 12px;
  color: var(--muted, #5A6577);
  background: var(--bg, #F7F8FA);
  border: 1px solid var(--border, #E5E8EE);
  padding: 4px 10px;
  border-radius: 999px;
}

.consistency-warn-strip {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 9px 12px;
  border-radius: 10px;
  border: 1px solid var(--warn-border, rgba(217, 119, 6, 0.35));
  background: var(--warn-bg, rgba(217, 119, 6, 0.10));
  color: var(--warn-text, #92400E);
  font-size: 12px;
  line-height: 1.45;
}

.margin-caliber-line {
  font-size: 11.5px;
  color: var(--muted, #5A6577);
  margin-bottom: 6px;
}

.verdict-banner {
  border-radius: 12px;
  padding: 18px 20px;
  display: flex;
  align-items: flex-start;
  gap: 14px;
  border: 1px solid transparent;
}

.verdict--block {
  background: rgba(220, 38, 38, 0.12);
  border-color: rgba(220, 38, 38, 0.32);
}
.verdict--warn {
  background: rgba(217, 119, 6, 0.12);
  border-color: rgba(217, 119, 6, 0.32);
}
.verdict--pass {
  background: rgba(15, 118, 110, 0.12);
  border-color: rgba(15, 118, 110, 0.30);
}

.verdict-icon-box {
  width: 40px;
  height: 40px;
  border-radius: 10px;
  background: var(--surface, #FFFFFF);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  flex-shrink: 0;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.05);
}

.verdict--block .verdict-icon-box { color: var(--danger, #DC2626); }
.verdict--warn .verdict-icon-box { color: var(--warn, #D97706); }
.verdict--pass .verdict-icon-box { color: var(--mitigation-solid, #0F766E); }

.verdict-content { flex: 1; min-width: 0; }

.verdict-pill {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
  margin-bottom: 6px;
}

.verdict--block .verdict-pill { background: rgba(220, 38, 38, 0.16); color: var(--danger, #DC2626); }
.verdict--warn .verdict-pill { background: rgba(217, 119, 6, 0.16); color: var(--warn-text, #92400E); }
.verdict--pass .verdict-pill { background: rgba(15, 118, 110, 0.16); color: var(--mitigation-solid, #0F766E); }

.verdict-headline {
  font-size: 14.5px;
  font-weight: 700;
  color: var(--text, #0B1221);
  line-height: 1.45;
}

.verdict-sub {
  margin-top: 4px;
  font-size: 12.5px;
  color: var(--muted, #5A6577);
}

.basis-pill {
  display: inline-flex;
  align-items: center;
  margin-left: 8px;
  padding: 1px 8px;
  border-radius: 999px;
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--border, #E5E8EE);
  color: var(--text, #0B1221);
  font-size: 11px;
  font-weight: 600;
}

.blocked-highlight {
  margin-top: 6px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 10px;
  border-radius: 8px;
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--danger, #DC2626);
  color: var(--danger, #DC2626);
  font-size: 12px;
}

.candidate-row { cursor: pointer; }
.candidate-row:hover td { background: var(--track, #E9EDF2); }

.transfer-note {
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--exposure-solid, #1D4ED8);
}

.shortfall-note {
  margin-top: 3px;
  font-size: 11.5px;
  color: var(--danger, #DC2626);
}

.snapshot-meta-line { margin-top: 6px; }

.snapshot-pill {
  display: inline-flex;
  align-items: center;
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
}
.snapshot-pill--ok {
  background: var(--surface, #FFFFFF);
  border: 1px solid rgba(29, 78, 216, 0.35);
  color: var(--exposure-solid, #1D4ED8);
}
.snapshot-pill--pending {
  background: var(--surface, #FFFFFF);
  border: 1px dashed var(--muted, #5A6577);
  color: var(--muted, #5A6577);
}

.verdict-links {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
  flex-wrap: wrap;
}

.link-sep { color: var(--border, #E5E8EE); font-size: 12px; }
.export-label { font-size: 12px; color: var(--muted, #5A6577); }

.export-chip {
  border: 1px solid var(--border, #E5E8EE);
  background: var(--surface, #FFFFFF);
  color: var(--text, #0B1221);
  border-radius: 6px;
  padding: 2px 9px;
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  transition: border-color 140ms ease, color 140ms ease, background 140ms ease;
}

.export-chip:hover {
  border-color: var(--exposure-solid, #1D4ED8);
  color: var(--exposure-solid, #1D4ED8);
  background: rgba(29, 78, 216, 0.10);
}

.ghost-bar-card,
.margin-bar-card {
  padding: 14px 18px;
}

.margin-bar-card.is-below {
  border-color: rgba(220, 38, 38, 0.35) !important;
  background: var(--surface, #FFFFFF);
}

.ghost-bar-head,
.margin-bar-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.ghost-bar-head h3,
.margin-bar-head h3 {
  margin: 0;
  font-size: 13.5px;
  font-weight: 700;
  color: var(--text, #0B1221);
}

.ghost-node-pill {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--track, #E9EDF2);
  border: 1px solid var(--border, #E5E8EE);
  color: var(--muted, #5A6577);
}

.ghost-bar-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 8px;
  font-size: 11.5px;
  color: var(--muted, #5A6577);
}

.ghost-bar-foot b { color: var(--text, #0B1221); }
.icon-danger, .text-danger { color: var(--danger, #DC2626) !important; }

.margin-status-pill {
  display: inline-flex;
  align-items: center;
  padding: 2px 10px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 700;
}

.margin-stats-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--muted, #5A6577);
  margin-bottom: 10px;
}

.margin-stats-row b {
  color: var(--text, #0B1221);
  font-variant-numeric: tabular-nums;
}

.margin-track {
  position: relative;
  height: 12px;
  border-radius: 999px;
  background: var(--track, #E9EDF2);
  overflow: visible;
  margin: 18px 0 8px;
}

.margin-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 220ms ease;
}
.fill--ok { background: var(--mitigation-solid, #0F766E); }
.fill--danger { background: var(--danger, #DC2626); }

.margin-threshold {
  position: absolute;
  top: -5px;
  bottom: -5px;
  width: 2px;
  background: var(--text, #0B1221);
  transform: translateX(-1px);
}

.threshold-tag {
  position: absolute;
  bottom: 100%;
  left: 50%;
  transform: translateX(-50%);
  margin-bottom: 3px;
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--text, #0B1221);
  color: var(--surface, #FFFFFF);
  font-size: 10px;
  font-weight: 600;
  white-space: nowrap;
}

.margin-bar-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 8px;
  font-size: 12px;
  color: var(--text, #0B1221);
}

.recon-card { padding: 18px 0 0; overflow: hidden; }
.recon-head {
  padding: 0 18px 12px;
  margin-bottom: 0;
  border-bottom: 1px solid var(--border, #E5E8EE);
}

.max-pass-chip {
  font-size: 12px;
  color: var(--muted, #5A6577);
  background: rgba(29, 78, 216, 0.10);
  border: 1px solid rgba(29, 78, 216, 0.28);
  padding: 4px 10px;
  border-radius: 999px;
  white-space: nowrap;
}
.max-pass-chip b {
  color: var(--exposure-solid, #1D4ED8);
  margin-left: 2px;
  font-variant-numeric: tabular-nums;
}

.table-scroll {
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
}
.recon-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12.5px;
  table-layout: auto;
}
.recon-table--candidates { min-width: 680px; }
.recon-table--layers { min-width: 720px; }
.recon-table--rules { min-width: 640px; }
.nowrap-cell { white-space: nowrap; }

.recon-table th {
  text-align: left;
  background: var(--bg, #F7F8FA);
  color: var(--muted, #5A6577);
  font-size: 11.5px;
  font-weight: 600;
  padding: 9px 10px;
  border-bottom: 1px solid var(--border, #E5E8EE);
  white-space: nowrap;
}

.recon-table td {
  padding: 10px;
  border-bottom: 1px solid var(--border, #E5E8EE);
  vertical-align: top;
  word-break: break-word;
}

.col-rule { min-width: 120px; }
.col-cur { min-width: 88px; }
.col-thr { min-width: 100px; }
.col-proj { min-width: 88px; }
.col-status { white-space: nowrap; }
.recon-table tr:last-child td { border-bottom: none; }

.row--block td { background: rgba(220, 38, 38, 0.12); }
.row--warn td { background: rgba(217, 119, 6, 0.12); }
.row--pass td { background: var(--surface, #FFFFFF); }
.row--pass:hover td { background: var(--bg, #F7F8FA); }

.rule-name-row { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.rule-name { font-weight: 600; color: var(--text, #0B1221); }
.rule-msg { font-size: 11.5px; color: var(--muted, #5A6577); margin-top: 3px; line-height: 1.4; }
.cell-strong { font-weight: 600; color: var(--text, #0B1221); }
.cell-muted { font-size: 12.5px; color: var(--muted, #5A6577); }
.cell-proj { font-weight: 500; color: var(--text, #0B1221); }

.row--bottleneck td:first-child { box-shadow: inset 3px 0 0 var(--danger, #DC2626); }
.row--warn.row--bottleneck td:first-child { box-shadow: inset 3px 0 0 var(--warn, #D97706); }

.bottleneck-badge {
  font-size: 10px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 999px;
  background: rgba(220, 38, 38, 0.16);
  color: var(--danger, #DC2626);
}
.row--warn .bottleneck-badge {
  background: rgba(217, 119, 6, 0.18);
  color: var(--warn-text, #92400E);
}

.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  white-space: nowrap;
}
.status-pill .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.row--na td {
  background: var(--surface-sunken);
  color: var(--muted);
}

.row--na .rule-name,
.row--na .cell-strong,
.row--na .cell-proj {
  color: var(--muted);
  font-weight: 500;
}

.pill--na {
  background: var(--track);
  color: var(--muted);
  border: 1px solid var(--border);
}
</style>
