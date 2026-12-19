const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')

const pageSource = readFileSync(
  resolve(__dirname, '../src/views/lottery/amountRecord/index.vue'),
  'utf8'
)

test('mobile amount score stays horizontal and sizes to its content', () => {
  assert.match(pageSource, /class-name="amount-record-score-column"/)
  assert.match(pageSource, /class="amount-record-score"/)
  assert.match(
    pageSource,
    /\.amount-record-score-column\)\s*\{[^}]*width:\s*1%;[^}]*min-width:\s*min-content;[^}]*white-space:\s*nowrap;/s
  )
})

test('mobile amount record operation column is vertical and compact', () => {
  assert.match(pageSource, /class-name="amount-record-operation-column"/)
  assert.match(pageSource, /class="amount-record-operation-header">操作/)
  assert.match(
    pageSource,
    /\.amount-record-operation-column\)\s*\{[^}]*width:\s*34px;[^}]*min-width:\s*34px;[^}]*max-width:\s*34px;/s
  )
  assert.match(
    pageSource,
    /\.amount-record-operation-header,[\s\S]*?\.amount-record-operation-status\s*\{[^}]*writing-mode:\s*vertical-rl;/s
  )
})

test('mobile pending audit actions use compact check and cross symbols', () => {
  assert.match(pageSource, /class="amount-record-action-symbol"[^>]*>√<\/span>/)
  assert.match(pageSource, /class="amount-record-action-symbol"[^>]*>×<\/span>/)
  assert.match(
    pageSource,
    /\.amount-record-operation-actions :deep\(\.el-button\)\s*\{[^}]*width:\s*26px;[^}]*height:\s*26px;/s
  )
  assert.match(pageSource, /\.amount-record-action-text\s*\{[^}]*display:\s*none;/s)
  assert.match(
    pageSource,
    /\.amount-record-action-symbol\s*\{[^}]*display:\s*inline;[^}]*font-size:\s*18px;/s
  )
})

test('mobile status is vertical and creation time is compact on two lines', () => {
  assert.match(pageSource, /class-name="amount-record-status-column"/)
  assert.match(pageSource, /class="amount-record-status-header">状态/)
  assert.match(pageSource, /class="amount-record-status-value"/)
  assert.match(
    pageSource,
    /\.amount-record-status-column\)\s*\{[^}]*width:\s*34px;[^}]*min-width:\s*34px;[^}]*max-width:\s*34px;/s
  )
  assert.match(
    pageSource,
    /\.amount-record-status-header,[\s\S]*?\.amount-record-status-value\s*\{[^}]*writing-mode:\s*vertical-rl;/s
  )
  assert.match(pageSource, /class-name="amount-record-created-time-column"/)
  assert.match(pageSource, /class="amount-record-created-time"/)
  assert.match(
    pageSource,
    /\.amount-record-created-time-column\)\s*\{[^}]*width:\s*1%;[^}]*min-width:\s*min-content;[^}]*white-space:\s*nowrap;/s
  )
  assert.match(
    pageSource,
    /\.amount-record-created-time\s*\{[^}]*flex-direction:\s*column;[^}]*white-space:\s*nowrap;/s
  )
})
