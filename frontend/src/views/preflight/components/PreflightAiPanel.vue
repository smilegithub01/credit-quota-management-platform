<template>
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
                  {{ levelLabel(node.quotaLevel) }}（{{ formatCompactRmb(node.availableExposure ?? node.availableQuota) }}）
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
            @click="$emit('apply-remediation', card)"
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
            @click="$emit('fill-amount', s.recommendedAmount)"
          >
            一键回填
          </el-button>
          <el-button
            v-else-if="s.type === 'SUPPLEMENT_MARGIN' && s.recommendedAmount"
            type="danger"
            size="small"
            plain
            class="sol-btn-coral"
            @click="$emit('supplement-margin', s.recommendedAmount)"
          >
            {{ s.actionLabel || '一键补充保证金' }}
          </el-button>
          <el-button
            v-else-if="s.type === 'GROUP_TRANSFER'"
            size="small"
            class="sol-btn-amber"
            @click="$emit('go-transfer-preview')"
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
            @click="$emit('run-nexus-action', item)"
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
</template>

<script>
import {
  formatMoney,
  formatCompactRmb,
  statusLabel,
  levelLabel,
  suggestionTypeLabel
} from './preflightUtils'

export default {
  name: 'PreflightAiPanel',
  props: {
    result: { type: Object, default: null },
    snapshotNo: { type: String, default: '' },
    primaryBottleneckRule: { type: Object, default: null },
    bottleneckCount: { type: Number, default: 0 },
    remediationCards: { type: Array, default: () => [] },
    rankedNexusActions: { type: Array, default: () => [] }
  },
  emits: [
    'apply-remediation',
    'fill-amount',
    'supplement-margin',
    'go-transfer-preview',
    'run-nexus-action'
  ],
  setup() {
    return {
      formatMoney,
      formatCompactRmb,
      statusLabel,
      levelLabel,
      suggestionTypeLabel
    }
  }
}
</script>

<style scoped src="./preflight.css"></style>
<style scoped>
.right-placeholder {
  font-size: 12.5px;
  color: var(--muted, #5A6577);
  line-height: 1.65;
  padding: 18px 0;
}

.sub-block { margin-bottom: 16px; }

.sub-label {
  font-size: 12px;
  font-weight: 700;
  color: var(--text, #0B1221);
  margin-bottom: 10px;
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

.tree-wrap { display: flex; flex-direction: column; gap: 8px; }
.tree-step { position: relative; }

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

.tnode--pass { background: rgba(15, 118, 110, 0.12); border-color: rgba(15, 118, 110, 0.30); }
.tnode--warn { background: rgba(217, 119, 6, 0.12); border-color: rgba(217, 119, 6, 0.32); }
.tnode--block { background: rgba(220, 38, 38, 0.12); border-color: rgba(220, 38, 38, 0.38); }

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
.tnode-state { font-weight: 600; white-space: nowrap; }
.tnode-note { margin-top: 4px; font-size: 11px; color: var(--danger, #DC2626); }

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
.sol--blue { background: rgba(29, 78, 216, 0.10); border-color: rgba(29, 78, 216, 0.28); }
.sol--amber { background: rgba(217, 119, 6, 0.12); border-color: rgba(217, 119, 6, 0.32); }
.sol--coral { background: rgba(220, 38, 38, 0.12); border-color: rgba(220, 38, 38, 0.35); }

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
.sol--coral .sol-tag { background: rgba(220, 38, 38, 0.16); color: var(--danger, #DC2626); }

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

.sol-title { font-size: 13px; font-weight: 700; color: var(--text, #0B1221); margin-bottom: 4px; }
.sol-detail { margin: 0 0 10px; font-size: 12px; color: var(--muted, #5A6577); line-height: 1.5; }

.sol-btn-blue {
  background: var(--exposure-solid, #1D4ED8);
  border-color: var(--exposure-solid, #1D4ED8);
  font-weight: 600;
}
.sol-btn-coral { font-weight: 600; }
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
</style>
