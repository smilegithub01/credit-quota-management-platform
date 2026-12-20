<template>
  <div class="preflight-page">
    <header class="pf-header">
      <div class="pf-header-left">
        <div class="pf-title-row">
          <h1 class="pf-title">业务前试算与规则预检</h1>
          <span class="pf-mode-badge">试算模式（无副作用）</span>
        </div>
        <p class="pf-subtitle">Pre-flight Credit Quota Check &amp; Rule-Data Traceability Workbench</p>
      </div>
      <div class="pf-header-right">
        <el-button size="small" type="primary" plain @click="simulatorOpen = true">沙箱推演</el-button>
        <span class="pf-meta-pill">只读校验 · 不锁库</span>
      </div>
    </header>

    <div class="workbench-grid">
      <!-- 左栏：试算业务要素 -->
      <aside class="pf-card pane-form">
        <div class="card-head">
          <div class="card-title-wrap">
            <el-icon class="card-icon"><Operation /></el-icon>
            <h3>试算业务要素</h3>
          </div>
          <el-tooltip content="试算参数不会修改真实台账" placement="top">
            <el-icon class="head-hint-icon"><InfoFilled /></el-icon>
          </el-tooltip>
        </div>

        <el-form :model="form" label-position="top" class="pf-form">
          <el-form-item label="客户名称" required>
            <el-select
              v-model="form.customerId"
              filterable
              allow-create
              default-first-option
              clearable
              placeholder="选择或输入客户编号"
              style="width: 100%"
            >
              <el-option
                v-for="c in customerOptions"
                :key="c.customerId"
                :label="`${c.customerName || c.customerId}`"
                :value="c.customerId"
              >
                <div class="opt-row">
                  <span>{{ c.customerName || c.customerId }}</span>
                  <small class="opt-code">{{ c.customerId }}</small>
                </div>
              </el-option>
            </el-select>
            <div class="field-caption" v-if="form.customerId">客户编号：{{ form.customerId }}</div>
          </el-form-item>

          <el-form-item label="授信产品">
            <el-select
              v-model="form.productType"
              filterable
              allow-create
              default-first-option
              clearable
              placeholder="选择授信产品（可选）"
              style="width: 100%"
            >
              <el-option
                v-for="p in productOptions"
                :key="p.productCode"
                :label="p.productName"
                :value="p.productCode"
              >
                <div class="opt-row">
                  <span>{{ p.productName }}</span>
                  <small :class="p.status === 'INACTIVE' ? 'opt-off' : 'opt-on'">
                    {{ p.status === 'INACTIVE' ? '已停用' : '启用中' }}
                  </small>
                </div>
              </el-option>
            </el-select>
            <div class="field-caption" v-if="selectedProductLabel">
              授信产品：{{ selectedProductLabel }}
            </div>
          </el-form-item>

          <el-form-item label="业务动作" required>
            <el-select v-model="form.actionType" style="width: 100%">
              <el-option label="额度占用（提款预检）" value="OCCUPY" />
              <el-option label="额度预占（事前锁定）" value="PRE_OCCUPY" />
              <el-option label="额度释放（还款还原）" value="RELEASE" />
              <el-option label="额度冻结（风险管控）" value="FREEZE" />
              <el-option label="额度调整（授信变更）" value="ADJUST" />
            </el-select>
          </el-form-item>

          <el-form-item label="拟申请金额（元）" required>
            <el-input-number
              v-model="form.amount"
              :min="0.01"
              :step="100000"
              :precision="2"
              :controls="false"
              placeholder="输入试算金额"
              style="width: 100%"
              class="amount-input"
            />
            <div class="field-caption tabular">
              折合 CNY {{ formatMoney(form.amount) }}
              <span v-if="Number(form.amount) >= 10000" class="wan-hint">
                （{{ formatCompactRmb(form.amount) }}）
              </span>
            </div>
          </el-form-item>

          <div class="form-row-split">
            <el-form-item label="授信期限">
              <el-input-number
                v-model="form.termMonths"
                :min="1"
                :max="360"
                placeholder="12"
                style="width: 100%"
              />
            </el-form-item>
            <el-form-item label="是否预占">
              <div class="seg-toggle">
                <button
                  type="button"
                  :class="{ 'is-active': form.preOccupy || form.actionType === 'PRE_OCCUPY' }"
                  @click="setPreOccupy(true)"
                >
                  是
                </button>
                <button
                  type="button"
                  :class="{ 'is-active': !form.preOccupy && form.actionType !== 'PRE_OCCUPY' }"
                  @click="setPreOccupy(false)"
                >
                  否
                </button>
              </div>
            </el-form-item>
          </div>

          <el-form-item label="敞口口径">
            <div class="seg-toggle" role="group" aria-label="敞口口径切换">
              <button
                type="button"
                :class="{ 'is-active': form.exposureBasis === 'CONFIRMED_ONLY' }"
                @click="setExposureBasis('CONFIRMED_ONLY')"
              >
                仅实缴
              </button>
              <button
                type="button"
                :class="{ 'is-active': form.exposureBasis === 'WITH_EXPECTED' }"
                @click="setExposureBasis('WITH_EXPECTED')"
              >
                含预计缓释
              </button>
            </div>
            <div class="field-caption">
              {{ form.exposureBasis === 'CONFIRMED_ONLY' ? 'CONFIRMED_ONLY：仅计入已确认实缴保证金' : 'WITH_EXPECTED：计入含预计/在途缓释金额' }}
            </div>
          </el-form-item>

          <div class="form-row-margin">
            <el-form-item label="保证金（元）">
              <el-input-number
                v-model="form.marginAmount"
                :min="0"
                :step="100000"
                :precision="2"
                :controls="false"
                placeholder="可选"
                style="width: 100%"
              />
            </el-form-item>
            <el-form-item label="最低比例(%)">
              <el-input-number
                v-model="form.minMarginRatioPct"
                :min="0"
                :max="100"
                :step="5"
                :precision="2"
                :controls="false"
                placeholder="如 30"
                style="width: 100%"
              />
            </el-form-item>
          </div>

          <el-form-item label="担保方式">
            <el-select v-model="form.guaranteeMode" clearable placeholder="未指定" style="width: 100%">
              <el-option label="信用 / 无担保" value="CREDIT" />
              <el-option label="连带责任保证" value="GUARANTEE" />
              <el-option label="房地产/资产抵押" value="MORTGAGE" />
              <el-option label="存单/票据质押" value="PLEDGE" />
            </el-select>
          </el-form-item>

          <el-form-item label="指定额度ID（可选）">
            <el-input-number
              v-model="form.quotaId"
              :controls="false"
              :min="1"
              placeholder="留空自动匹配"
              style="width: 100%"
            />
          </el-form-item>

          <el-form-item label="测算基准日">
            <el-input :model-value="todayStr" readonly class="readonly-date" />
          </el-form-item>

          <div class="form-actions">
            <el-button type="primary" class="btn-run" :loading="loading" @click="runCheck">
              <el-icon><Promotion /></el-icon>
              <span>立即执行预检试算</span>
            </el-button>
            <el-button class="btn-reset" @click="resetForm">重置条件</el-button>
          </div>
        </el-form>
      </aside>

      <!-- 中栏：结论横幅 + 规则与数据对账明细 -->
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
              </div>
              <div class="snapshot-meta-line">
                <span v-if="snapshotNo" class="snapshot-pill snapshot-pill--ok tabular">
                  快照号：{{ snapshotNo }}
                </span>
                <span v-else class="snapshot-pill snapshot-pill--pending">
                  快照号：后端暂未返回（待 PR-4 接入后自动生成，导出时使用本地时间戳留痕）
                </span>
              </div>
              <div class="verdict-links">
                <button type="button" class="link-btn" @click="$router.push('/query')">查看额度全景</button>
                <span class="link-sep">|</span>
                <span class="export-label">核对单导出：</span>
                <button type="button" class="export-chip" @click="exportPrintableHtml">打印版 HTML</button>
                <button type="button" class="export-chip" @click="exportReport">CSV</button>
                <button type="button" class="export-chip" @click="exportJsonReport">JSON</button>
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
              <button type="button" class="link-btn" @click="applySupplementMargin(marginMetrics.requiredMargin)">
                一键补足保证金并重检 →
              </button>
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
              <table class="recon-table">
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

      <!-- 右栏：卡点定位与可行解法 -->
      <aside class="pf-card pane-right">
        <div class="card-head">
          <div class="card-title-wrap">
            <el-icon class="card-icon"><QuestionFilled /></el-icon>
            <h3>卡点定位与可行解法</h3>
          </div>
        </div>

        <template v-if="!result">
          <div class="right-placeholder">
            试算完成后，这里将可视化呈现“集团 → 客户 → 产品”三层额度树卡点，并给出可一键回填的可行解法。
          </div>
        </template>

        <template v-else>
          <div class="sub-block ai-bottleneck-card" :class="`ai-card--${result.verdict.toLowerCase()}`">
            <div class="ai-card-head">
              <span class="ai-card-title">
                <el-icon><MagicStick /></el-icon>
                AI 卡点解读
              </span>
              <span class="ai-truth-pill">确定性引擎 · 零编造</span>
            </div>
            <p class="ai-card-body" v-if="primaryBottleneckRule">
              本次{{ bottleneckCount === 1 ? '唯一' : '首要' }}卡点为
              <strong>{{ primaryBottleneckRule.ruleName }}</strong>
              <span v-if="primaryBottleneckRule.ruleCode" class="rule-code mono-code">{{ primaryBottleneckRule.ruleCode }}</span>。
              当前真实值 <b class="tabular">{{ primaryBottleneckRule.currentValue || '—' }}</b>，
              规则阈值 <b class="tabular">{{ primaryBottleneckRule.thresholdAndSource || '—' }}</b>，
              试算后 <b class="tabular">{{ primaryBottleneckRule.projectedValue || '—' }}</b>。
              <template v-if="result.maxPassingAmount !== null && result.maxPassingAmount !== undefined">
                确定性最大可通过金额为 <b class="tabular">¥{{ formatMoney(result.maxPassingAmount) }}</b>。
              </template>
            </p>
            <p class="ai-card-body" v-else>
              当前全部 <b>{{ result.rules ? result.rules.length : 0 }}</b> 条规则均已通过，未发现阻断或预警卡点。
            </p>
            <div class="ai-card-sources">
              <span class="src-chip mono-code">{{ snapshotNo ? `snapshot:${snapshotNo}` : 'source:preflight-engine' }}</span>
              <span class="src-chip">不展示无数据支撑的概率 / 置信度</span>
            </div>
          </div>

          <div class="sub-block" v-if="result.hierarchyTrace && result.hierarchyTrace.length">
            <div class="sub-label">(a) 卡点层级定位（额度树剖析）</div>
            <div class="tree-wrap">
              <div
                v-for="(node, idx) in result.hierarchyTrace"
                :key="node.quotaId"
                class="tree-step"
                :style="{ paddingLeft: `${idx * 16}px` }"
              >
                <div v-if="idx > 0" class="tree-elbow"></div>
                <div
                  class="tree-node"
                  :class="[`tnode--${node.status.toLowerCase()}`, { 'is-target': node.targetNode }]"
                >
                  <div class="tnode-line">
                    <el-icon class="tnode-icon">
                      <CircleCheck v-if="node.status === 'PASS'" />
                      <WarningFilled v-else />
                    </el-icon>
                    <span class="tnode-title">
                      {{ levelLabel(node.quotaLevel) }}（{{ formatCompactRmb(node.availableQuota) }}）
                    </span>
                  </div>
                  <div class="tnode-meta">
                    <span>{{ node.customerName || node.customerId }}</span>
                    <span class="tnode-state">{{ node.targetNode ? '当前目标' : `#${node.quotaId}` }} · {{ statusLabel(node.status) }}</span>
                  </div>
                  <div class="tnode-note" v-if="node.status !== 'PASS'">{{ node.note }}</div>
                </div>
              </div>
            </div>
          </div>

          <div class="sub-block">
            <div class="sub-label">(b) 可行解法推荐</div>
            <div
              v-if="(!result.suggestions || !result.suggestions.length) && !remediationCards.length"
              class="pass-tip-card"
            >
              <el-icon><CircleCheckFilled /></el-icon>
              <span>当前试算全部硬性规则通过，可直接发起正式业务。</span>
            </div>

            <div
              v-for="card in remediationCards"
              :key="card.key"
              class="sol-card sol--coral"
            >
              <span class="sol-tag">{{ card.tag }}</span>
              <div class="sol-title">{{ card.title }}</div>
              <p class="sol-detail">{{ card.detail }}</p>
              <el-button
                type="danger"
                size="small"
                plain
                class="sol-btn-coral"
                @click="applyRemediation(card)"
              >
                {{ card.actionLabel }}
              </el-button>
            </div>

            <div
              v-for="(s, i) in result.suggestions"
              :key="i"
              class="sol-card"
              :class="s.type === 'FILL_AMOUNT' ? 'sol--blue' : 'sol--amber'"
            >
              <span class="sol-tag">
                推荐方案 {{ String.fromCharCode(65 + i) }} · {{ suggestionTypeLabel(s.type) }}
              </span>
              <div class="sol-title">{{ s.title }}</div>
              <p class="sol-detail">{{ s.detail }}</p>
              <el-button
                v-if="s.type === 'FILL_AMOUNT' && s.recommendedAmount"
                type="primary"
                size="small"
                class="sol-btn-blue"
                @click="applyFillAmount(s.recommendedAmount)"
              >
                一键回填
              </el-button>
              <el-button
                v-else-if="s.type === 'SUPPLEMENT_MARGIN' && s.recommendedAmount"
                type="danger"
                size="small"
                plain
                class="sol-btn-coral"
                @click="applySupplementMargin(s.recommendedAmount)"
              >
                {{ s.actionLabel || '一键补充保证金' }}
              </el-button>
              <el-button
                v-else-if="s.type === 'GROUP_TRANSFER'"
                size="small"
                class="sol-btn-amber"
                @click="goTransferPreview"
              >
                发起调剂预演
              </el-button>
            </div>

            <div
              v-for="(item, idx) in rankedNexusActions"
              :key="item.key"
              class="sol-card"
              :class="item.tone === 'amber' ? 'sol--amber' : 'sol--blue'"
            >
              <span class="sol-tag">
                <span class="sol-rank mono-code">{{ idx + 1 }}</span>
                {{ item.tag }}
              </span>
              <div class="sol-title">{{ item.title }}</div>
              <p class="sol-detail">{{ item.detail }}</p>
              <el-button
                size="small"
                :type="item.tone === 'amber' ? 'warning' : 'primary'"
                :plain="item.tone === 'amber'"
                :class="item.tone === 'amber' ? 'sol-btn-amber' : 'sol-btn-blue'"
                @click="runNexusAction(item)"
              >
                {{ item.actionLabel }}
              </el-button>
            </div>
          </div>
        </template>

        <div class="footer-note">
          <el-icon><InfoFilled /></el-icon>
          <span>预检为无副作用试算，不锁定或扣减真实额度</span>
        </div>
      </aside>
    </div>

    <el-drawer
      v-model="simulatorOpen"
      title="情景沙箱推演与临界反推"
      size="min(860px, 92vw)"
      append-to-body
    >
      <ScenarioSimulator />
    </el-drawer>
  </div>
</template>

<script>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getAllCustomers } from '@/api/customer'
import { getProductQuotas } from '@/api/productQuota'
import { preflightCheck } from '@/api/quota'
import { aiContext, setLastPreflightSnapshot } from '@/utils/aiContext'
import ScenarioSimulator from '@/components/ai/ScenarioSimulator.vue'
import QuotaCompositeBar from '@/components/QuotaCompositeBar.vue'

export default {
  name: 'PreflightCheck',
  components: { ScenarioSimulator, QuotaCompositeBar },
  setup() {
    const router = useRouter()
    const loading = ref(false)
    const simulatorOpen = ref(false)
    const customerOptions = ref([])
    const productOptions = ref([])
    const result = ref(null)

    const todayStr = new Date().toISOString().slice(0, 10)

    const defaultForm = () => ({
      customerId: '',
      quotaId: undefined,
      productType: '',
      actionType: 'OCCUPY',
      amount: 1000000,
      termMonths: 12,
      guaranteeMode: '',
      exposureBasis: 'CONFIRMED_ONLY',
      marginAmount: undefined,
      minMarginRatioPct: undefined,
      preOccupy: false
    })

    const form = reactive(defaultForm())

    const selectedProductLabel = computed(() => {
      const match = productOptions.value.find(p => p.productCode === form.productType)
      return match ? `${match.productName} (${match.productCode})` : form.productType
    })

    const snapshotNo = computed(() => {
      if (!result.value) return ''
      return result.value.snapshotNo || result.value.snapshot_no || ''
    })

    const activeExposureBasis = computed(() => {
      return (result.value && (result.value.exposureBasis || result.value.exposureBasisMode)) || form.exposureBasis || 'CONFIRMED_ONLY'
    })

    const toRatioPct = (val) => {
      if (val === null || val === undefined || val === '') return null
      const num = Number(val)
      if (!Number.isFinite(num)) return null
      return num <= 1 && num > 0 ? num * 100 : num
    }

    const marginMetrics = computed(() => {
      if (!result.value) return { visible: false }
      const r = result.value
      const ms = r.mitigantSummary || r.marginSummary || {}
      const amount = Number(r.requestAmount || form.amount || 0)

      const backendActualPct = toRatioPct(
        r.actualMarginRatio !== undefined ? r.actualMarginRatio : (r.marginRatio !== undefined ? r.marginRatio : ms.actualMarginRatio)
      )
      const backendRequiredPct = toRatioPct(
        r.minMarginRatio !== undefined ? r.minMarginRatio : (r.requiredMarginRatio !== undefined ? r.requiredMarginRatio : ms.minMarginRatio)
      )

      const userMargin = form.marginAmount !== undefined && form.marginAmount !== null ? Number(form.marginAmount) : null
      const userRequiredPct = form.minMarginRatioPct !== undefined && form.minMarginRatioPct !== null ? Number(form.minMarginRatioPct) : null

      const requiredPct = backendRequiredPct !== null ? backendRequiredPct : userRequiredPct
      const currentMargin = Number(
        r.marginAmount !== undefined ? r.marginAmount : (ms.confirmedMarginAmount !== undefined ? ms.confirmedMarginAmount : (userMargin !== null ? userMargin : 0))
      )
      const actualPct = backendActualPct !== null
        ? backendActualPct
        : (amount > 0 && userMargin !== null ? (userMargin / amount) * 100 : null)

      if (requiredPct === null && actualPct === null) {
        return { visible: false }
      }

      const safeReqPct = requiredPct !== null ? requiredPct : 0
      const safeActPct = actualPct !== null ? actualPct : 0
      const requiredMargin = Math.ceil(amount * (safeReqPct / 100) * 100) / 100
      const shortfallAmount = Math.max(0, Math.round((requiredMargin - currentMargin) * 100) / 100)
      const isBelow = safeReqPct > 0 && safeActPct + 0.0001 < safeReqPct

      return {
        visible: true,
        actualPct: safeActPct,
        requiredPct: safeReqPct,
        currentMargin,
        requiredMargin,
        shortfallAmount,
        isBelow
      }
    })

    const remediationCards = computed(() => {
      if (!result.value || result.value.verdict !== 'BLOCK') return []
      const cards = []
      const existingTypes = new Set((result.value.suggestions || []).map(s => s.type))

      if (marginMetrics.value.visible && marginMetrics.value.isBelow && marginMetrics.value.shortfallAmount > 0 && !existingTypes.has('SUPPLEMENT_MARGIN')) {
        cards.push({
          key: 'supplement-margin',
          kind: 'SUPPLEMENT_MARGIN',
          tag: '破局建议 · 保证金补足',
          title: `补充保证金 ¥${formatMoney(marginMetrics.value.shortfallAmount)}`,
          detail: `当前保证金比例 ${marginMetrics.value.actualPct.toFixed(2)}% 低于最低阈值 ${marginMetrics.value.requiredPct.toFixed(2)}%，补足至 ¥${formatMoney(marginMetrics.value.requiredMargin)} 后可重新预检。`,
          targetMargin: marginMetrics.value.requiredMargin,
          actionLabel: '一键补足并重新预检'
        })
      }

      if (activeExposureBasis.value === 'CONFIRMED_ONLY') {
        cards.push({
          key: 'switch-with-expected',
          kind: 'SWITCH_BASIS',
          tag: '破局建议 · 口径对比',
          title: '切换为「含预计缓释 WITH_EXPECTED」重算',
          detail: '若存在已批复但在途的缓释/预计保证金，可切换敞口口径对比测算可用差额。',
          actionLabel: '切换口径并重检'
        })
      }

      return cards
    })

    const bottleneckRules = computed(() => {
      const rules = (result.value && Array.isArray(result.value.rules)) ? result.value.rules : []
      const blocks = rules.filter(r => r.status === 'BLOCK')
      if (blocks.length > 0) return blocks
      return rules.filter(r => r.status === 'WARN')
    })

    const bottleneckCount = computed(() => bottleneckRules.value.length)
    const primaryBottleneckRule = computed(() => bottleneckRules.value[0] || null)

    const ghostBarData = computed(() => {
      if (!result.value) return null
      const trace = Array.isArray(result.value.hierarchyTrace) ? result.value.hierarchyTrace : []
      const node = trace.find(n => n.targetNode) || trace[trace.length - 1] || null
      if (!node) return null
      const totalQuota = Number(node.totalQuota ?? node.exposureLimitAmt ?? node.nominalLimit ?? 0)
      const availableQuota = Number(node.availableExposure ?? node.availableQuota ?? 0)
      const frozenQuota = Number(node.frozenQuota ?? 0)
      const mitigantDeducted = Number(node.mitigantDeducted ?? 0)
      const usedQuota = node.usedQuota !== undefined && node.usedQuota !== null
        ? Number(node.usedQuota)
        : Math.max(0, totalQuota - availableQuota - frozenQuota)
      const exposureUsed = node.exposureUsed !== undefined && node.exposureUsed !== null
        ? Number(node.exposureUsed)
        : (node.exposureOccupied !== undefined && node.exposureOccupied !== null ? Number(node.exposureOccupied) : usedQuota)
      if (totalQuota <= 0 && availableQuota <= 0) return null
      return {
        quotaId: node.quotaId,
        level: node.quotaLevel,
        totalQuota: totalQuota || (availableQuota + usedQuota + frozenQuota),
        nominalLimit: node.nominalLimit ?? node.exposureLimitAmt ?? totalQuota,
        usedQuota,
        exposureUsed,
        mitigantDeducted,
        frozenQuota,
        availableQuota,
        ghostAmount: Math.max(0, Number(result.value.requestAmount || form.amount || 0))
      }
    })

    const rankedNexusActions = computed(() => {
      if (!result.value || result.value.verdict === 'PASS') return []
      const actions = []
      const reqAmt = Number(result.value.requestAmount || form.amount || 0)
      const maxPass = result.value.maxPassingAmount !== null && result.value.maxPassingAmount !== undefined
        ? Number(result.value.maxPassingAmount)
        : null
      const existingTypes = new Set((result.value.suggestions || []).map(s => s.type))

      // 1. 错峰分笔（基于真实最大可通过金额）
      if (maxPass !== null && maxPass > 0 && maxPass < reqAmt && !existingTypes.has('FILL_AMOUNT')) {
        const remain = Math.max(0, Math.round((reqAmt - maxPass) * 100) / 100)
        actions.push({
          key: 'nexus-split',
          kind: 'SPLIT_FILL',
          tone: 'blue',
          tag: '错峰分笔',
          title: `首笔回填 ¥${formatMoney(maxPass)}`,
          detail: `当前规则引擎测算最大可通过 ¥${formatMoney(maxPass)}，剩余 ¥${formatMoney(remain)} 建议待释放或增额后再发起。`,
          amount: maxPass,
          actionLabel: '回填首笔并重检'
        })
      }

      // 2. 申请临时限额（携带真实差额跳转审批/额度入口）
      if (result.value.verdict === 'BLOCK' || result.value.verdict === 'WARN') {
        const gap = maxPass !== null && reqAmt > maxPass
          ? Math.round((reqAmt - maxPass) * 100) / 100
          : null
        actions.push({
          key: 'nexus-temp-limit',
          kind: 'TEMP_LIMIT',
          tone: 'amber',
          tag: '临时限额',
          title: gap && gap > 0 ? `申请临时限额补口 ¥${formatMoney(gap)}` : '前往申请临时限额',
          detail: gap && gap > 0
            ? `拟申请金额较当前可通过额度超出 ¥${formatMoney(gap)}，可预填客户与差额发起临时限额审批。`
            : '若确需按全额落地，可携带当前客户与产品要素发起临时限额审批流程。',
          gapAmount: gap,
          actionLabel: '带参前往审批流程'
        })
      }

      return actions
    })

    const runNexusAction = async (item) => {
      if (!item) return
      if (item.kind === 'SPLIT_FILL' && item.amount) {
        await applyFillAmount(item.amount)
      } else if (item.kind === 'TEMP_LIMIT') {
        router.push({
          path: '/approval',
          query: {
            action: 'TEMP_LIMIT',
            customerId: form.customerId || undefined,
            productType: form.productType || undefined,
            amount: item.gapAmount && item.gapAmount > 0 ? String(item.gapAmount) : String(form.amount || '')
          }
        })
      }
    }

    const loadOptions = async () => {
      try {
        const [customers, prodRes] = await Promise.allSettled([
          getAllCustomers(),
          getProductQuotas()
        ])
        if (customers.status === 'fulfilled' && Array.isArray(customers.value)) {
          customerOptions.value = customers.value
          if (!form.customerId && customerOptions.value.length > 0) {
            form.customerId = customerOptions.value[0].customerId
          }
        }
        if (prodRes.status === 'fulfilled' && prodRes.value && Array.isArray(prodRes.value.data)) {
          productOptions.value = prodRes.value.data
        }
      } catch (e) {
        // 下拉数据加载失败不阻塞手动输入
      }
    }

    const setExposureBasis = (basis) => {
      form.exposureBasis = basis
    }

    const setPreOccupy = (val) => {
      form.preOccupy = val
      if (val && form.actionType === 'OCCUPY') {
        form.actionType = 'PRE_OCCUPY'
      } else if (!val && form.actionType === 'PRE_OCCUPY') {
        form.actionType = 'OCCUPY'
      }
    }

    const runCheck = async () => {
      if (!form.customerId && !form.quotaId) {
        ElMessage.warning('请先选择客户编号或输入额度ID')
        return
      }
      if (!form.amount || Number(form.amount) <= 0) {
        ElMessage.warning('请输入大于 0 的试算金额')
        return
      }
      loading.value = true
      try {
        const payload = {
          customerId: form.customerId || undefined,
          quotaId: form.quotaId || undefined,
          productType: form.productType || undefined,
          actionType: form.actionType,
          amount: form.amount,
          termMonths: form.termMonths || undefined,
          guaranteeMode: form.guaranteeMode || undefined,
          exposureBasis: form.exposureBasis,
          marginAmount: form.marginAmount !== undefined && form.marginAmount !== null ? form.marginAmount : undefined,
          minMarginRatio: form.minMarginRatioPct !== undefined && form.minMarginRatioPct !== null ? Number((form.minMarginRatioPct / 100).toFixed(4)) : undefined,
          preOccupy: form.actionType === 'PRE_OCCUPY' ? true : form.preOccupy
        }
        const res = await preflightCheck(payload)
        result.value = res.data || null
        setLastPreflightSnapshot(payload, res.data)
      } catch (err) {
        ElMessage.error(err?.message || '预检试算请求失败')
      } finally {
        loading.value = false
      }
    }

    const applyFillAmount = async (amt) => {
      form.amount = Number(amt)
      ElMessage.success(`已回填推荐金额 ¥${formatMoney(amt)}，正在重新试算`)
      await runCheck()
    }

    const applySupplementMargin = async (targetMargin) => {
      form.marginAmount = Number(Number(targetMargin).toFixed(2))
      ElMessage.success(`已回填目标保证金 ¥${formatMoney(form.marginAmount)}，正在重新预检`)
      await runCheck()
    }

    const applyRemediation = async (card) => {
      if (card.kind === 'SUPPLEMENT_MARGIN') {
        await applySupplementMargin(card.targetMargin)
      } else if (card.kind === 'SWITCH_BASIS') {
        form.exposureBasis = 'WITH_EXPECTED'
        ElMessage.info('已切换为「含预计缓释 WITH_EXPECTED」口径，正在重新预检')
        await runCheck()
      }
    }

    const goTransferPreview = () => {
      router.push('/quota')
    }

    const notifySnapshotFallback = () => {
      if (!snapshotNo.value) {
        ElMessage.info('后端暂未返回 snapshotNo，已使用本地时间戳生成核对单')
      }
    }

    const escapeHtml = (val) => String(val ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;')

    const triggerDownload = (content, mimeType, filename) => {
      const blob = new Blob([content], { type: mimeType })
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = filename
      a.click()
      URL.revokeObjectURL(url)
    }

    const exportRefTag = () => snapshotNo.value || `${todayStr}-${Date.now().toString(36).slice(-4).toUpperCase()}`

    const exportReport = () => {
      if (!result.value) return
      notifySnapshotFallback()
      const rows = [
        ['快照号', snapshotNo.value || '未返回（待 PR-4 接入）', '敞口口径', activeExposureBasis.value, '结论', result.value.verdict],
        ['客户', result.value.customerName || result.value.customerId, '产品', result.value.productName || result.value.productType, '金额', result.value.requestAmount || form.amount],
        [],
        ['规则项', '当前真实数据', '规则阈值/来源', '试算后结果', '结论', '说明'],
        ...(result.value.rules || []).map(r => [
          r.ruleName,
          r.currentValue,
          r.thresholdAndSource,
          r.projectedValue,
          statusLabel(r.status),
          r.message
        ])
      ]
      const csv = '\uFEFF' + rows.map(row => row.map(cell => `"${String(cell ?? '').replace(/"/g, '""')}"`).join(',')).join('\n')
      triggerDownload(csv, 'text/csv;charset=utf-8;', `preflight-check-${exportRefTag()}.csv`)
    }

    const exportJsonReport = () => {
      if (!result.value) return
      notifySnapshotFallback()
      const payload = {
        exportedAt: new Date().toISOString(),
        snapshotNo: snapshotNo.value || null,
        snapshotNotice: snapshotNo.value ? null : '后端尚未返回 snapshotNo（待 PR-4 接入）',
        exposureBasis: activeExposureBasis.value,
        request: {
          customerId: form.customerId || null,
          quotaId: form.quotaId || null,
          productType: form.productType || null,
          actionType: form.actionType,
          amount: form.amount,
          marginAmount: form.marginAmount ?? null,
          minMarginRatio: form.minMarginRatioPct !== undefined && form.minMarginRatioPct !== null ? Number((form.minMarginRatioPct / 100).toFixed(4)) : null
        },
        marginComparison: marginMetrics.value.visible ? marginMetrics.value : null,
        result: result.value
      }
      triggerDownload(JSON.stringify(payload, null, 2), 'application/json;charset=utf-8;', `preflight-check-${exportRefTag()}.json`)
    }

    const exportPrintableHtml = () => {
      if (!result.value) return
      notifySnapshotFallback()
      const r = result.value
      const refId = snapshotNo.value || `LOCAL-${todayStr}`
      const rulesHtml = (r.rules || []).map(item => `
        <tr>
          <td><strong>${escapeHtml(item.ruleName)}</strong><div style="font-size:11px;color:#64748b;margin-top:2px;">${escapeHtml(item.message)}</div></td>
          <td>${escapeHtml(item.currentValue)}</td>
          <td>${escapeHtml(item.thresholdAndSource)}</td>
          <td>${escapeHtml(item.projectedValue)}</td>
          <td>${escapeHtml(statusLabel(item.status))}</td>
        </tr>`).join('')
      const marginHtml = marginMetrics.value.visible
        ? `<div style="margin:14px 0;padding:12px 14px;border:1px solid ${marginMetrics.value.isBelow ? '#fecaca' : '#a7f3d0'};background:${marginMetrics.value.isBelow ? '#fef2f2' : '#ecfdf5'};border-radius:8px;">
            <strong>最低保证金比例对比：</strong>
            实际 ${marginMetrics.value.actualPct.toFixed(2)}% / 最低要求 ${marginMetrics.value.requiredPct.toFixed(2)}%
            ${marginMetrics.value.isBelow ? `（缺口 ¥${formatMoney(marginMetrics.value.shortfallAmount)}）` : '（达标）'}
          </div>`
        : ''
      const html = `<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<title>UQMS 预检核对单 - ${escapeHtml(refId)}</title>
<style>
  body { font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Microsoft YaHei', sans-serif; color: #0f172a; margin: 28px; line-height: 1.5; }
  h1 { font-size: 20px; margin: 0 0 6px; }
  .meta { font-size: 12px; color: #475569; margin-bottom: 16px; }
  .verdict { padding: 12px 16px; border-radius: 8px; border: 1px solid #cbd5e1; background: #f8fafc; margin-bottom: 14px; }
  table { width: 100%; border-collapse: collapse; font-size: 12px; margin-top: 10px; }
  th, td { border: 1px solid #e2e8f0; padding: 8px 10px; text-align: left; vertical-align: top; }
  th { background: #f8fafc; color: #334155; }
  .print-btn { margin-bottom: 14px; padding: 6px 14px; border: 1px solid #2563eb; background: #2563eb; color: #fff; border-radius: 6px; cursor: pointer; }
  @media print { .print-btn { display: none; } }
</style>
</head>
<body>
  <button class="print-btn" onclick="window.print()">打印 / 另存为 PDF</button>
  <h1>UQMS 业务前试算与规则预检核对单</h1>
  <div class="meta">
    快照号：${escapeHtml(snapshotNo.value || '后端暂未返回（使用本地时间戳留痕）')} ｜ 导出时间：${escapeHtml(new Date().toLocaleString('zh-CN'))} ｜ 敞口口径：${escapeHtml(exposureBasisLabel(activeExposureBasis.value))}
  </div>
  <div class="verdict">
    <div><strong>预检结论：</strong>${escapeHtml(statusLabel(r.verdict) || r.verdict)} — ${escapeHtml(r.summary)}</div>
    <div style="font-size:12px;color:#475569;margin-top:4px;">
      客户：${escapeHtml(r.customerName || r.customerId)} ｜ 产品：${escapeHtml(r.productName || r.productType)} ｜ 拟申请金额：¥${formatMoney(r.requestAmount || form.amount)}
    </div>
  </div>
  ${marginHtml}
  <table>
    <thead><tr><th>规则项</th><th>当前真实数据</th><th>规则阈值 / 来源</th><th>试算后结果</th><th>结论</th></tr></thead>
    <tbody>${rulesHtml}</tbody>
  </table>
</body>
</html>`
      triggerDownload(html, 'text/html;charset=utf-8;', `preflight-checklist-${exportRefTag()}.html`)
    }

    const resetForm = () => {
      Object.assign(form, defaultForm())
      if (customerOptions.value.length > 0) {
        form.customerId = customerOptions.value[0].customerId
      }
      result.value = null
    }

    const formatMoney = (val) => {
      const num = Number(val || 0)
      return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    }

    const formatCompactRmb = (val) => {
      const num = Number(val || 0)
      if (Math.abs(num) >= 100000000) return `¥${(num / 100000000).toFixed(2)}亿`
      if (Math.abs(num) >= 10000) return `¥${(num / 10000).toFixed(2)}万`
      return `¥${formatMoney(num)}`
    }

    const statusLabel = (s) => ({ PASS: '通过', WARN: '需关注', BLOCK: '阻断' }[s] || s)
    const levelLabel = (l) => ({ GROUP: '集团总额度', CUSTOMER: '客户授信', PRODUCT: '子额度' }[l] || l || '额度')
    const exposureBasisLabel = (b) => ({ CONFIRMED_ONLY: '仅实缴', WITH_EXPECTED: '含预计缓释' }[b] || b)
    const suggestionTypeLabel = (t) => ({
      FILL_AMOUNT: '调减金额',
      GROUP_TRANSFER: '额度调剂',
      CONFIG: '规则配置',
      STATUS: '状态恢复',
      SUPPLEMENT_MARGIN: '补充保证金',
      GUARANTEE: '补充担保',
      TERM: '期限调整'
    }[t] || '调整建议')

    const consumePendingFill = async () => {
      const amt = aiContext.pendingFillAmount
      if (amt !== null && amt !== undefined && Number(amt) > 0) {
        aiContext.pendingFillAmount = null
        await applyFillAmount(amt)
      }
    }

    watch(
      () => aiContext.pendingFillAmount,
      () => {
        consumePendingFill()
      }
    )

    onMounted(async () => {
      await loadOptions()
      await consumePendingFill()
    })

    return {
      loading,
      simulatorOpen,
      todayStr,
      customerOptions,
      productOptions,
      selectedProductLabel,
      form,
      result,
      snapshotNo,
      activeExposureBasis,
      marginMetrics,
      remediationCards,
      bottleneckCount,
      primaryBottleneckRule,
      ghostBarData,
      rankedNexusActions,
      runNexusAction,
      setExposureBasis,
      setPreOccupy,
      runCheck,
      applyFillAmount,
      applySupplementMargin,
      applyRemediation,
      goTransferPreview,
      exportReport,
      exportJsonReport,
      exportPrintableHtml,
      resetForm,
      formatMoney,
      formatCompactRmb,
      statusLabel,
      levelLabel,
      exposureBasisLabel,
      suggestionTypeLabel
    }
  }
}
</script>

<style scoped>
.preflight-page {
  max-width: 1520px;
  margin: 0 auto;
  color: var(--text, #0B1221);
}

.pf-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}

.pf-title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.pf-title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--text, #0B1221);
}

.pf-mode-badge {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 999px;
  background: var(--track, #E9EDF2);
  border: 1px solid var(--border, #E5E8EE);
  color: var(--muted, #5A6577);
  font-size: 12px;
  font-weight: 600;
}

.pf-subtitle {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: var(--muted, #5A6577);
}

.pf-header-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.pf-meta-pill {
  display: inline-flex;
  align-items: center;
  padding: 5px 12px;
  border-radius: 999px;
  background: rgba(29, 78, 216, 0.10);
  border: 1px solid rgba(29, 78, 216, 0.28);
  color: var(--exposure-solid, #1D4ED8);
  font-size: 12px;
  font-weight: 600;
}

/* 平衡三栏桌面布局 */
.workbench-grid {
  display: grid;
  grid-template-columns: minmax(244px, 268px) minmax(0, 1fr) minmax(240px, 264px);
  gap: 14px;
  align-items: start;
}

@media (max-width: 1360px) {
  .workbench-grid {
    grid-template-columns: 272px minmax(0, 1fr);
  }
  .pane-right {
    grid-column: 1 / -1;
  }
}

@media (max-width: 860px) {
  .workbench-grid {
    grid-template-columns: 1fr;
  }
}

.pf-card {
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--border, #E5E8EE);
  border-radius: 12px;
  padding: 16px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
  box-sizing: border-box;
  min-width: 0;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 14px;
}

.card-title-wrap {
  display: flex;
  align-items: center;
  gap: 7px;
}

.card-icon {
  color: var(--exposure-solid, #1D4ED8);
  font-size: 16px;
}

.card-head h3 {
  margin: 0;
  font-size: 14.5px;
  font-weight: 700;
  color: var(--text, #0B1221);
}

.head-hint-icon {
  color: var(--muted, #5A6577);
  font-size: 15px;
  cursor: help;
}

.card-sub {
  margin: 3px 0 0 23px;
  font-size: 12px;
  color: var(--muted, #5A6577);
}

.pf-form :deep(.el-form-item) {
  margin-bottom: 14px;
}

.pf-form :deep(.el-form-item__label) {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text, #0B1221);
  line-height: 1.4;
  margin-bottom: 5px;
  padding: 0;
}

.field-caption {
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--muted, #5A6577);
  line-height: 1.3;
}

.wan-hint {
  color: var(--exposure-solid, #1D4ED8);
  font-weight: 500;
}

.opt-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.opt-code { color: var(--muted, #5A6577); font-size: 11.5px; }
.opt-on { color: var(--mitigation-solid, #0F766E); font-size: 11.5px; }
.opt-off { color: var(--danger, #DC2626); font-size: 11.5px; }

.amount-input :deep(input) {
  text-align: left;
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: var(--text, #0B1221);
}

.form-row-split {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 104px;
  gap: 10px;
}

.seg-toggle {
  display: grid;
  grid-template-columns: 1fr 1fr;
  width: 100%;
  background: var(--track, #E9EDF2);
  border-radius: 8px;
  padding: 3px;
  border: 1px solid var(--border, #E5E8EE);
  height: 32px;
}

.seg-toggle button {
  border: none;
  background: transparent;
  border-radius: 6px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--muted, #5A6577);
  cursor: pointer;
  transition: all 140ms ease;
}

.seg-toggle button.is-active {
  background: var(--surface, #FFFFFF);
  color: var(--text, #0B1221);
  font-weight: 600;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.08);
}

.readonly-date :deep(.el-input__wrapper) {
  background: var(--bg, #F7F8FA);
}

.form-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  width: 100%;
  box-sizing: border-box;
}

.form-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.btn-run {
  flex: 1;
  min-width: 0;
  font-weight: 600;
  background: var(--exposure-solid, #1D4ED8);
  border-color: var(--exposure-solid, #1D4ED8);
}

.btn-reset {
  flex-shrink: 0;
  border-color: var(--border, #E5E8EE);
  color: var(--muted, #5A6577);
}

/* 中栏 */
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

/* 结论横幅 */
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

.verdict-content {
  flex: 1;
  min-width: 0;
}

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
.verdict--warn .verdict-pill { background: rgba(217, 119, 6, 0.16); color: var(--warn, #D97706); }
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

.verdict-links {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
}

.link-btn {
  border: none;
  background: transparent;
  padding: 0;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--exposure-solid, #1D4ED8);
  cursor: pointer;
}

.link-btn:hover { text-decoration: underline; }
.link-sep { color: var(--border, #E5E8EE); font-size: 12px; }

/* 对账明细表 */
.recon-card {
  padding: 18px 0 0;
  overflow: hidden;
}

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
}

.table-scroll {
  overflow-x: auto;
}

.recon-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12.5px;
  table-layout: auto;
}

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

.recon-table tr:last-child td {
  border-bottom: none;
}

.row--block td { background: rgba(220, 38, 38, 0.12); }
.row--warn td { background: rgba(217, 119, 6, 0.12); }
.row--pass td { background: var(--surface, #FFFFFF); }
.row--pass:hover td { background: var(--bg, #F7F8FA); }

.rule-name {
  font-weight: 600;
  color: var(--text, #0B1221);
}

.rule-msg {
  font-size: 11.5px;
  color: var(--muted, #5A6577);
  margin-top: 3px;
  line-height: 1.4;
}

.tabular { font-variant-numeric: tabular-nums; }
.cell-strong { font-weight: 600; color: var(--text, #0B1221); }
.cell-muted { font-size: 12.5px; color: var(--muted, #5A6577); }
.cell-proj { font-weight: 500; color: var(--text, #0B1221); }
.col-status { white-space: nowrap; }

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

.pill--pass { background: rgba(15, 118, 110, 0.12); color: var(--mitigation-solid, #0F766E); }
.pill--warn { background: rgba(217, 119, 6, 0.12); color: var(--warn, #D97706); }
.pill--block { background: rgba(220, 38, 38, 0.12); color: var(--danger, #DC2626); }

/* 右栏 */
.right-placeholder {
  font-size: 12.5px;
  color: var(--muted, #5A6577);
  line-height: 1.65;
  padding: 18px 0;
}

.sub-block {
  margin-bottom: 16px;
}

.sub-label {
  font-size: 12px;
  font-weight: 700;
  color: var(--text, #0B1221);
  margin-bottom: 10px;
}

.tree-wrap {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.tree-step {
  position: relative;
}

.tree-elbow {
  position: absolute;
  left: 6px;
  top: -8px;
  width: 10px;
  height: 22px;
  border-left: 1.5px dashed var(--border, #E5E8EE);
  border-bottom: 1.5px dashed var(--border, #E5E8EE);
  border-bottom-left-radius: 6px;
}

.tree-node {
  border-radius: 10px;
  padding: 9px 11px;
  border: 1px solid var(--border, #E5E8EE);
  background: var(--bg, #F7F8FA);
}

.tnode--pass {
  background: rgba(15, 118, 110, 0.12);
  border-color: rgba(15, 118, 110, 0.30);
}
.tnode--warn {
  background: rgba(217, 119, 6, 0.12);
  border-color: rgba(217, 119, 6, 0.32);
}
.tnode--block {
  background: rgba(220, 38, 38, 0.12);
  border-color: rgba(220, 38, 38, 0.38);
}

.tnode-line {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--text, #0B1221);
}

.tnode--pass .tnode-icon { color: var(--mitigation-solid, #0F766E); }
.tnode--warn .tnode-icon { color: var(--warn, #D97706); }
.tnode--block .tnode-icon { color: var(--danger, #DC2626); }

.tnode-meta {
  display: flex;
  justify-content: space-between;
  gap: 6px;
  margin-top: 3px;
  font-size: 11px;
  color: var(--muted, #5A6577);
}

.tnode-state {
  font-weight: 600;
  white-space: nowrap;
}

.tnode-note {
  margin-top: 4px;
  font-size: 11px;
  color: var(--danger, #DC2626);
}

.pass-tip-card {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 12px;
  border-radius: 10px;
  background: rgba(15, 118, 110, 0.12);
  border: 1px solid rgba(15, 118, 110, 0.30);
  color: var(--mitigation-solid, #0F766E);
  font-size: 12.5px;
  line-height: 1.5;
}

.sol-card {
  border-radius: 10px;
  padding: 12px;
  margin-bottom: 10px;
  border: 1px solid transparent;
}

.sol--blue {
  background: rgba(29, 78, 216, 0.10);
  border-color: rgba(29, 78, 216, 0.28);
}
.sol--amber {
  background: rgba(217, 119, 6, 0.12);
  border-color: rgba(217, 119, 6, 0.32);
}

.sol-tag {
  display: inline-block;
  font-size: 10.5px;
  font-weight: 700;
  padding: 2px 7px;
  border-radius: 999px;
  margin-bottom: 6px;
}

.sol--blue .sol-tag { background: rgba(29, 78, 216, 0.14); color: var(--exposure-solid, #1D4ED8); }
.sol--amber .sol-tag { background: rgba(217, 119, 6, 0.16); color: var(--warn, #D97706); }

.sol-title {
  font-size: 13px;
  font-weight: 700;
  color: var(--text, #0B1221);
  margin-bottom: 4px;
}

.sol-detail {
  margin: 0 0 10px;
  font-size: 12px;
  color: var(--muted, #5A6577);
  line-height: 1.5;
}

.sol-btn-blue {
  background: var(--exposure-solid, #1D4ED8);
  border-color: var(--exposure-solid, #1D4ED8);
  font-weight: 600;
}

.sol-btn-amber {
  background: var(--surface, #FFFFFF);
  border-color: var(--warn, #D97706);
  color: var(--warn, #D97706);
  font-weight: 600;
}

.sol-btn-amber:hover {
  background: rgba(217, 119, 6, 0.16);
  border-color: var(--warn, #D97706);
  color: var(--warn, #D97706);
}

.footer-note {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 14px;
  padding: 9px 11px;
  border-radius: 8px;
  background: var(--bg, #F7F8FA);
  border: 1px solid var(--border, #E5E8EE);
  font-size: 11.5px;
  color: var(--muted, #5A6577);
}

/* Batch 1 PR-7: 敞口口径、保证金比例对比条、破局建议与核对单导出 */
.form-row-margin {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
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

.snapshot-meta-line {
  margin-top: 6px;
}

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
  flex-wrap: wrap;
}

.export-label {
  font-size: 12px;
  color: var(--muted, #5A6577);
}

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

.margin-bar-card {
  padding: 14px 18px;
}

.margin-bar-card.is-below {
  border-color: rgba(220, 38, 38, 0.35) !important;
  background: var(--surface, #FFFFFF);
}

.margin-bar-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.margin-bar-head h3 {
  margin: 0;
  font-size: 13.5px;
  font-weight: 700;
  color: var(--text, #0B1221);
}

.icon-danger {
  color: var(--danger, #DC2626) !important;
}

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
}

.text-danger {
  color: var(--danger, #DC2626) !important;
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

.sol--coral {
  background: rgba(220, 38, 38, 0.12);
  border-color: rgba(220, 38, 38, 0.35);
}

.sol--coral .sol-tag {
  background: rgba(220, 38, 38, 0.16);
  color: var(--danger, #DC2626);
}

.sol-btn-coral {
  font-weight: 600;
}

.opt-code {
  font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace;
}
.margin-stats-row b,
.max-pass-chip b {
  font-variant-numeric: tabular-nums;
}

/* NEXUS 三栏强化：幽灵预演卡、规则码、唯一/首要卡点、AI 解读卡 */
.mono-code {
  font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace;
}

.ghost-bar-card {
  padding: 14px 18px;
}

.ghost-bar-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.ghost-bar-head h3 {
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

.ghost-bar-foot b {
  color: var(--text, #0B1221);
}

.rule-name-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.rule-code {
  font-size: 10.5px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--track, #E9EDF2);
  border: 1px solid var(--border, #E5E8EE);
  color: var(--muted, #5A6577);
}

.row--bottleneck td:first-child {
  box-shadow: inset 3px 0 0 var(--danger, #DC2626);
}

.row--warn.row--bottleneck td:first-child {
  box-shadow: inset 3px 0 0 var(--warn, #D97706);
}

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
  color: var(--warn, #D97706);
}

.ai-bottleneck-card {
  padding: 12px;
  border-radius: 10px;
  border: 1px solid var(--ai-border, rgba(124, 58, 237, 0.28));
  background: var(--ai-bg, rgba(124, 58, 237, 0.08));
}

.ai-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}

.ai-card-title {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--ai, #7C3AED);
}

.ai-truth-pill {
  font-size: 10px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--border, #E5E8EE);
  color: var(--muted, #5A6577);
}

.ai-card-body {
  margin: 0;
  font-size: 12px;
  line-height: 1.55;
  color: var(--text, #0B1221);
}

.ai-card-sources {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.src-chip {
  font-size: 10px;
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--border, #E5E8EE);
  color: var(--muted, #5A6577);
}

.sol-rank {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 15px;
  height: 15px;
  border-radius: 4px;
  background: var(--surface, #FFFFFF);
  margin-right: 4px;
  font-size: 10px;
}
</style>
