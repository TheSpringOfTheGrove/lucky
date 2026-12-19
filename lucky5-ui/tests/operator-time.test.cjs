const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { runInNewContext } = require('node:vm')
const ts = require('typescript')

const utilitySource = readFileSync(
  resolve(__dirname, '../src/views/lottery/operator/time.ts'),
  'utf8'
)
const pageSource = readFileSync(
  resolve(__dirname, '../src/views/lottery/operator/index.vue'),
  'utf8'
)
const compiled = ts.transpileModule(utilitySource, {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 }
}).outputText
const context = { exports: {} }
runInNewContext(compiled, context)
const { formatOperatorTime } = context.exports

test('operator creation time uses a single standard date-time line', () => {
  assert.equal(formatOperatorTime('2026-12-20 01:39:41'), '2026-12-20 01:39:41')
  assert.equal(formatOperatorTime('2026-12-20T01:39:41'), '2026-12-20 01:39:41')
  assert.equal(formatOperatorTime('2026-12-20T01:39:41.123'), '2026-12-20 01:39:41')
})

test('operator mobile creation time column does not split digits', () => {
  assert.match(pageSource, /class-name="operator-time-column"/)
  assert.match(pageSource, /formatOperatorTime\(row\.time\)/)
  assert.match(pageSource, /\.operator-time-column\)\s*\{[^}]*min-width:\s*146px;[^}]*white-space:\s*nowrap;/s)
})
