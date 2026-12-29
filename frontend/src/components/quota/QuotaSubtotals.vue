<template>
  <div class="quota-subtotals">
    <table :aria-label="label">
      <thead>
        <tr>
          <th scope="col">{{ label }}</th>
          <th scope="col">计入 / 全部</th>
          <th v-for="column in amountColumns" :key="column.key" scope="col">{{ column.label }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.label">
          <th scope="row">{{ row.label }}</th>
          <td>
            <template v-if="filterBasisText(row.summary?.filterBasis)">
              {{ row.summary.filterBasis.includedRowCount }} / {{ row.summary.filterBasis.totalRowCount }}
            </template>
            <template v-else>—</template>
          </td>
          <td v-for="column in amountColumns" :key="column.key">
            {{ moneyText(row.summary?.[column.key]) }}
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<script setup>
  import { amountColumns, filterBasisText, moneyText } from '@/utils/ledgerView'

  defineProps({
    label: { type: String, required: true },
    rows: { type: Array, required: true }
  })
</script>

<style scoped>
.quota-subtotals {
  width: 100%;
  overflow-x: auto;
  margin-block: 6px 10px;
  border: 1px solid var(--border);
  border-radius: var(--ld-radius-sm);
  background: var(--surface);
}
table {
  width: 100%;
  border-collapse: collapse;
  white-space: nowrap;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  color: var(--text);
}
th, td {
  padding: 6px 10px;
  text-align: right;
  border-bottom: 1px solid var(--border-muted);
}
th:first-child {
  text-align: left;
  position: sticky;
  left: 0;
  background: inherit;
}
tbody tr { background: var(--surface); }
tbody tr:hover { background: var(--surface-hover); }
tbody tr:last-child > * { border-bottom: 0; }
thead tr { background: var(--surface-sunken); }
td { font-family: var(--font-mono); }
thead { background: var(--surface-sunken); color: var(--muted); }
</style>
