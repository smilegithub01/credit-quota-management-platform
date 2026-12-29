<template>
  <teleport to="body">
    <div v-if="visible" class="cmd-backdrop" @click.self="close">
      <div class="cmd-dialog" role="dialog" aria-modal="true" aria-label="全局语义指令栏">
        <div class="cmd-input-row">
          <el-icon class="cmd-search-icon"><Search /></el-icon>
          <input
            ref="inputRef"
            v-model="query"
            type="text"
            class="cmd-input"
            placeholder="输入页面、业务假设（如：华东建设拟投放 5000万 流动资金）或向 AI 提问…"
            @keydown.down.prevent="moveSelection(1)"
            @keydown.up.prevent="moveSelection(-1)"
            @keydown.enter.prevent="executeSelected"
            @keydown.esc.prevent="close"
          />
          <button type="button" class="cmd-esc" @click="close">ESC</button>
        </div>

        <div v-if="parsedHypothesis" class="cmd-parsed-strip" aria-label="语义解析结果">
          <span class="cmd-parsed-tag">语义识别</span>
          <span v-if="parsedHypothesis.customer" class="cmd-slot">
            <small>客户</small><b>{{ parsedHypothesis.customer }}</b>
          </span>
          <span v-if="parsedHypothesis.amountDisplay" class="cmd-slot">
            <small>金额</small><b class="tabular">{{ parsedHypothesis.amountDisplay }}</b>
          </span>
          <span v-if="parsedHypothesis.product" class="cmd-slot">
            <small>产品</small><b>{{ parsedHypothesis.product }}</b>
          </span>
        </div>

        <div class="cmd-list">
          <div v-if="filteredItems.length === 0" class="cmd-empty">
            未找到匹配命令，按回车可直接发送给 AI 协驾分析
          </div>
          <button
            v-for="(item, idx) in filteredItems"
            :key="item.id"
            type="button"
            class="cmd-item"
            :class="{ 'is-selected': idx === selectedIndex, 'is-semantic': item.isSemantic }"
            @mouseenter="selectedIndex = idx"
            @click="runItem(item)"
          >
            <span class="cmd-item-icon">
              <el-icon><component :is="item.icon" /></el-icon>
            </span>
            <span class="cmd-item-main">
              <b>{{ item.label }}</b>
              <small>{{ item.group }}</small>
            </span>
            <span v-if="item.hint" class="cmd-item-hint mono">{{ item.hint }}</span>
          </button>
        </div>

        <div class="cmd-footer">
          <span>↑↓ 选择 · Enter 执行 · ⌘K 唤起</span>
          <span>只读语义指令 · 预填不自动入账</span>
        </div>
      </div>
    </div>
  </teleport>
</template>

<script>
import { ref, computed, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { openCopilotWithPrompt } from '@/utils/aiContext'
import { isLedgerScope, isSimEnabled } from '@/utils/navScope'
import { currentRoleConfig, isRouteRecommended, isMenuAllowedForRole } from '@/utils/roleView'

const PRODUCT_KEYWORDS = [
  '银行承兑汇票',
  '流动资金贷款',
  '流动资金',
  '贸易融资',
  '国内信用证',
  '国际信用证',
  '信用证',
  '项目贷款',
  '票据贴现',
  '保函',
  '保理',
  '流贷',
  '银票'
]

function parseHypothesis(raw) {
  const text = String(raw || '').trim()
  if (text.length < 3) return null

  // 金额提取：支持 亿 / 千万 / 百万 / 万 / 元
  const amtMatch = text.match(/(\d+(?:\.\d+)?)\s*(亿元|亿|千万|百万|万元|万|元)/)
  let amountDisplay = ''
  let amountWan = ''
  if (amtMatch) {
    const num = Number(amtMatch[1])
    const unit = amtMatch[2]
    if (!Number.isNaN(num) && num > 0) {
      if (unit === '亿' || unit === '亿元') {
        amountWan = String(Math.round(num * 10000))
        amountDisplay = `${num}亿元`
      } else if (unit === '千万') {
        amountWan = String(Math.round(num * 1000))
        amountDisplay = `${num}千万元`
      } else if (unit === '百万') {
        amountWan = String(Math.round(num * 100))
        amountDisplay = `${num}百万元`
      } else if (unit === '万' || unit === '万元') {
        amountWan = String(num)
        amountDisplay = `${num}万元`
      } else {
        amountWan = String(Math.round((num / 10000) * 100) / 100)
        amountDisplay = `${num}元`
      }
    }
  }

  // 产品提取
  let product = ''
  for (const kw of PRODUCT_KEYWORDS) {
    if (text.includes(kw)) {
      product = kw
      break
    }
  }

  const hasIntent = /(拟投放|拟新增|新增|投放|申请|测算|预演|演练|预检|占用|放款|开立)/.test(text)
  if (!amountDisplay && !product && !hasIntent) {
    return null
  }

  // 客户名提取：去除动作词、金额、产品与标点
  let customer = text
  if (amtMatch) customer = customer.replace(amtMatch[0], ' ')
  if (product) customer = customer.replace(product, ' ')
  customer = customer
    .replace(/(拟投放|拟新增|拟申请|拟开立|申请|测算|预演|演练|预检|占用|放款|开立|投放|新增|做一笔|一笔|用于|开展|金额|约|人民币|RMB|CNY)/gi, ' ')
    .replace(/[，。！？、；：,.!?;:（）()]/g, ' ')
    .trim()
    .split(/\s+/)[0] || ''

  if (customer.length < 2 || /^\d+$/.test(customer)) {
    customer = ''
  }

  if (!customer && !amountDisplay && !product) {
    return null
  }

  return { raw: text, customer, amountDisplay, amountWan, product }
}

export default {
  name: 'CommandPalette',
  props: {
    modelValue: { type: Boolean, default: false },
    isAdmin: { type: Boolean, default: false }
  },
  emits: ['update:modelValue'],
  setup(props, { emit }) {
    const router = useRouter()
    const inputRef = ref(null)
    const query = ref('')
    const selectedIndex = ref(0)

    const visible = computed({
      get: () => props.modelValue,
      set: (val) => emit('update:modelValue', val)
    })

    const parsedHypothesis = computed(() => parseHypothesis(query.value))

    const buildQuery = (hypo) => {
      const q = {}
      if (hypo.customer) q.customer = hypo.customer
      if (hypo.amountWan) q.amount = hypo.amountWan
      if (hypo.product) q.product = hypo.product
      q.hypothesis = hypo.raw
      return q
    }

    const baseCommands = computed(() => {
      const list = []
      list.push(
        { id: 'ai-preflight-explain', group: 'AI 协驾（无副作用）', label: '解释最近一次预检结果与卡点', hint: 'Copilot', icon: 'MagicStick', action: () => openCopilotWithPrompt('解释最近一次预检结果') },
        { id: 'ai-summary', group: 'AI 协驾（无副作用）', label: '总结当前全行额度态势与待办', hint: '实时接口', icon: 'MagicStick', action: () => openCopilotWithPrompt('总结当前全行额度态势') },
        { id: 'ai-rules', group: 'AI 协驾（无副作用）', label: '说明预检规则口径与锁保护机制', hint: '规则库', icon: 'InfoFilled', action: () => openCopilotWithPrompt('说明预检规则口径') }
      )
      list.push(
        { id: 'go-dashboard', group: '额度管理', label: '工作台总览', hint: '/dashboard', icon: 'Odometer', action: () => router.push('/dashboard') },
        { id: 'go-quota', group: '额度管理', label: '额度台账', hint: '/quota', icon: 'Coin', action: () => router.push('/quota') },
        { id: 'go-lifecycle', group: '额度管理', label: '额度生命周期', hint: '/lifecycle', icon: 'Refresh', action: () => router.push('/lifecycle') },
        { id: 'go-query', group: '额度管理', label: '多维查询视图（三层穿透）', hint: '/query', icon: 'DataAnalysis', action: () => router.push('/query') },
        { id: 'go-preflight', group: '额度管理', label: '业务前预检试算（仅试算）', hint: '/preflight', icon: 'Aim', action: () => router.push('/preflight') },
        { id: 'go-customer', group: '额度管理', label: '客户管理', hint: '/customer', icon: 'User', action: () => router.push('/customer') },
        { id: 'go-alerts', group: '风险管控', label: '预警中心', hint: '/alerts', icon: 'Bell', action: () => router.push('/alerts') },
        { id: 'go-rules', group: '风险管控', label: '规则管理', hint: '/rules', icon: 'Operation', action: () => router.push('/rules') },
        { id: 'go-product-cfg', group: '风险管控', label: '产品额度配置', hint: '/quota/product-config', icon: 'Setting', action: () => router.push('/quota/product-config') },
        { id: 'go-approval', group: '运营管理', label: '运维复核', hint: '/approval', icon: 'DocumentChecked', action: () => router.push('/approval') },
        { id: 'go-recon', group: '运营管理', label: '对账差错中心', hint: '/recon', icon: 'List', action: () => router.push('/recon') }
      )
      if (!isLedgerScope) {
        list.push(
          { id: 'go-risk-warning', group: '风险监控', label: '风险预警列表', hint: '/risk/warning', icon: 'Warning', action: () => router.push('/risk/warning') },
          { id: 'go-risk-monitor', group: '风险监控', label: '风险监控指标', hint: '/risk/monitor', icon: 'Monitor', action: () => router.push('/risk/monitor') }
        )
      }
      if (isSimEnabled) {
        list.push(
          { id: 'go-demo', group: isLedgerScope ? '演练台' : '报表与工具', label: isLedgerScope ? '演练台' : '演示数据', hint: '/demo', icon: 'DataBoard', action: () => router.push('/demo') }
        )
      }
      if (props.isAdmin) {
        list.push(
          { id: 'go-sys-user', group: '系统管理', label: '用户管理', hint: '/system/user', icon: 'UserFilled', action: () => router.push('/system/user') },
          { id: 'go-sys-role', group: '系统管理', label: '角色管理', hint: '/system/role', icon: 'Key', action: () => router.push('/system/role') },
          { id: 'go-sys-config', group: '系统管理', label: '系统配置', hint: '/system/config', icon: 'Setting', action: () => router.push('/system/config') },
          { id: 'go-sys-logs', group: '系统管理', label: '操作日志', hint: '/system/logs', icon: 'List', action: () => router.push('/system/logs') }
        )
      }
      const role = currentRoleConfig.value
      return list
        .filter((item) => {
          if (item.hint && item.hint.startsWith('/')) {
            return isMenuAllowedForRole(item.hint, props.isAdmin)
          }
          return true
        })
        .map((item) => {
          const isRec = item.hint && item.hint.startsWith('/') && isRouteRecommended(item.hint)
          return isRec
            ? { ...item, group: `${role.label}推荐 · ${item.group}`, _rec: true }
            : { ...item, _rec: false }
        })
        .sort((a, b) => Number(b._rec) - Number(a._rec))
    })

    const filteredItems = computed(() => {
      const q = query.value.trim().toLowerCase()
      if (!q) return baseCommands.value

      const semanticItems = []
      const hypo = parsedHypothesis.value
      if (hypo) {
        const summaryParts = []
        if (hypo.customer) summaryParts.push(hypo.customer)
        if (hypo.amountDisplay) summaryParts.push(hypo.amountDisplay)
        if (hypo.product) summaryParts.push(hypo.product)
        const summary = summaryParts.join(' · ') || hypo.raw
        const params = buildQuery(hypo)

        semanticItems.push({
          id: 'semantic-preflight',
          isSemantic: true,
          group: '语义直达 · 预填参数',
          label: `带入业务前预检试算：${summary}`,
          hint: '/preflight?…',
          icon: 'Aim',
          action: () => router.push({ path: '/preflight', query: params })
        })

        if (isSimEnabled) {
          semanticItems.push({
            id: 'semantic-demo',
            isSemantic: true,
            group: '语义直达 · 演练台预填',
            label: `带入演练台沙盘推演：${summary}`,
            hint: '/demo?…',
            icon: 'DataBoard',
            action: () => router.push({ path: '/demo', query: params })
          })
        }
      }

      const matches = baseCommands.value.filter(
        (item) =>
          item.label.toLowerCase().includes(q) ||
          item.group.toLowerCase().includes(q) ||
          (item.hint && item.hint.toLowerCase().includes(q))
      )

      if (semanticItems.length > 0 || matches.length > 0) {
        return [...semanticItems, ...matches]
      }
      return [
        {
          id: 'ask-copilot-fallback',
          isSemantic: true,
          group: '发送给 AI 协驾',
          label: `提问：“${query.value.trim()}”`,
          hint: 'Enter',
          icon: 'MagicStick',
          action: () => openCopilotWithPrompt(query.value.trim())
        }
      ]
    })

    let lastFocusedEl = null

    watch(visible, async (val) => {
      if (val) {
        lastFocusedEl = document.activeElement instanceof HTMLElement ? document.activeElement : null
        query.value = ''
        selectedIndex.value = 0
        await nextTick()
        inputRef.value?.focus()
      } else if (lastFocusedEl && typeof lastFocusedEl.focus === 'function') {
        const el = lastFocusedEl
        lastFocusedEl = null
        await nextTick()
        el.focus()
      }
    })

    watch(query, () => {
      selectedIndex.value = 0
    })

    const close = () => {
      visible.value = false
    }

    const moveSelection = async (delta) => {
      const len = filteredItems.value.length
      if (!len) return
      selectedIndex.value = (selectedIndex.value + delta + len) % len
      await nextTick()
      const activeEl = document.querySelector('.cmd-item.is-selected')
      if (activeEl && typeof activeEl.scrollIntoView === 'function') {
        activeEl.scrollIntoView({ block: 'nearest' })
      }
    }

    const runItem = (item) => {
      close()
      if (item && typeof item.action === 'function') {
        item.action()
      }
    }

    const executeSelected = () => {
      const item = filteredItems.value[selectedIndex.value]
      if (item) {
        runItem(item)
      } else if (query.value.trim()) {
        const text = query.value.trim()
        close()
        openCopilotWithPrompt(text)
      }
    }

    return {
      visible,
      inputRef,
      query,
      selectedIndex,
      parsedHypothesis,
      filteredItems,
      close,
      moveSelection,
      runItem,
      executeSelected,
      isLedgerScope
    }
  }
}
</script>

<style scoped>
.cmd-backdrop {
  position: fixed;
  inset: 0;
  z-index: 2200;
  background: rgba(7, 11, 20, 0.42);
  backdrop-filter: blur(4px);
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding: 13vh 16px 16px;
}

.cmd-dialog {
  position: relative;
  width: 100%;
  max-width: 600px;
  background: var(--glass-surface, var(--surface, #ffffff));
  backdrop-filter: var(--glass-blur, blur(14px));
  -webkit-backdrop-filter: var(--glass-blur, blur(14px));
  border: 1px solid var(--border, var(--ft-border, #e5e8ee));
  border-radius: 14px;
  box-shadow: 0 22px 54px rgba(7, 11, 20, 0.24);
  overflow: hidden;
  color: var(--text, var(--ld-ink-900, #0b1221));
}

.cmd-dialog::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 1px;
  background: var(--ai-line, linear-gradient(90deg, transparent, var(--ai), transparent));
  pointer-events: none;
  z-index: 1;
}

.cmd-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--border, var(--ft-border, #e5e8ee));
}

.cmd-search-icon {
  font-size: 17px;
  color: var(--ai, #5b4ce6);
  flex-shrink: 0;
}

.cmd-input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  font-size: 14px;
  color: var(--text, var(--ld-ink-900, #0b1221));
  background: transparent;
}

.cmd-input::placeholder {
  color: var(--muted, var(--ld-ink-400, #5a6577));
}

.cmd-esc {
  border: 1px solid var(--border, var(--ft-border, #e5e8ee));
  background: var(--track, var(--ft-surface-subtle, #e9edf2));
  color: var(--muted, var(--ld-ink-500, #5a6577));
  font-size: 11px;
  font-weight: 600;
  font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace;
  padding: 2px 7px;
  border-radius: 6px;
  cursor: pointer;
}

.cmd-parsed-strip {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 8px 16px;
  background: var(--bg, var(--ft-surface-subtle, #f7f8fa));
  border-bottom: 1px solid var(--border, var(--ft-border, #e5e8ee));
  font-size: 11.5px;
}

.cmd-parsed-tag {
  color: var(--ai, #5b4ce6);
  border: 1px solid var(--ai, #5b4ce6);
  border-radius: 999px;
  padding: 1px 7px;
  font-size: 10.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
}

.cmd-slot {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 1px 8px;
  border-radius: 6px;
  background: var(--surface, var(--ft-surface, #ffffff));
  border: 1px solid var(--border, var(--ft-border, #e5e8ee));
}

.cmd-slot small {
  color: var(--muted, var(--ld-ink-500, #5a6577));
  font-size: 10.5px;
}

.cmd-slot b {
  color: var(--text, var(--ld-ink-900, #0b1221));
  font-weight: 600;
}

.cmd-list {
  max-height: 360px;
  overflow-y: auto;
  padding: 8px;
}

.cmd-empty {
  padding: 24px 12px;
  text-align: center;
  font-size: 13px;
  color: var(--muted, var(--ld-ink-500, #5a6577));
}

.cmd-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border: 1px solid transparent;
  border-radius: 10px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background 120ms ease, border-color 120ms ease;
}

.cmd-item.is-selected {
  background: var(--track, var(--ft-primary-soft, #e9edf2));
  border-color: var(--border, var(--ft-border, #e5e8ee));
}

.cmd-item.is-semantic.is-selected {
  border-color: var(--ai, #5b4ce6);
}

.cmd-item-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  background: var(--track, var(--ft-surface-subtle, #e9edf2));
  color: var(--muted, var(--ld-ink-600, #5a6577));
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.cmd-item.is-selected .cmd-item-icon {
  color: var(--exposure, var(--ft-primary, #1d4ed8));
}

.cmd-item.is-semantic .cmd-item-icon {
  color: var(--ai, #5b4ce6);
}

.cmd-item-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.cmd-item-main b {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--text, var(--ld-ink-900, #0b1221));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cmd-item-main small {
  font-size: 11.5px;
  color: var(--muted, var(--ld-ink-500, #5a6577));
}

.cmd-item-hint {
  font-size: 11px;
  color: var(--muted, var(--ld-ink-400, #5a6577));
  flex-shrink: 0;
}

.cmd-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 16px;
  background: var(--bg, var(--ft-surface-subtle, #f7f8fa));
  border-top: 1px solid var(--border, var(--ft-border, #e5e8ee));
  font-size: 11.5px;
  color: var(--muted, var(--ld-ink-500, #5a6577));
}

.tabular { font-variant-numeric: tabular-nums; }
.mono { font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace; }
</style>
