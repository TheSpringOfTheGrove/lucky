const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')

const pageSource = readFileSync(
  resolve(__dirname, '../src/views/lottery/orderHistory/index.vue'),
  'utf8'
)

test('mobile history values stay horizontal and size columns to content', () => {
  assert.match(pageSource, /class-name="history-content-column history-horizontal-column"/)
  assert.match(
    pageSource,
    /\.history-content-column\)\s*\{[^}]*width:\s*1%;[^}]*min-width:\s*min-content;[^}]*white-space:\s*nowrap;/s
  )
  assert.match(
    pageSource,
    /\.history-horizontal-column\)\s*\{[^}]*text-align:\s*left\s*!important;/s
  )
})

test('mobile history winning header is vertical', () => {
  assert.match(pageSource, /class="history-vertical-header">中奖<\/span>/)
  assert.match(
    pageSource,
    /\.history-vertical-header\s*\{[^}]*writing-mode:\s*vertical-rl;[^}]*text-orientation:\s*upright;/s
  )
})

test('mobile market header wraps vertically only while its amount column is narrow', () => {
  assert.match(
    pageSource,
    /class="history-market-header"[^>]*>[\s\S]*?<span>网<\/span><span>盘<\/span><span>下<\/span><span>单<\/span>/
  )
  assert.match(
    pageSource,
    /\.history-market-header\s*\{[^}]*display:\s*flex;[^}]*flex-wrap:\s*wrap;[^}]*width:\s*100%;/s
  )
  assert.match(
    pageSource,
    /\.history-market-header > span\s*\{[^}]*width:\s*1em;[^}]*flex:\s*0 0 1em;/s
  )
})

test('history real bet values are red without changing the header', () => {
  assert.match(pageSource, /class-name="history-content-column history-horizontal-column history-real-bet-column"/)
  assert.match(
    pageSource,
    /\.history-table :deep\(td\.history-real-bet-column\)\s*\{[^}]*color:\s*#f00;/s
  )
  assert.doesNotMatch(pageSource, /\.history-table :deep\(\.history-real-bet-column\)/)
})
