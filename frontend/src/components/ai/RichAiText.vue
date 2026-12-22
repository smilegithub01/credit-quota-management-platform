<template>
  <div class="rich-ai-text">
    <template v-for="(seg, idx) in segments" :key="idx">
      <FactCapsule
        v-if="seg.type === 'fact'"
        :fact="factsMap[seg.factId] || null"
        :fallback-text="seg.raw"
        :snapshot-at="snapshotAt"
      />
      <span
        v-else
        class="rich-ai-chunk"
        v-html="renderChunk(seg.value)"
      ></span>
    </template>
  </div>
</template>

<script>
import { computed } from 'vue'
import FactCapsule from './FactCapsule.vue'
import { splitFactSegments, renderSafeMarkdown } from '@/utils/aiMarkdown'

export default {
  name: 'RichAiText',
  components: { FactCapsule },
  props: {
    content: {
      type: String,
      default: ''
    },
    facts: {
      type: Array,
      default: () => []
    },
    unverifiedNumbers: {
      type: Array,
      default: () => []
    },
    snapshotAt: {
      type: String,
      default: ''
    }
  },
  setup(props) {
    const factsMap = computed(() => {
      const map = {}
      if (Array.isArray(props.facts)) {
        props.facts.forEach((f) => {
          if (f && f.id) {
            map[f.id] = f
          }
        })
      }
      return map
    })

    const segments = computed(() => splitFactSegments(props.content))

    const renderChunk = (text) =>
      renderSafeMarkdown(text, { unverifiedNumbers: props.unverifiedNumbers })

    return {
      factsMap,
      segments,
      renderChunk
    }
  }
}
</script>

<style scoped>
.rich-ai-text {
  font-size: 12.5px;
  color: var(--ld-ink-700);
  line-height: 1.6;
  word-break: break-word;
  overflow-wrap: anywhere;
  max-width: 100%;
}

.rich-ai-chunk :deep(p) {
  display: inline;
  margin: 0;
}

.rich-ai-chunk :deep(.cp-md-h) {
  display: block;
  margin: 8px 0 4px;
  font-weight: 600;
  color: var(--ld-ink-900);
  line-height: 1.4;
}

.rich-ai-chunk :deep(.cp-md-h1) { font-size: 13.5px; }
.rich-ai-chunk :deep(.cp-md-h2) { font-size: 13px; }
.rich-ai-chunk :deep(.cp-md-h3),
.rich-ai-chunk :deep(.cp-md-h4) { font-size: 12.5px; }

.rich-ai-chunk :deep(strong) {
  font-weight: 600;
  color: var(--ld-ink-900);
}

.rich-ai-chunk :deep(ul),
.rich-ai-chunk :deep(ol) {
  margin: 4px 0;
  padding-left: 18px;
}

.rich-ai-chunk :deep(ol) {
  list-style-type: decimal;
}

.rich-ai-chunk :deep(ul) {
  list-style-type: disc;
}

.rich-ai-chunk :deep(li) {
  margin: 2px 0;
}

.rich-ai-chunk :deep(blockquote) {
  margin: 6px 0;
  padding: 5px 9px;
  border-left: 3px solid var(--ld-paper-300);
  background: var(--ft-surface-subtle);
  color: var(--ld-ink-500);
  font-size: 12px;
  border-radius: 0 6px 6px 0;
}

.rich-ai-chunk :deep(.cp-md-hr) {
  border: none;
  border-top: 1px solid var(--ft-border);
  margin: 8px 0;
}

.rich-ai-chunk :deep(.cp-md-table-wrap) {
  width: 100%;
  max-width: 100%;
  overflow-x: auto;
  margin: 6px 0;
  border: 1px solid var(--ft-border);
  border-radius: 6px;
  background: var(--ft-surface);
}

.rich-ai-chunk :deep(.cp-md-table) {
  width: 100%;
  border-collapse: collapse;
  font-size: 11px;
  line-height: 1.45;
  white-space: nowrap;
}

.rich-ai-chunk :deep(.cp-md-table th) {
  background: var(--ft-surface-subtle);
  color: var(--ld-ink-700);
  font-weight: 600;
  text-align: left;
  padding: 5px 8px;
  border-bottom: 1px solid var(--ft-border);
}

.rich-ai-chunk :deep(.cp-md-table td) {
  padding: 4px 8px;
  color: var(--ld-ink-700);
  border-bottom: 1px solid var(--border);
  font-variant-numeric: tabular-nums;
}

.rich-ai-chunk :deep(.cp-md-table tbody tr:last-child td) {
  border-bottom: none;
}

.rich-ai-chunk :deep(code) {
  font-family: ui-monospace, 'JetBrains Mono', SFMono-Regular, Menlo, monospace;
  font-size: 11px;
  background: var(--surface-sunken);
  color: var(--text);
  border: 1px solid var(--border);
  padding: 1px 4px;
  border-radius: 4px;
}

.rich-ai-chunk :deep(.ai-rule-code) {
  font-family: ui-monospace, 'JetBrains Mono', SFMono-Regular, Menlo, monospace;
  font-size: 11px;
  font-weight: 600;
  color: var(--ai);
  background: var(--ai-bg);
  border: 1px solid var(--ai-border);
  padding: 0 4px;
  border-radius: 4px;
  white-space: nowrap;
}

.rich-ai-chunk :deep(.ai-unverified-num) {
  border-bottom: 1px dashed var(--ft-amber);
  background: var(--ft-amber-bg);
  color: var(--ld-ink-900);
  padding: 0 2px;
  border-radius: 3px;
  cursor: help;
}
</style>
