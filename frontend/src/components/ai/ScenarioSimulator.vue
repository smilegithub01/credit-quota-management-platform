<template>
  <section class="scenario-simulator" aria-label="额度情景沙箱测算器">
    <!-- 顶部沙箱标识条 -->
    <div class="ss-banner">
      <div class="ss-banner-left">
        <span class="ss-sandbox-dot" aria-hidden="true"></span>
        <span>沙箱测算模式 · 调整不会影响真实授信额度</span>
      </div>
      <div class="ss-banner-actions">
        <el-button size="small" @click="resetScenario">重置基准</el-button>
      </div>
    </div>

    <!-- 基准加载/空态 -->
    <div v-if="loadingBaseline" class="ss-loading">正在读取实时基准快照…</div>
    <div v-else-if="baselineError" class="ss-error-bar">
      <span>{{ baselineError }}</span>
      <el-button size="small" type="primary" link @click="fetchLiveBaseline">重试</el-button>
    </div>

    <template v-else-if="hasBaseline">
      <!-- 基准只读锁定条 -->
      <div class="ss-baseline-bar">
        <span class="ss-baseline-tag">基准（只读锁定）</span>
        <span class="ss-baseline-item">总额 <b class="tabular">{{ formatCompactRmb(baseSnapshot.totalQuota) }}</b></span>
        <span class="ss-baseline-item">已用 <b class="tabular">{{ formatCompactRmb(baseSnapshot.usedQuota) }}</b></span>
        <span class="ss-baseline-item">可用 <b class="tabular">{{ formatCompactRmb(baseSnapshot.availableQuota) }}</b></span>
        <span class="ss-baseline-item">使用率 <b class="tabular">{{ baseSnapshot.usageRate.toFixed(1) }}%</b></span>
      </div>

      <!-- 模式切换：正向测算 / 临界反推 -->
      <div class="ss-tabs">
        <button
          type="button"
          class="ss-tab"
          :class="{ 'is-active': activeTab === 'forward' }"
          @click="activeTab = 'forward'"
        >
          正向情景推演
        </button>
        <button
          type="button"
          class="ss-tab"
          :class="{ 'is-active': activeTab === 'reverse' }"
          @click="activeTab = 'reverse'"
        >
          临界反推
        </button>
      </div>

      <!-- 正向测算 -->
      <div v-show="activeTab === 'forward'" class="ss-card">
        <div class="ss-controls-grid">
          <div class="ss-control">
            <div class="ss-control-head">
              <label>授信总额变动（%）</label>
              <el-input-number
                v-model="totalDeltaPct"
                :min="-50"
                :max="50"
                :step="1"
                size="small"
                controls-position="right"
              />
            </div>
            <el-slider v-model="totalDeltaPct" :min="-50" :max="50" :step="1" :format-tooltip="(v) => `${v > 0 ? '+' : ''}${v}%`" />
            <div class="ss-scale-row"><span>-50%</span><span>基准 0%</span><span>+50%</span></div>
          </div>

          <div class="ss-control">
            <div class="ss-control-head">
              <label>新增 / 压降用信（万元）</label>
              <el-input-number
                v-model="usedDeltaWan"
                :min="usedSliderMinWan"
                :max="usedSliderMaxWan"
                :step="100"
                size="small"
                controls-position="right"
              />
            </div>
            <el-slider
              v-model="usedDeltaWan"
              :min="usedSliderMinWan"
              :max="usedSliderMaxWan"
              :step="usedSliderStepWan"
              :format-tooltip="(v) => `${v > 0 ? '+' : ''}${v} 万`"
            />
            <div class="ss-scale-row">
              <span>{{ usedSliderMinWan }} 万</span>
              <span>0</span>
              <span>+{{ usedSliderMaxWan }} 万</span>
            </div>
          </div>
        </div>

        <div class="ss-fine-row">
          <span class="ss-fine-label">总额附加微调（万元）：</span>
          <el-input-number
            v-model="totalDeltaWan"
            :step="100"
            size="small"
            controls-position="right"
          />
        </div>

        <!-- 超额告警条 -->
        <div v-if="forwardResult.overLimit" class="ss-overlimit-bar">
          已超出测算授信总额，超额金额：<b class="tabular">{{ formatCompactRmb(forwardResult.overLimitAmount) }}</b>（沙箱压力告警，未报错中断）
        </div>
        <div v-else-if="forwardResult.clamped" class="ss-clamp-bar">
          输入触及安全边界，已自动钳制总额 ≥ ¥0.01、已用 ≥ ¥0.00。
        </div>

        <!-- 实时 KPI 结果卡 -->
        <div class="ss-kpi-grid">
          <div class="ss-kpi">
            <span class="ss-kpi-label">测算总额</span>
            <b class="ss-kpi-val tabular">{{ formatCompactRmb(forwardResult.totalQuota) }}</b>
            <span class="ss-delta" :class="`dir--${forwardResult.arrows.total}`">
              {{ arrowGlyph(forwardResult.arrows.total) }} {{ formatDelta(forwardResult.deltas.totalDelta) }}
            </span>
          </div>
          <div class="ss-kpi">
            <span class="ss-kpi-label">测算已用</span>
            <b class="ss-kpi-val tabular">{{ formatCompactRmb(forwardResult.usedQuota) }}</b>
            <span class="ss-delta" :class="`dir--${forwardResult.arrows.used}`">
              {{ arrowGlyph(forwardResult.arrows.used) }} {{ formatDelta(forwardResult.deltas.usedDelta) }}
            </span>
          </div>
          <div class="ss-kpi">
            <span class="ss-kpi-label">测算可用</span>
            <b class="ss-kpi-val tabular">{{ formatCompactRmb(forwardResult.availableQuota) }}</b>
            <span class="ss-delta" :class="`dir--${forwardResult.arrows.available}`">
              {{ arrowGlyph(forwardResult.arrows.available) }} {{ formatDelta(forwardResult.deltas.availableDelta) }}
            </span>
          </div>
          <div class="ss-kpi">
            <span class="ss-kpi-label">整体使用率</span>
            <b class="ss-kpi-val tabular">{{ forwardResult.usageRate.toFixed(1) }}%</b>
            <span class="ss-delta" :class="`dir--${forwardResult.arrows.rate}`">
              {{ arrowGlyph(forwardResult.arrows.rate) }} {{ formatDelta(forwardResult.deltas.rateDelta, 'percent') }}
            </span>
          </div>
        </div>

        <!-- 风险水位条 -->
        <div class="ss-waterline">
          <div class="ss-wl-head">
            <span>风险水位线（{{ thresholds.NORMAL_MAX }}% 关注 / {{ thresholds.WARN_MAX }}% 预警）</span>
            <span class="ss-wl-badge" :class="`wl--${forwardResult.waterline.level}`">
              {{ forwardResult.waterline.label }} · {{ forwardResult.usageRate.toFixed(1) }}%
            </span>
          </div>
          <div class="ss-wl-track">
            <div
              class="ss-wl-fill"
              :class="`wl--${forwardResult.waterline.level}`"
              :style="{ width: `${Math.min(100, Math.max(0, forwardResult.usageRate))}%` }"
            ></div>
            <span class="ss-wl-mark" :style="{ left: `${thresholds.NORMAL_MAX}%` }"></span>
            <span class="ss-wl-mark is-warn" :style="{ left: `${thresholds.WARN_MAX}%` }"></span>
          </div>
        </div>
      </div>

      <!-- 临界反推 -->
      <div v-show="activeTab === 'reverse'" class="ss-card">
        <div class="ss-rev-top">
          <div class="ss-rev-group">
            <span class="ss-rev-label">固定项</span>
            <div class="ss-seg">
              <button
                type="button"
                :class="{ 'is-active': reverseFixed === 'total' }"
                @click="reverseFixed = 'total'"
              >
                固定总额（反推用信空间）
              </button>
              <button
                type="button"
                :class="{ 'is-active': reverseFixed === 'used' }"
                @click="reverseFixed = 'used'"
              >
                固定已用（反推授信上限）
              </button>
            </div>
          </div>

          <div class="ss-rev-group">
            <span class="ss-rev-label">目标使用率</span>
            <div class="ss-quick-rates">
              <button
                v-for="r in [30, 60, 80]"
                :key="r"
                type="button"
                class="ss-rate-chip"
                :class="{ 'is-active': Number(reverseTargetRate) === r }"
                @click="reverseTargetRate = r"
              >
                {{ r }}%
              </button>
              <el-input-number
                v-model="reverseTargetRate"
                :min="1"
                :max="150"
                :step="1"
                size="small"
                controls-position="right"
                style="width: 100px"
              />
            </div>
          </div>
        </div>

        <div class="ss-rev-result">
          <div class="ss-rev-main">
            <small v-if="reverseFixed === 'total'">达到 {{ reverseResult.targetRate }}% 水位时的目标已用额度</small>
            <small v-else>达到 {{ reverseResult.targetRate }}% 水位所需的授信总额上限</small>
            <b class="tabular">
              {{ formatCompactRmb(reverseFixed === 'total' ? reverseResult.usedQuota : reverseResult.totalQuota) }}
            </b>
            <span class="ss-wl-badge" :class="`wl--${reverseResult.waterline.level}`">
              {{ reverseResult.waterline.label }}
            </span>
          </div>
          <div class="ss-rev-meta">
            <span v-if="reverseFixed === 'total'">
              较基准可{{ reverseResult.deltaUsedAmount >= 0 ? '新增' : '需压降' }}用信：
              <b class="tabular">{{ formatCompactRmb(Math.abs(reverseResult.deltaUsedAmount)) }}</b>
            </span>
            <span v-else>
              较基准授信{{ reverseResult.deltaTotalAmount >= 0 ? '需补充' : '可压降' }}：
              <b class="tabular">{{ formatCompactRmb(Math.abs(reverseResult.deltaTotalAmount)) }}</b>
            </span>
            <span>反推后可用：<b class="tabular">{{ formatCompactRmb(reverseResult.availableQuota) }}</b></span>
          </div>
          <div class="ss-rev-actions">
            <el-button size="small" type="primary" plain @click="applyReverseToForward">
              应用到正向测算
            </el-button>
          </div>
        </div>
      </div>

      <!-- 方案对比（sessionStorage） -->
      <div class="ss-card ss-compare-card">
        <div class="ss-compare-head">
          <div class="ss-compare-title">
            <b>方案横向对比</b>
            <span class="ss-tag-sandbox">沙箱测算，未写入台账</span>
          </div>
          <div class="ss-compare-btns">
            <el-button size="small" @click="savePlan('A')">保存为方案 A</el-button>
            <el-button size="small" @click="savePlan('B')">保存为方案 B</el-button>
            <el-button v-if="planA || planB" size="small" link @click="clearPlans">清空</el-button>
            <el-button
              size="small"
              type="primary"
              :loading="aiLoading"
              @click="explainDiffWithAi"
            >
              AI 解读差异
            </el-button>
          </div>
        </div>

        <div class="ss-table-wrap">
          <table class="ss-table">
            <thead>
              <tr>
                <th>指标</th>
                <th>基准（锁定）</th>
                <th>方案 A</th>
                <th>方案 B</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td>授信总额</td>
                <td class="tabular">{{ formatCompactRmb(baseSnapshot.totalQuota) }}</td>
                <td class="tabular">{{ planA ? formatCompactRmb(planA.totalQuota) : '未保存' }}</td>
                <td class="tabular">{{ planB ? formatCompactRmb(planB.totalQuota) : '未保存' }}</td>
              </tr>
              <tr>
                <td>已用额度</td>
                <td class="tabular">{{ formatCompactRmb(baseSnapshot.usedQuota) }}</td>
                <td class="tabular">{{ planA ? formatCompactRmb(planA.usedQuota) : '未保存' }}</td>
                <td class="tabular">{{ planB ? formatCompactRmb(planB.usedQuota) : '未保存' }}</td>
              </tr>
              <tr>
                <td>可用额度</td>
                <td class="tabular">{{ formatCompactRmb(baseSnapshot.availableQuota) }}</td>
                <td class="tabular">{{ planA ? formatCompactRmb(planA.availableQuota) : '未保存' }}</td>
                <td class="tabular">{{ planB ? formatCompactRmb(planB.availableQuota) : '未保存' }}</td>
              </tr>
              <tr>
                <td>使用率 / 水位</td>
                <td class="tabular">{{ baseSnapshot.usageRate.toFixed(1) }}%（{{ baseSnapshot.waterline.label }}）</td>
                <td class="tabular">{{ planA ? `${planA.usageRate.toFixed(1)}%（${planA.waterline.label}）` : '未保存' }}</td>
                <td class="tabular">{{ planB ? `${planB.usageRate.toFixed(1)}%（${planB.waterline.label}）` : '未保存' }}</td>
              </tr>
            </tbody>
          </table>
        </div>

        <!-- AI 解读差异结果（基于确定性计算快照） -->
        <div v-if="aiExplanation || aiLoading" class="ss-ai-box">
          <div class="ss-ai-head">
            <span>差异解读（基于上方确定性快照，未让模型心算）</span>
            <SourceBadge v-if="aiSourceMeta" :source-meta="aiSourceMeta" @retry="explainDiffWithAi" />
          </div>
          <div v-if="aiLoading && !aiExplanation" class="ss-ai-pending">正在生成解读…</div>
          <RichAiText v-else :content="aiExplanation" :snapshot-at="baseSnapshot.snapshotAt" />
        </div>
      </div>
    </template>
  </section>
</template>

<script>
import { ref, computed, watch, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getDashboardSummary } from '@/api/dashboard'
import { streamAiChat, explainWithAi } from '@/api/ai'
import SourceBadge from './SourceBadge.vue'
import RichAiText from './RichAiText.vue'
import {
  WATERLINE_THRESHOLDS,
  normalizeBaseline,
  calculateScenario,
  reverseCalculate,
  formatCompactRmb,
  formatDelta
} from '@/utils/quotaCalc'

const SESSION_KEY = 'uqms.scenarioSimulator.plans'

function loadStoredPlans() {
  try {
    const raw = sessionStorage.getItem(SESSION_KEY)
    if (!raw) return { A: null, B: null }
    const parsed = JSON.parse(raw)
    return {
      A: parsed && parsed.A ? parsed.A : null,
      B: parsed && parsed.B ? parsed.B : null
    }
  } catch (_) {
    return { A: null, B: null }
  }
}

export default {
  name: 'ScenarioSimulator',
  components: { SourceBadge, RichAiText },
  props: {
    baseline: {
      type: Object,
      default: null
    }
  },
  setup(props) {
    const thresholds = WATERLINE_THRESHOLDS
    const loadingBaseline = ref(false)
    const baselineError = ref('')
    const liveBaseline = ref(null)

    const activeTab = ref('forward')
    const totalDeltaPct = ref(0)
    const totalDeltaWan = ref(0)
    const usedDeltaWan = ref(0)

    const reverseFixed = ref('total')
    const reverseTargetRate = ref(80)

    const stored = loadStoredPlans()
    const planA = ref(stored.A)
    const planB = ref(stored.B)

    const aiLoading = ref(false)
    const aiExplanation = ref('')
    const aiSourceMeta = ref(null)

    const rawBaseline = computed(() => {
      if (props.baseline && Number(props.baseline.totalQuota) > 0) {
        return props.baseline
      }
      return liveBaseline.value
    })

    const hasBaseline = computed(() => Boolean(rawBaseline.value && Number(rawBaseline.value.totalQuota) > 0))
    const baseSnapshot = computed(() => normalizeBaseline(rawBaseline.value || { totalQuota: 1, usedQuota: 0 }))

    const usedSliderMinWan = computed(() => -Math.max(100, Math.round(baseSnapshot.value.usedQuota / 10000)))
    const usedSliderMaxWan = computed(() => Math.max(1000, Math.round(baseSnapshot.value.totalQuota / 10000)))
    const usedSliderStepWan = computed(() => {
      const span = usedSliderMaxWan.value - usedSliderMinWan.value
      if (span >= 100000) return 500
      if (span >= 10000) return 100
      return 10
    })

    const forwardResult = computed(() => calculateScenario(baseSnapshot.value, {
      totalDeltaPct: totalDeltaPct.value,
      totalDeltaAmount: Number(totalDeltaWan.value || 0) * 10000,
      usedDeltaAmount: Number(usedDeltaWan.value || 0) * 10000
    }))

    const reverseResult = computed(() => reverseCalculate(baseSnapshot.value, {
      targetRate: reverseTargetRate.value,
      fixed: reverseFixed.value
    }))

    const persistPlans = () => {
      try {
        sessionStorage.setItem(SESSION_KEY, JSON.stringify({ A: planA.value, B: planB.value }))
      } catch (_) {
        // 忽略存储限制
      }
    }

    const fetchLiveBaseline = async () => {
      if (props.baseline && Number(props.baseline.totalQuota) > 0) return
      loadingBaseline.value = true
      baselineError.value = ''
      try {
        const res = await getDashboardSummary()
        const d = (res && res.data) || {}
        if (!d.totalQuota || Number(d.totalQuota) <= 0) {
          baselineError.value = '暂无可用授信总额基准数据，请先执行预检试算或检查工作台数据。'
          liveBaseline.value = null
          return
        }
        liveBaseline.value = {
          totalQuota: Number(d.totalQuota),
          usedQuota: Number(d.usedQuota || 0),
          snapshotAt: new Date().toISOString()
        }
      } catch (_) {
        baselineError.value = '读取基准快照失败，请稍后重试。'
      } finally {
        loadingBaseline.value = false
      }
    }

    const resetScenario = () => {
      totalDeltaPct.value = 0
      totalDeltaWan.value = 0
      usedDeltaWan.value = 0
      aiExplanation.value = ''
      aiSourceMeta.value = null
    }

    const applyReverseToForward = () => {
      const r = reverseResult.value
      totalDeltaPct.value = 0
      totalDeltaWan.value = Math.round(((r.totalQuota - baseSnapshot.value.totalQuota) / 10000) * 100) / 100
      usedDeltaWan.value = Math.round(((r.usedQuota - baseSnapshot.value.usedQuota) / 10000) * 100) / 100
      activeTab.value = 'forward'
      ElMessage.success('已将反推临界值同步至正向测算')
    }

    const savePlan = (slot) => {
      const source = activeTab.value === 'reverse' ? reverseResult.value : forwardResult.value
      const snap = {
        label: `方案 ${slot}`,
        mode: source.mode,
        totalQuota: source.totalQuota,
        usedQuota: source.usedQuota,
        availableQuota: source.availableQuota,
        usageRate: source.usageRate,
        overLimit: source.overLimit,
        overLimitAmount: source.overLimitAmount,
        waterline: source.waterline,
        savedAt: new Date().toISOString()
      }
      if (slot === 'A') planA.value = snap
      else planB.value = snap
      persistPlans()
      ElMessage.success(`已保存为方案 ${slot}（仅存于当前会话）`)
    }

    const clearPlans = () => {
      planA.value = null
      planB.value = null
      persistPlans()
    }

    const arrowGlyph = (dir) => ({ up: '↑', down: '↓', flat: '—' }[dir] || '—')

    const explainDiffWithAi = async () => {
      if (aiLoading.value) return
      aiLoading.value = true
      aiExplanation.value = ''
      aiSourceMeta.value = null

      const compareTarget = planA.value || forwardResult.value
      const contextData = {
        sandbox: true,
        baseline: {
          totalQuota: baseSnapshot.value.totalQuota,
          usedQuota: baseSnapshot.value.usedQuota,
          availableQuota: baseSnapshot.value.availableQuota,
          usageRate: `${baseSnapshot.value.usageRate.toFixed(1)}%`
        },
        scenarioA: {
          totalQuota: compareTarget.totalQuota,
          usedQuota: compareTarget.usedQuota,
          availableQuota: compareTarget.availableQuota,
          usageRate: `${compareTarget.usageRate.toFixed(1)}%`,
          waterline: compareTarget.waterline.label,
          overLimit: compareTarget.overLimit
        },
        scenarioB: planB.value ? {
          totalQuota: planB.value.totalQuota,
          usedQuota: planB.value.usedQuota,
          availableQuota: planB.value.availableQuota,
          usageRate: `${planB.value.usageRate.toFixed(1)}%`,
          waterline: planB.value.waterline.label,
          overLimit: planB.value.overLimit
        } : undefined
      }

      const question = '基于以上确定性沙箱测算快照，对比基准与测算方案在可用空间、使用率水位和超额风险上的核心差异，给出简明风控建议。'
      try {
        if (typeof streamAiChat === 'function') {
          const res = await streamAiChat({
            question,
            intent: 'summary',
            contextData,
            onEvent: (eventName, payload) => {
              if (eventName === 'delta' && payload && payload.content) {
                aiExplanation.value += payload.content
              } else if (eventName === 'done' && payload) {
                aiExplanation.value = payload.fullText !== undefined ? payload.fullText : aiExplanation.value
                aiSourceMeta.value = payload.sourceMeta || null
              } else if (eventName === 'error' && payload && payload.fallback !== false) {
                aiSourceMeta.value = { mode: 'fallback', degradeReason: payload.reason || 'STREAM_ERROR' }
              }
            }
          })
          if (res && !res.ok && !aiExplanation.value) {
            const fallbackRes = await explainWithAi({ question, intent: 'summary', contextData })
            const fd = (fallbackRes && fallbackRes.data) || {}
            aiExplanation.value = fd.explanation || fd.answer || '暂无法生成差异解读。'
            aiSourceMeta.value = { mode: 'fallback', provider: fd.provider || 'uqms-rule-engine' }
          }
        } else {
          const fallbackRes = await explainWithAi({ question, intent: 'summary', contextData })
          const fd = (fallbackRes && fallbackRes.data) || {}
          aiExplanation.value = fd.explanation || fd.answer || '暂无法生成差异解读。'
          aiSourceMeta.value = { mode: 'rule', provider: fd.provider || 'uqms-rule-engine' }
        }
      } catch (_) {
        aiExplanation.value = 'AI 差异解读暂不可用，请以表格中的确定性测算数值为准。'
        aiSourceMeta.value = { mode: 'fallback', degradeReason: 'REQUEST_FAILED' }
      } finally {
        aiLoading.value = false
      }
    }

    watch(() => props.baseline, (val) => {
      if (val && Number(val.totalQuota) > 0) {
        baselineError.value = ''
      }
    })

    onMounted(() => {
      fetchLiveBaseline()
    })

    return {
      thresholds,
      loadingBaseline,
      baselineError,
      hasBaseline,
      baseSnapshot,
      activeTab,
      totalDeltaPct,
      totalDeltaWan,
      usedDeltaWan,
      usedSliderMinWan,
      usedSliderMaxWan,
      usedSliderStepWan,
      forwardResult,
      reverseFixed,
      reverseTargetRate,
      reverseResult,
      planA,
      planB,
      aiLoading,
      aiExplanation,
      aiSourceMeta,
      fetchLiveBaseline,
      resetScenario,
      applyReverseToForward,
      savePlan,
      clearPlans,
      explainDiffWithAi,
      arrowGlyph,
      formatCompactRmb,
      formatDelta
    }
  }
}
</script>

<style scoped>
.scenario-simulator {
  display: flex;
  flex-direction: column;
  gap: 12px;
  color: var(--ld-ink-900);
}

.ss-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 10px;
  background: var(--ft-amber-bg);
  border: 1px solid var(--ft-amber-border);
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ft-amber);
}

.ss-banner-left {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ss-sandbox-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--ft-amber);
}

.ss-loading,
.ss-error-bar {
  padding: 16px;
  border-radius: 10px;
  border: 1px solid var(--ft-border);
  background: var(--ft-surface-subtle);
  font-size: 12.5px;
  color: var(--ld-ink-500);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.ss-baseline-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--ft-surface-subtle);
  border: 1px solid var(--ft-border);
  font-size: 12px;
  color: var(--ld-ink-700);
}

.ss-baseline-tag {
  font-size: 11px;
  font-weight: 700;
  color: var(--ft-primary);
  background: var(--ft-primary-soft);
  border: 1px solid var(--ft-primary-border);
  padding: 2px 8px;
  border-radius: 999px;
}

.ss-tabs {
  display: inline-flex;
  gap: 4px;
  padding: 3px;
  border-radius: 9px;
  background: var(--surface-sunken);
  border: 1px solid var(--ft-border);
  align-self: flex-start;
}

.ss-tab {
  border: none;
  background: transparent;
  padding: 5px 14px;
  border-radius: 7px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ld-ink-500);
  cursor: pointer;
}

.ss-tab.is-active {
  background: var(--ft-surface);
  color: var(--ld-ink-900);
  font-weight: 600;
  box-shadow: var(--ld-shadow-1);
}

.ss-card {
  background: var(--ft-surface);
  border: 1px solid var(--ft-border);
  border-radius: 12px;
  padding: 14px 16px;
  box-shadow: var(--ld-shadow-1);
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ss-controls-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px;
}

@media (max-width: 720px) {
  .ss-controls-grid {
    grid-template-columns: 1fr;
  }
}

.ss-control-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ld-ink-700);
}

.ss-scale-row {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: var(--ld-ink-400);
}

.ss-fine-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--ld-ink-500);
}

.ss-overlimit-bar {
  padding: 8px 12px;
  border-radius: 8px;
  background: var(--ft-coral-bg);
  border: 1px solid var(--ft-coral-border);
  color: var(--ft-coral);
  font-size: 12px;
}

.ss-clamp-bar {
  padding: 7px 12px;
  border-radius: 8px;
  background: var(--ft-amber-bg);
  border: 1px solid var(--ft-amber-border);
  color: var(--ft-amber);
  font-size: 11.5px;
}

.ss-kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

@media (max-width: 720px) {
  .ss-kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.ss-kpi {
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--ft-surface-subtle);
  border: 1px solid #f1f5f9;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.ss-kpi-label {
  font-size: 11.5px;
  color: var(--ld-ink-500);
}

.ss-kpi-val {
  font-size: 17px;
  color: var(--ld-ink-900);
}

.ss-delta {
  font-size: 11px;
  font-weight: 600;
}
.ss-delta.dir--up { color: var(--ft-primary); }
.ss-delta.dir--down { color: var(--ft-amber); }
.ss-delta.dir--flat { color: var(--ld-ink-400); }

.ss-waterline {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ss-wl-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: var(--ld-ink-500);
}

.ss-wl-badge {
  font-size: 11px;
  font-weight: 700;
  padding: 2px 8px;
  border-radius: 999px;
}
.ss-wl-badge.wl--normal { background: var(--ft-emerald-bg); color: var(--ft-emerald); }
.ss-wl-badge.wl--watch { background: var(--ft-amber-bg); color: var(--ft-amber); }
.ss-wl-badge.wl--alert,
.ss-wl-badge.wl--overlimit { background: var(--ft-coral-bg); color: var(--ft-coral); }

.ss-wl-track {
  position: relative;
  height: 10px;
  border-radius: 999px;
  background: var(--border-strong);
  overflow: hidden;
}

.ss-wl-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 160ms ease;
}
.ss-wl-fill.wl--normal { background: var(--ft-emerald); }
.ss-wl-fill.wl--watch { background: var(--ft-amber); }
.ss-wl-fill.wl--alert,
.ss-wl-fill.wl--overlimit { background: var(--ft-coral); }

.ss-wl-mark {
  position: absolute;
  top: 0;
  bottom: 0;
  width: 2px;
  background: rgba(15, 23, 42, 0.3);
}
.ss-wl-mark.is-warn {
  background: rgba(220, 38, 38, 0.65);
}

.ss-rev-top {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ss-rev-group {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.ss-rev-label {
  font-size: 12px;
  font-weight: 600;
  color: var(--ld-ink-700);
  min-width: 68px;
}

.ss-seg {
  display: inline-flex;
  background: var(--surface-sunken);
  padding: 3px;
  border-radius: 8px;
  border: 1px solid var(--ft-border);
}

.ss-seg button {
  border: none;
  background: transparent;
  padding: 4px 10px;
  border-radius: 6px;
  font-size: 12px;
  color: var(--ld-ink-500);
  cursor: pointer;
}
.ss-seg button.is-active {
  background: var(--ft-surface);
  color: var(--ld-ink-900);
  font-weight: 600;
  box-shadow: var(--ld-shadow-1);
}

.ss-quick-rates {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.ss-rate-chip {
  border: 1px solid var(--ft-border);
  background: var(--ft-surface);
  color: var(--ld-ink-700);
  font-size: 12px;
  font-weight: 600;
  padding: 4px 10px;
  border-radius: 999px;
  cursor: pointer;
}
.ss-rate-chip.is-active {
  background: var(--ft-primary-soft);
  border-color: var(--ft-primary-border);
  color: var(--ft-primary);
}

.ss-rev-result {
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--ft-surface-subtle);
  border: 1px solid var(--ft-border);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ss-rev-main {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.ss-rev-main small {
  font-size: 12px;
  color: var(--ld-ink-500);
}
.ss-rev-main b {
  font-size: 20px;
  color: var(--ld-ink-900);
}

.ss-rev-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  font-size: 12px;
  color: var(--ld-ink-700);
}

.ss-compare-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}

.ss-compare-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.ss-tag-sandbox {
  font-size: 11px;
  color: var(--ld-ink-500);
  background: var(--surface-sunken);
  border: 1px solid var(--ft-border);
  padding: 1px 8px;
  border-radius: 999px;
}

.ss-compare-btns {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.ss-table-wrap {
  overflow-x: auto;
}

.ss-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}

.ss-table th,
.ss-table td {
  padding: 8px 10px;
  border-bottom: 1px solid #f1f5f9;
  text-align: left;
  white-space: nowrap;
}

.ss-table th {
  background: var(--ft-surface-subtle);
  color: var(--ld-ink-700);
  font-weight: 600;
}

.ss-ai-box {
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--ft-primary-soft);
  border: 1px solid var(--ft-primary-border);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ss-ai-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 11.5px;
  font-weight: 600;
  color: var(--ft-primary);
}

.ss-ai-pending {
  font-size: 12px;
  color: var(--ld-ink-500);
}

.tabular { font-variant-numeric: tabular-nums; }
</style>
