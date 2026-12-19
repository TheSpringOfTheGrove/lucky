const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')

const pageSource = readFileSync(
  resolve(__dirname, '../src/views/lottery/drawHistory/index.vue'),
  'utf8'
)

test('mobile draw period and result columns size to their content', () => {
  assert.match(pageSource, /class-name="draw-history-content-column draw-history-period-column"/)
  assert.match(pageSource, /class-name="draw-history-content-column draw-history-result-column"/)
  assert.match(
    pageSource,
    /\.draw-history-content-column\)\s*\{[^}]*width:\s*1%;[^}]*min-width:\s*min-content;[^}]*white-space:\s*nowrap;/s
  )
})

test('mobile draw result remains one horizontal number sequence', () => {
  assert.match(pageSource, /class="draw-history-result"/)
  assert.match(
    pageSource,
    /\.draw-history-result\s*\{[^}]*display:\s*inline-block;[^}]*white-space:\s*nowrap;/s
  )
})
