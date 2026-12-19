const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { runInNewContext } = require('node:vm')
const ts = require('typescript')

const pageSource = readFileSync(
  resolve(__dirname, '../src/views/lottery/orderInfo/index.vue'),
  'utf8'
)
const utilitySource = readFileSync(
  resolve(__dirname, '../src/views/lottery/orderInfo/time.ts'),
  'utf8'
)
const compiled = ts.transpileModule(utilitySource, {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 }
}).outputText
const context = { exports: {} }
runInNewContext(compiled, context)
const { splitOrderCreatedAt } = context.exports

test('order creation time splits into a date line and a time line', () => {
  const normal = splitOrderCreatedAt('2026-12-20 04:55:36')
  assert.equal(normal.date, '2026-12-20')
  assert.equal(normal.time, '04:55:36')
  const iso = splitOrderCreatedAt('2026-12-20T04:55:36.123')
  assert.equal(iso.date, '2026-12-20')
  assert.equal(iso.time, '04:55:36')
})

test('mobile order period sizes to content and creation time uses two lines', () => {
  assert.match(pageSource, /class-name="order-period-column"/)
  assert.match(pageSource, /class-name="order-created-time-column"/)
  assert.match(
    pageSource,
    /\.order-period-column\),[\s\S]*?\.order-created-time-column\)\s*\{[^}]*width:\s*1%;[^}]*min-width:\s*min-content;[^}]*white-space:\s*nowrap;/s
  )
  assert.match(
    pageSource,
    /\.order-created-time\s*\{[^}]*flex-direction:\s*column;[^}]*gap:\s*0;/s
  )
})

test('mobile order text reserves six characters and total amount stays horizontal', () => {
  assert.match(pageSource, /class-name="order-text-cell"/)
  assert.match(pageSource, /class-name="order-amount-column"/)
  assert.match(pageSource, /class="order-amount-value"/)
  assert.match(
    pageSource,
    /\.order-text-cell\)\s*\{[^}]*width:\s*calc\(6em \+ 16px\);[^}]*min-width:\s*calc\(6em \+ 16px\);[^}]*max-width:\s*calc\(6em \+ 16px\);/s
  )
  assert.match(
    pageSource,
    /\.order-amount-column\)\s*\{[^}]*width:\s*1%;[^}]*min-width:\s*min-content;[^}]*white-space:\s*nowrap;/s
  )
  assert.match(pageSource, /\.order-amount-value\s*\{[^}]*white-space:\s*nowrap;/s)
})
