const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { runInNewContext } = require('node:vm')
const ts = require('typescript')

const utilitySource = readFileSync(
  resolve(__dirname, '../src/views/lottery/presetOrder/time.ts'),
  'utf8'
)
const pageSource = readFileSync(
  resolve(__dirname, '../src/views/lottery/presetOrder/index.vue'),
  'utf8'
)
const compiled = ts.transpileModule(utilitySource, {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 }
}).outputText
const context = { exports: {} }
runInNewContext(compiled, context)
const { formatPresetCreatedAt } = context.exports

test('preset order creation time uses the reference ISO display', () => {
  assert.equal(formatPresetCreatedAt('2026-12-15 00:19:29'), '2026-12-15T00:19:29')
  assert.equal(formatPresetCreatedAt('2026-12-15T00:19:29'), '2026-12-15T00:19:29')
  assert.equal(formatPresetCreatedAt('2026-12-15T00:19:29.123'), '2026-12-15T00:19:29')
})

test('preset order time column keeps enough width to avoid fragmented digits', () => {
  assert.match(pageSource, /class-name="preset-created-time-column"/)
  assert.match(pageSource, /\.preset-created-time-column\)\s*\{[^}]*min-width:\s*116px;/s)
  assert.match(pageSource, /formatPresetCreatedAt\(row\.createdAt\)/)
})
