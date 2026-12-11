const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const ts = require('typescript')

const source = readFileSync(resolve(__dirname, '../src/views/lottery/utils/receipt.ts'), 'utf8')
const output = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 }
}).outputText
const moduleUnderTest = { exports: {} }
new Function('require', 'module', 'exports', output)(
  (id) => {
    if (id === '../room/replyTemplates') return { cancelSuccessText: 'tui碼成功' }
    return require(id)
  },
  moduleUnderTest,
  moduleUnderTest.exports
)

test('receipt displays bet amount with one decimal and balance with two decimals', () => {
  const value = '@会员\n【套外】:967.80\n【面积】:87057.8\n点击退码'
  assert.equal(
    moduleUnderTest.exports.receiptText(value),
    '@会员\n【套外】:967.8\n【面积】:87057.80'
  )
})

test('cancel receipt displays refund with one decimal and balance with two decimals', () => {
  const value = '@会员\n【退面积】：967.80\n【面积】：87057.8\ntui碼成功'
  assert.equal(
    moduleUnderTest.exports.receiptText(value),
    '@会员\n【退面积】：967.8\n【面积】：87057.80'
  )
})
