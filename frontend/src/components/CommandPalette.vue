<template>
  <teleport to="body">
    <div v-if="visible" class="cmd-backdrop" @click.self="close">
      <div class="cmd-dialog" role="dialog" aria-modal="true" aria-label="全局指令栏">
        <div class="cmd-input-row">
          <el-icon class="cmd-search-icon"><Search /></el-icon>
          <input
            ref="inputRef"
            v-model="query"
            type="text"
            class="cmd-input"
            :placeholder="isLedgerScope ? '输入页面名称或业务动作…' : '输入页面名称、业务动作或向 AI 协驾提问…'"
            @keydown.down.prevent="moveSelection(1)"
            @keydown.up.prevent="moveSelection(-1)"
            @keydown.enter.prevent="executeSelected"
            @keydown.esc.prevent="close"
          />
          <button type="button" class="cmd-esc" @click="close">ESC</button>
        </div>

        <div class="cmd-list">
          <div v-if="filteredItems.length === 0" class="cmd-empty">
            {{ isLedgerScope ? '未找到匹配命令' : '未找到匹配命令，按回车可直接发送给 AI 协驾分析' }}
          </div>
          <button
            v-for="(item, idx) in filteredItems"
            :key="item.id"
            type="button"
            class="cmd-item"
            :class="{ 'is-selected': idx === selectedIndex }"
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
            <span v-if="item.hint" class="cmd-item-hint">{{ item.hint }}</span>
          </button>
        </div>

        <div class="cmd-footer">
          <span>↑↓ 选择 · Enter 执行</span>
          <span>只读指令 · 不修改真实额度</span>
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

    const baseCommands = computed(() => {
      const list = []
      if (!isLedgerScope) {
        list.push(
          { id: 'ai-preflight-explain', group: 'AI 协驾（无副作用）', label: '解释最近一次预检结果与卡点', hint: 'Copilot', icon: 'MagicStick', action: () => openCopilotWithPrompt('解释最近一次预检结果') },
          { id: 'ai-summary', group: 'AI 协驾（无副作用）', label: '总结当前全行额度态势与待办', hint: '实时接口', icon: 'MagicStick', action: () => openCopilotWithPrompt('总结当前全行额度态势') },
          { id: 'ai-rules', group: 'AI 协驾（无副作用）', label: '说明预检规则口径与锁保护机制', hint: '规则库', icon: 'InfoFilled', action: () => openCopilotWithPrompt('说明预检规则口径') }
        )
      }
      list.push(
        { id: 'go-preflight', group: '核心工作台', label: '业务前预检试算（Dry-run）', hint: '/preflight', icon: 'Aim', action: () => router.push('/preflight') },
        { id: 'go-dashboard', group: '核心工作台', label: '工作台总览', hint: '/dashboard', icon: 'Odometer', action: () => router.push('/dashboard') },
        { id: 'go-query', group: '核心工作台', label: '多维查询视图（三层穿透）', hint: '/query', icon: 'DataAnalysis', action: () => router.push('/query') },
        { id: 'go-quota', group: '业务办理', label: '额度管理台账', hint: '/quota', icon: 'Coin', action: () => router.push('/quota') },
        { id: 'go-product-cfg', group: '业务办理', label: '产品额度配置中心', hint: '/quota/product-config', icon: 'Setting', action: () => router.push('/quota/product-config') },
        { id: 'go-customer', group: '业务办理', label: '客户管理', hint: '/customer', icon: 'User', action: () => router.push('/customer') },
        { id: 'go-approval', group: '业务办理', label: '审批流程', hint: '/approval', icon: 'DocumentChecked', action: () => router.push('/approval') }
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
      return list
    })

    const filteredItems = computed(() => {
      const q = query.value.trim().toLowerCase()
      if (!q) return baseCommands.value
      const matches = baseCommands.value.filter(
        (item) =>
          item.label.toLowerCase().includes(q) ||
          item.group.toLowerCase().includes(q) ||
          (item.hint && item.hint.toLowerCase().includes(q))
      )
      if (matches.length > 0) return matches
      if (isLedgerScope) return []
      return [
        {
          id: 'ask-copilot-fallback',
          group: '发送给 AI 协驾',
          label: `提问：“${query.value.trim()}”`,
          hint: 'Enter',
          icon: 'MagicStick',
          action: () => openCopilotWithPrompt(query.value.trim())
        }
      ]
    })

    watch(visible, async (val) => {
      if (val) {
        query.value = ''
        selectedIndex.value = 0
        await nextTick()
        inputRef.value?.focus()
      }
    })

    watch(query, () => {
      selectedIndex.value = 0
    })

    const close = () => {
      visible.value = false
    }

    const moveSelection = (delta) => {
      const len = filteredItems.value.length
      if (!len) return
      selectedIndex.value = (selectedIndex.value + delta + len) % len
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
      } else if (!isLedgerScope && query.value.trim()) {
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
  background: rgba(15, 23, 42, 0.28);
  backdrop-filter: blur(2px);
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding: 13vh 16px 16px;
}

.cmd-dialog {
  width: 100%;
  max-width: 560px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 16px;
  box-shadow: 0 20px 50px rgba(15, 23, 42, 0.14);
  overflow: hidden;
}

.cmd-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  border-bottom: 1px solid #f1f5f9;
}

.cmd-search-icon {
  font-size: 17px;
  color: #2563eb;
  flex-shrink: 0;
}

.cmd-input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  font-size: 14px;
  color: #0f172a;
  background: transparent;
}

.cmd-input::placeholder {
  color: #94a3b8;
}

.cmd-esc {
  border: 1px solid #e2e8f0;
  background: #f8fafc;
  color: #64748b;
  font-size: 11px;
  font-weight: 600;
  padding: 2px 7px;
  border-radius: 6px;
  cursor: pointer;
}

.cmd-list {
  max-height: 340px;
  overflow-y: auto;
  padding: 8px;
}

.cmd-empty {
  padding: 24px 12px;
  text-align: center;
  font-size: 13px;
  color: #64748b;
}

.cmd-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border: none;
  border-radius: 10px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background 120ms ease;
}

.cmd-item.is-selected {
  background: #eff6ff;
}

.cmd-item-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  background: #f1f5f9;
  color: #475569;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.cmd-item.is-selected .cmd-item-icon {
  background: #dbeafe;
  color: #2563eb;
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
  color: #0f172a;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cmd-item-main small {
  font-size: 11.5px;
  color: #64748b;
}

.cmd-item-hint {
  font-size: 11px;
  color: #94a3b8;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  flex-shrink: 0;
}

.cmd-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 16px;
  background: #f8fafc;
  border-top: 1px solid #f1f5f9;
  font-size: 11.5px;
  color: #64748b;
}
</style>
