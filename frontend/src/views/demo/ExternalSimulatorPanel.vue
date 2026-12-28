<template>
  <div class="sim-panel">
    <!-- 状态与安全标识栏 -->
    <section class="sim-status-bar">
      <div class="sim-status-left">
        <span class="sim-dot" :class="`sim-dot--${envState}`"></span>
        <div class="sim-status-text">
          <div class="sim-status-title-row">
            <span class="sim-status-title">外部系统演练台</span>
            <span class="sim-chip sim-chip--security">服务端代签 · 前端零 HMAC 密钥</span>
            <span class="sim-chip sim-chip--isolated">隔离前缀 SIM_</span>
          </div>
          <p class="sim-status-desc">{{ envMessage }}</p>
        </div>
      </div>
      <div class="sim-status-actions">
        <el-button size="small" :loading="checkingStatus" @click="checkStatus">
          <el-icon><Refresh /></el-icon>
          <span>检测状态</span>
        </el-button>
        <DemoOnlyBadge title="重置会清除演练记录" />
        <el-button
          size="small"
          type="warning"
          plain
          :disabled="checkingStatus || envState !== 'ready'"
          :loading="resettingSim"
          @click="handleSimReset"
        >
          <el-icon><Delete /></el-icon>
          <span>SIM_ 一键隔离重置</span>
        </el-button>
      </div>
    </section>

    <!-- 优雅降级提示（后端关闭或未就绪时不弹红屏报错） -->
    <div v-if="envState === 'disabled' || envState === 'unavailable'" class="sim-notice">
      <el-icon class="sim-notice-icon"><InfoFilled /></el-icon>
      <div class="sim-notice-body">
        <div class="sim-notice-title">
          {{ envState === 'disabled' ? '后端演练开关未开启（app.simulator.enabled=false）' : '演练接口尚未就绪（本地预览模式）' }}
        </div>
        <p class="sim-notice-desc">
          {{ envMessage }} 仍可在此切换 4 套剧本并编辑 / 校验入站 JSON 报文；待后端开启开关并部署 <code>/api/v1/demo/simulator/dispatch</code> 后即可一键发送演练。
        </p>
      </div>
    </div>

    <!-- 4 套典型剧本选择 -->
    <section class="sim-card">
      <div class="sim-card-head">
        <div>
          <h3 class="sim-card-title">典型演练剧本</h3>
          <p class="sim-card-sub">点击任一剧本自动填充可编辑入站 JSON（所有单号均采用 <code>SIM_</code> 隔离前缀，不污染 7 户 9.89 亿基准演示数据）</p>
        </div>
        <span class="sim-count-pill">4 套剧本</span>
      </div>

      <div class="scenario-grid">
        <button
          v-for="sc in scenarios"
          :key="sc.id"
          type="button"
          class="scenario-card"
          :class="{ 'is-active': activeScenarioId === sc.id }"
          @click="selectScenario(sc)"
        >
          <div class="scenario-card-top">
            <span class="scenario-badge" :class="`badge--${sc.tone}`">{{ sc.badge }}</span>
            <span class="scenario-code">{{ sc.shortCode }}</span>
          </div>
          <div class="scenario-title">{{ sc.title }}</div>
          <p class="scenario-desc">{{ sc.desc }}</p>
          <div class="scenario-expect">预期：{{ sc.expected }}</div>
        </button>
      </div>
    </section>

    <!-- 主工作区：可编辑报文 + Before/After Diff -->
    <div class="sim-work-grid">
      <!-- 左：入站 JSON 报文编辑器 -->
      <section class="sim-card">
        <div class="sim-card-head">
          <div>
            <h3 class="sim-card-title">入站 JSON 报文</h3>
            <p class="sim-card-sub"><code>POST /api/v1/demo/simulator/dispatch</code></p>
          </div>
          <span class="json-badge" :class="jsonError ? 'json-badge--err' : 'json-badge--ok'">
            {{ jsonError ? 'JSON 语法错误' : 'JSON 格式合法' }}
          </span>
        </div>

        <div class="editor-toolbar">
          <el-button size="small" plain @click="formatPayloadJson">格式化</el-button>
          <el-button size="small" plain @click="refreshEventId">刷新 eventId</el-button>
          <el-button size="small" plain @click="restoreActiveScenario">恢复当前剧本</el-button>
        </div>

        <textarea
          v-model="payloadText"
          class="json-editor"
          spellcheck="false"
          aria-label="可编辑入站 JSON 报文"
          @input="validateJson"
        ></textarea>

        <div v-if="jsonError" class="json-error-line">
          <el-icon><WarningFilled /></el-icon>
          <span>{{ jsonError }}</span>
        </div>

        <div class="editor-footer">
          <DemoOnlyBadge title="提交演练报文" />
          <el-button
            type="primary"
            :loading="dispatching"
            :disabled="checkingStatus || envState !== 'ready' || Boolean(jsonError)"
            @click="handleDispatch"
          >
            <el-icon><Promotion /></el-icon>
            <span>{{ dispatching ? '正在转发演练…' : '发送演练报文' }}</span>
          </el-button>
          <span class="editor-security-hint">
            签名由服务端完成，前端不内置或传输任何 HMAC 密钥
          </span>
        </div>
      </section>

      <!-- 右：Before / After Diff 结果区 -->
      <section class="sim-card">
        <div class="sim-card-head">
          <div>
            <h3 class="sim-card-title">Before / After Diff 结果</h3>
            <p class="sim-card-sub">展示演练前后的账本、保证金比例、锁桶与幂等状态变化</p>
          </div>
          <span v-if="lastDispatch" class="diff-outcome" :class="`outcome--${lastDispatch.tone}`">
            {{ lastDispatch.outcomeLabel }}
          </span>
        </div>

        <div v-if="!lastDispatch" class="sim-empty">
          <div class="sim-empty-icon">
            <el-icon><DataAnalysis /></el-icon>
          </div>
          <h4>等待发送演练报文</h4>
          <p>在左侧确认 JSON 报文后点击「发送演练报文」，这里将呈现字段级 Before / After 对比与响应摘要。</p>
        </div>

        <template v-else>
          <!-- 摘要横幅 -->
          <div class="dispatch-banner" :class="`banner--${lastDispatch.tone}`">
            <div class="dispatch-banner-head">
              <b>{{ lastDispatch.title }}</b>
              <span class="tabular sim-time">{{ lastDispatch.elapsedMs }} ms · {{ lastDispatch.timestamp }}</span>
            </div>
            <p class="dispatch-banner-msg">{{ lastDispatch.message }}</p>
            <div class="dispatch-meta-row" v-if="lastDispatch.eventId || lastDispatch.httpStatus">
              <span v-if="lastDispatch.eventId">事件号：<code>{{ lastDispatch.eventId }}</code></span>
              <span v-if="lastDispatch.httpStatus">HTTP {{ lastDispatch.httpStatus }}</span>
              <span v-if="lastDispatch.idempotentHit" class="idem-hit-pill">幂等命中</span>
            </div>
          </div>

          <!-- 字段级 Diff 表格 -->
          <div v-if="diffRows.length" class="diff-table-wrap">
            <table class="diff-table">
              <thead>
                <tr>
                  <th>字段</th>
                  <th>Before（执行前）</th>
                  <th>After（执行后）</th>
                  <th>变化</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in diffRows" :key="row.key" :class="{ 'is-changed': row.changed }">
                  <td class="diff-key"><code>{{ row.key }}</code></td>
                  <td class="tabular diff-before">{{ row.before }}</td>
                  <td class="tabular diff-after">{{ row.after }}</td>
                  <td>
                    <span class="delta-pill" :class="`delta--${row.deltaType}`">{{ row.deltaLabel }}</span>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <!-- 原始响应折叠查看 -->
          <details class="raw-json-details" :open="!diffRows.length">
            <summary>查看响应原始 JSON</summary>
            <pre class="raw-json-pre">{{ formatPretty(lastDispatch.raw) }}</pre>
          </details>
        </template>
      </section>
    </div>

    <!-- 最近演练记录（便于幂等/乱序回放直观对比） -->
    <section v-if="history.length" class="sim-card">
      <div class="sim-card-head">
        <div>
          <h3 class="sim-card-title">本次会话演练记录</h3>
          <p class="sim-card-sub">用于核对幂等回放与乱序事件的处理结果（仅前端内存保留）</p>
        </div>
        <el-button size="small" link @click="history = []">清空记录</el-button>
      </div>
      <div class="history-list">
        <div v-for="(item, idx) in history" :key="idx" class="history-row">
          <span class="history-seq">#{{ history.length - idx }}</span>
          <span class="history-title">{{ item.scenarioTitle }}</span>
          <code class="history-ev">{{ item.eventId || '—' }}</code>
          <span class="diff-outcome" :class="`outcome--${item.tone}`">{{ item.outcomeLabel }}</span>
          <span class="history-msg">{{ item.message }}</span>
          <span class="tabular history-time">{{ item.timestamp }}</span>
        </div>
      </div>
    </section>
  </div>
</template>

<script>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getSimulatorStatus, dispatchSimulatorEvent, resetSimulatorData } from '@/api/demo'

function buildEventId(tag) {
  const ts = Date.now().toString(36).toUpperCase()
  const rand = Math.random().toString(36).slice(2, 6).toUpperCase()
  return `SIM_EVT_${tag}_${ts}_${rand}`
}

function createScenarios() {
  return [
    {
      id: 'ACCEPTANCE_MARGIN_CHECK',
      shortCode: 'S1 · 银承',
      badge: '保证金拦截',
      tone: 'danger',
      title: '银承保证金与比例拦截',
      desc: '模拟银承开票申请：拟缴保证金低于最低比例阈值，触发硬性比例拦截与缺口计算。',
      expected: 'BLOCK · 返回保证金比例缺口',
      buildPayload: () => ({
        scenarioCode: 'ACCEPTANCE_MARGIN_CHECK',
        sourceSystem: 'TRADE_FINANCE',
        eventId: buildEventId('S1'),
        eventSeq: 1,
        eventTime: new Date().toISOString(),
        customerId: 'SIM_CUST_001',
        businessRefNo: 'SIM_BA_20261219_001',
        productType: 'BANK_ACCEPTANCE',
        actionType: 'OCCUPY',
        exposureBasis: 'CONFIRMED_ONLY',
        currency: 'CNY',
        faceAmount: 10000000,
        marginAmount: 1500000,
        minMarginRatio: 0.3,
        remark: '演练剧本 S1：银承实缴保证金 15% < 最低要求 30%'
      })
    },
    {
      id: 'DEBIT_CIRCUIT_BREAKER',
      shortCode: 'S2 · 扣划',
      badge: '熔断保护',
      tone: 'warning',
      title: '扣划熔断',
      desc: '模拟核心系统批量扣划超额冲击：单笔扣划大于可用账本或触发异常高频熔断阈值。',
      expected: 'CIRCUIT_BREAK / BLOCK · 账本零脏写',
      buildPayload: () => ({
        scenarioCode: 'DEBIT_CIRCUIT_BREAKER',
        sourceSystem: 'CORE_BANKING',
        eventId: buildEventId('S2'),
        eventSeq: 1,
        eventTime: new Date().toISOString(),
        customerId: 'SIM_CUST_002',
        businessRefNo: 'SIM_DEBIT_20261219_001',
        productType: 'WORKING_CAPITAL',
        actionType: 'DEBIT_OCCUPY',
        currency: 'CNY',
        amount: 25000000,
        availableLimitHint: 5000000,
        triggerCircuitBreaker: true,
        remark: '演练剧本 S2：超额扣划触发熔断保护'
      })
    },
    {
      id: 'REDUCE_OVER_OCCUPY_LOCK_BUCKET',
      shortCode: 'S3 · 减额',
      badge: '独立锁桶',
      tone: 'primary',
      title: '减额超占 / 独立锁桶',
      desc: '模拟授信批复减额至低于当前已占金额，验证独立锁桶隔离与超占告警标记。',
      expected: 'OVER_LIMIT / ISOLATED_LOCK · 锁桶不串扰',
      buildPayload: () => ({
        scenarioCode: 'REDUCE_OVER_OCCUPY_LOCK_BUCKET',
        sourceSystem: 'CREDIT_APPROVAL',
        eventId: buildEventId('S3'),
        eventSeq: 1,
        eventTime: new Date().toISOString(),
        customerId: 'SIM_CUST_003',
        businessRefNo: 'SIM_REDUCE_20261219_001',
        productType: 'CREDIT_LINE',
        actionType: 'ADJUST_REDUCE',
        currency: 'CNY',
        targetTotalQuota: 6000000,
        currentOccupiedQuota: 8500000,
        lockBucketKey: 'SIM_LOCK_BUCKET_S3',
        remark: '演练剧本 S3：减额后总额度低于已占，验证超占与独立锁桶'
      })
    },
    {
      id: 'IDEMPOTENT_OUT_OF_ORDER_REPLAY',
      shortCode: 'S4 · 回放',
      badge: '幂等乱序',
      tone: 'info',
      title: '幂等 / 乱序回放',
      desc: '使用固定 eventId 与较低 eventSeq 重放历史事件，验证幂等去重与单调时序保护。',
      expected: 'IDEMPOTENT_SKIPPED / OUT_OF_ORDER_IGNORED',
      buildPayload: () => ({
        scenarioCode: 'IDEMPOTENT_OUT_OF_ORDER_REPLAY',
        sourceSystem: 'CORE_BANKING',
        eventId: 'SIM_EVT_S4_REPLAY_FIXED_001',
        eventSeq: 10,
        previousAppliedSeq: 12,
        eventTime: new Date(Date.now() - 600000).toISOString(),
        customerId: 'SIM_CUST_004',
        businessRefNo: 'SIM_REPLAY_20261219_001',
        productType: 'WORKING_CAPITAL',
        actionType: 'OCCUPY',
        currency: 'CNY',
        amount: 1000000,
        replay: true,
        remark: '演练剧本 S4：重复 eventId 且 seq 10 < 已处理 seq 12'
      })
    }
  ]
}

function flattenObject(obj, prefix = '', out = {}) {
  if (!obj || typeof obj !== 'object' || Array.isArray(obj)) {
    if (prefix) out[prefix] = obj
    return out
  }
  Object.keys(obj).forEach(key => {
    const path = prefix ? `${prefix}.${key}` : key
    const val = obj[key]
    if (val && typeof val === 'object' && !Array.isArray(val)) {
      flattenObject(val, path, out)
    } else {
      out[path] = val
    }
  })
  return out
}

function formatCellValue(val) {
  if (val === undefined || val === null) return '—'
  if (typeof val === 'number') {
    return val.toLocaleString('zh-CN', { maximumFractionDigits: 6 })
  }
  if (typeof val === 'boolean') return val ? 'true' : 'false'
  if (typeof val === 'object') return JSON.stringify(val)
  return String(val)
}

export default {
  name: 'ExternalSimulatorPanel',
  setup() {
    const scenarios = createScenarios()
    const activeScenarioId = ref(scenarios[0].id)
    const payloadText = ref(JSON.stringify(scenarios[0].buildPayload(), null, 2))
    const jsonError = ref('')

    const checkingStatus = ref(false)
    const dispatching = ref(false)
    const resettingSim = ref(false)

    // ready | disabled | unavailable | unknown
    const envState = ref('unknown')
    const envMessage = ref('正在检测后端演练台开关状态…')

    const lastDispatch = ref(null)
    const history = ref([])

    const activeScenario = computed(() =>
      scenarios.find(s => s.id === activeScenarioId.value) || scenarios[0]
    )

    const diffRows = computed(() => {
      const data = lastDispatch.value?.data
      if (!data || typeof data !== 'object') return []
      const beforeObj = data.before || data.beforeSnapshot || data.snapshotBefore
      const afterObj = data.after || data.afterSnapshot || data.snapshotAfter
      if (!beforeObj && !afterObj) return []

      const flatBefore = flattenObject(beforeObj || {})
      const flatAfter = flattenObject(afterObj || {})
      const keys = Array.from(new Set([...Object.keys(flatBefore), ...Object.keys(flatAfter)]))

      return keys.map(key => {
        const bRaw = flatBefore[key]
        const aRaw = flatAfter[key]
        const changed = JSON.stringify(bRaw) !== JSON.stringify(aRaw)
        let deltaType = 'same'
        let deltaLabel = '无变化'

        if (changed) {
          if (typeof bRaw === 'number' && typeof aRaw === 'number') {
            const diff = aRaw - bRaw
            const sign = diff > 0 ? '+' : ''
            deltaLabel = `${sign}${diff.toLocaleString('zh-CN', { maximumFractionDigits: 4 })}`
            deltaType = diff > 0 ? 'up' : 'down'
          } else {
            deltaLabel = '已变更'
            deltaType = 'changed'
          }
        }

        return {
          key,
          before: formatCellValue(bRaw),
          after: formatCellValue(aRaw),
          changed,
          deltaType,
          deltaLabel
        }
      })
    })

    const validateJson = () => {
      try {
        const parsed = JSON.parse(payloadText.value)
        if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
          jsonError.value = '入站报文必须是 JSON 对象（{ ... }）'
          return false
        }
        jsonError.value = ''
        return true
      } catch (err) {
        jsonError.value = err?.message || 'JSON 解析失败'
        return false
      }
    }

    const selectScenario = (sc) => {
      activeScenarioId.value = sc.id
      payloadText.value = JSON.stringify(sc.buildPayload(), null, 2)
      jsonError.value = ''
    }

    const restoreActiveScenario = () => {
      selectScenario(activeScenario.value)
      ElMessage.info(`已恢复剧本「${activeScenario.value.title}」默认报文`)
    }

    const formatPayloadJson = () => {
      if (!validateJson()) return
      payloadText.value = JSON.stringify(JSON.parse(payloadText.value), null, 2)
    }

    const refreshEventId = () => {
      if (!validateJson()) return
      const parsed = JSON.parse(payloadText.value)
      parsed.eventId = buildEventId(activeScenario.value.shortCode.slice(0, 2).replace(/\s/g, '') || 'EV')
      parsed.eventTime = new Date().toISOString()
      payloadText.value = JSON.stringify(parsed, null, 2)
    }

    const checkStatus = async () => {
      checkingStatus.value = true
      try {
        const res = await getSimulatorStatus()
        if (res.ok && res.data?.enabled === true) {
          envState.value = 'ready'
          envMessage.value = res.message || '后端演练台已就绪，可安全发送 SIM_ 隔离演练报文。'
        } else if (res.disabled) {
          envState.value = 'disabled'
          envMessage.value = res.message || '后端配置 app.simulator.enabled=false，演练转发当前已关闭。'
        } else {
          envState.value = 'unavailable'
          envMessage.value = res.message || '后端演练接口暂未就绪（待 PR-5 部署后自动联通）。'
        }
      } finally {
        checkingStatus.value = false
      }
    }

    const pushHistory = (entry) => {
      history.value.unshift(entry)
      if (history.value.length > 10) {
        history.value = history.value.slice(0, 10)
      }
    }

    const handleDispatch = async () => {
      if (!validateJson()) return
      const parsed = JSON.parse(payloadText.value)
      const started = Date.now()
      dispatching.value = true
      try {
        const res = await dispatchSimulatorEvent(parsed)
        const elapsedMs = Date.now() - started
        const timestamp = new Date().toTimeString().slice(0, 8)
        const data = res.data && typeof res.data === 'object' ? res.data : {}
        const idempotentHit = Boolean(
          data.idempotentHit ||
          data.duplicate ||
          String(data.result || data.verdict || '').includes('IDEMPOTENT')
        )

        let tone = 'success'
        let outcomeLabel = '执行成功'
        if (res.disabled) {
          tone = 'muted'
          outcomeLabel = '开关未开启'
          envState.value = 'disabled'
          envMessage.value = res.message
        } else if (res.unavailable) {
          tone = 'muted'
          outcomeLabel = '接口未就绪'
          envState.value = 'unavailable'
          envMessage.value = res.message
        } else if (!res.ok) {
          tone = 'warning'
          outcomeLabel = '演练拦截/拒绝'
        } else if (idempotentHit) {
          tone = 'info'
          outcomeLabel = '幂等命中'
        } else if (String(data.verdict || data.status || '').toUpperCase().includes('BLOCK')) {
          tone = 'danger'
          outcomeLabel = '规则阻断'
        }

        const record = {
          title: activeScenario.value.title,
          scenarioTitle: activeScenario.value.title,
          eventId: data.eventId || parsed.eventId || '',
          httpStatus: res.status || '',
          elapsedMs,
          timestamp,
          tone,
          outcomeLabel,
          idempotentHit,
          message: res.message || (res.ok ? '演练报文已处理' : '演练未通过'),
          data,
          raw: res
        }

        lastDispatch.value = record
        pushHistory(record)

        if (res.disabled || res.unavailable) {
          ElMessage.info(res.message)
        } else if (res.ok) {
          ElMessage.success(`${outcomeLabel}：${record.message}`)
        } else {
          ElMessage.warning(record.message)
        }
      } finally {
        dispatching.value = false
      }
    }

    const handleSimReset = async () => {
      try {
        await ElMessageBox.confirm(
          '仅清理带 SIM_ 隔离前缀的演练数据与锁桶记录，不影响 7 户 9.89 亿基准演示数据。是否继续？',
          'SIM_ 一键隔离重置',
          {
            type: 'warning',
            confirmButtonText: '确认重置 SIM_',
            cancelButtonText: '取消'
          }
        )
      } catch (e) {
        return
      }

      resettingSim.value = true
      try {
        const res = await resetSimulatorData()
        if (res.ok && res.data?.enabled === true) {
          lastDispatch.value = null
          history.value = []
          ElMessage.success(res.message || 'SIM_ 隔离演练数据已重置')
        } else if (res.disabled || res.unavailable) {
          envState.value = res.disabled ? 'disabled' : 'unavailable'
          envMessage.value = res.message
          ElMessage.info(res.message)
        } else {
          ElMessage.warning(res.message || 'SIM_ 重置未完成')
        }
      } finally {
        resettingSim.value = false
      }
    }

    const formatPretty = (val) => {
      try {
        return JSON.stringify(val, null, 2)
      } catch (e) {
        return String(val)
      }
    }

    onMounted(() => {
      checkStatus()
    })

    return {
      scenarios,
      activeScenarioId,
      payloadText,
      jsonError,
      checkingStatus,
      dispatching,
      resettingSim,
      envState,
      envMessage,
      lastDispatch,
      history,
      diffRows,
      validateJson,
      selectScenario,
      restoreActiveScenario,
      formatPayloadJson,
      refreshEventId,
      checkStatus,
      handleDispatch,
      handleSimReset,
      formatPretty
    }
  }
}
</script>

<style lang="scss" scoped src="./ExternalSimulatorPanel.scss"></style>
