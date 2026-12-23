<template>
  <el-dialog
    :model-value="modelValue"
    title="生成审查意见草稿"
    width="min(760px, 94vw)"
    append-to-body
    destroy-on-close
    class="review-draft-dialog"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <div class="rd-wrap">
      <!-- 顶部水印提示条 + 来源徽章 -->
      <div class="rd-watermark-bar">
        <div class="rd-wm-left">
          <span class="rd-wm-dot" aria-hidden="true"></span>
          <span>{{ watermarkText }}</span>
        </div>
        <div class="rd-wm-right">
          <span v-if="isManuallyEdited" class="rd-edited-tag">含人工修订</span>
          <SourceBadge
            v-if="sourceMeta"
            :source-meta="sourceMeta"
            @retry="handleRegenerate"
          />
        </div>
      </div>

      <!-- 模板切换 -->
      <div class="rd-controls">
        <span class="rd-label">草稿模板</span>
        <div class="rd-seg">
          <button
            v-for="item in templateOptions"
            :key="item.value"
            type="button"
            class="rd-seg-btn"
            :class="{ 'is-active': selectedTemplate === item.value }"
            :disabled="loading"
            @click="switchTemplate(item.value)"
          >
            {{ item.label }}
          </button>
        </div>
      </div>

      <!-- 可编辑 5 段结构草稿 -->
      <div class="rd-editor-wrap">
        <div v-if="loading" class="rd-loading-overlay">正在基于只读事实包生成草稿…</div>
        <el-input
          v-model="draftText"
          type="textarea"
          :rows="15"
          resize="vertical"
          placeholder="点击重新生成以基于最新只读事实包起草 5 段审查意见…"
          class="rd-textarea"
          @input="handleManualEdit"
        />
      </div>

      <div v-if="errorMsg" class="rd-error">{{ errorMsg }}</div>
    </div>

    <template #footer>
      <div class="rd-footer">
        <span class="rd-footer-hint">仅作复核参考，不会自动写入台账或提交审批</span>
        <div class="rd-footer-btns">
          <el-button :loading="loading" @click="handleRegenerate">重新生成</el-button>
          <el-button @click="handleCopy">复制文本</el-button>
          <el-button type="primary" :disabled="!draftText.trim()" @click="handleApply">
            填入意见框
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<script>
import { ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { generateDraftReview } from '@/api/ai'
import SourceBadge from './SourceBadge.vue'

const DEFAULT_WATERMARK = 'AI 审查意见草稿 · 仅供复核参考，需经办/审查人签批确认'

const TEMPLATE_OPTIONS = [
  { value: 'monitoring', label: '授信定期监测' },
  { value: 'warning', label: '预警处置建议' },
  { value: 'scenario', label: '额度调整测算' }
]

export default {
  name: 'ReviewDraftModal',
  components: { SourceBadge },
  props: {
    modelValue: { type: Boolean, default: false },
    defaultTemplate: { type: String, default: 'monitoring' },
    customerId: { type: String, default: '' },
    scenarioSnapshot: { type: Object, default: null },
    analysisContext: { type: String, default: '' }
  },
  emits: ['update:modelValue', 'apply'],
  setup(props, { emit }) {
    const templateOptions = TEMPLATE_OPTIONS
    const selectedTemplate = ref(props.defaultTemplate || 'monitoring')
    const draftText = ref('')
    const originalGeneratedText = ref('')
    const isManuallyEdited = ref(false)
    const sourceMeta = ref(null)
    const watermarkText = ref(DEFAULT_WATERMARK)
    const loading = ref(false)
    const errorMsg = ref('')

    const fetchDraft = async (templateType = selectedTemplate.value) => {
      loading.value = true
      errorMsg.value = ''
      try {
        const res = await generateDraftReview({
          templateType,
          customerId: props.customerId || undefined,
          scenarioSnapshot: props.scenarioSnapshot || undefined,
          analysisContext: props.analysisContext || undefined
        })
        const data = (res && res.data) || {}
        const text = data.draftText || ''
        draftText.value = text
        originalGeneratedText.value = text
        isManuallyEdited.value = false
        sourceMeta.value = data.sourceMeta || {
          mode: 'fallback',
          provider: 'uqms-rule-engine',
          ruleVersion: 'v1.0',
          degradeReason: 'MISSING_SOURCE_META'
        }
        watermarkText.value = data.watermark || DEFAULT_WATERMARK
      } catch (err) {
        errorMsg.value = (err && err.message) || '生成草稿失败，请稍后重试。'
        sourceMeta.value = {
          mode: 'fallback',
          provider: 'uqms-rule-engine',
          ruleVersion: 'v1.0',
          degradeReason: 'REQUEST_FAILED'
        }
      } finally {
        loading.value = false
      }
    }

    const confirmIfEdited = async () => {
      if (!isManuallyEdited.value) return true
      try {
        await ElMessageBox.confirm('覆盖当前人工编辑内容？', '确认重新生成', {
          confirmButtonText: '确认覆盖',
          cancelButtonText: '取消',
          type: 'warning'
        })
        return true
      } catch (_) {
        return false
      }
    }

    const switchTemplate = async (nextType) => {
      if (nextType === selectedTemplate.value && draftText.value) return
      const ok = await confirmIfEdited()
      if (!ok) return
      selectedTemplate.value = nextType
      await fetchDraft(nextType)
    }

    const handleRegenerate = async () => {
      const ok = await confirmIfEdited()
      if (!ok) return
      await fetchDraft(selectedTemplate.value)
    }

    const handleManualEdit = () => {
      isManuallyEdited.value = draftText.value !== originalGeneratedText.value
    }

    const handleCopy = async () => {
      const text = draftText.value.trim()
      if (!text) return
      try {
        if (navigator.clipboard && navigator.clipboard.writeText) {
          await navigator.clipboard.writeText(text)
        } else {
          const ta = document.createElement('textarea')
          ta.value = text
          ta.style.position = 'fixed'
          ta.style.opacity = '0'
          document.body.appendChild(ta)
          ta.select()
          document.execCommand('copy')
          document.body.removeChild(ta)
        }
        ElMessage.success('草稿已复制到剪贴板')
      } catch (_) {
        ElMessage.error('复制失败，请手动选中文本复制')
      }
    }

    const handleApply = () => {
      const text = draftText.value.trim()
      if (!text) return
      emit('apply', {
        text,
        templateType: selectedTemplate.value,
        edited: isManuallyEdited.value,
        sourceMeta: sourceMeta.value
      })
      emit('update:modelValue', false)
      ElMessage.success('已回填草稿至意见框（未自动提交审批）')
    }

    watch(() => props.modelValue, (open) => {
      if (open) {
        selectedTemplate.value = props.defaultTemplate || 'monitoring'
        fetchDraft(selectedTemplate.value)
      }
    })

    return {
      templateOptions,
      selectedTemplate,
      draftText,
      isManuallyEdited,
      sourceMeta,
      watermarkText,
      loading,
      errorMsg,
      switchTemplate,
      handleRegenerate,
      handleManualEdit,
      handleCopy,
      handleApply
    }
  }
}
</script>

<style scoped>
.rd-wrap {
  display: flex;
  flex-direction: column;
  gap: 12px;
  color: var(--ld-ink-900);
}

.rd-watermark-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 9px 12px;
  border-radius: 10px;
  background: var(--ft-amber-bg);
  border: 1px solid var(--ft-amber-border);
  font-size: 12px;
  font-weight: 600;
  color: var(--ft-amber);
}

.rd-wm-left,
.rd-wm-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.rd-wm-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--ft-amber);
}

.rd-edited-tag {
  font-size: 11px;
  font-weight: 700;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--ft-primary-soft);
  border: 1px solid var(--ft-primary-border);
  color: var(--ft-primary);
}

.rd-controls {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.rd-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ld-ink-700);
}

.rd-seg {
  display: inline-flex;
  gap: 4px;
  padding: 3px;
  border-radius: 9px;
  background: var(--surface-sunken);
  border: 1px solid var(--ft-border);
}

.rd-seg-btn {
  border: none;
  background: transparent;
  padding: 5px 12px;
  border-radius: 7px;
  font-size: 12.5px;
  color: var(--ld-ink-500);
  cursor: pointer;
}

.rd-seg-btn.is-active {
  background: var(--ft-surface);
  color: var(--ld-ink-900);
  font-weight: 600;
  box-shadow: var(--ld-shadow-1);
}

.rd-editor-wrap {
  position: relative;
}

.rd-loading-overlay {
  position: absolute;
  inset: 0;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.78);
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ft-primary);
}

.rd-textarea :deep(textarea) {
  font-size: 13px;
  line-height: 1.65;
  color: var(--ld-ink-900);
  background: var(--ft-surface);
}

.rd-error {
  font-size: 12px;
  color: var(--ft-coral);
  background: var(--ft-coral-bg);
  border: 1px solid var(--ft-coral-border);
  border-radius: 8px;
  padding: 8px 10px;
}

.rd-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  width: 100%;
}

.rd-footer-hint {
  font-size: 11.5px;
  color: var(--ld-ink-500);
}

.rd-footer-btns {
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
