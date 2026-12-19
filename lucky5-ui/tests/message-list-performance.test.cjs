const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')

const source = readFileSync(
  resolve(__dirname, '../src/views/lottery/messages/index.vue'),
  'utf8'
)

test('message list keeps existing rows visible while a query is running', () => {
  assert.doesNotMatch(source, /v-loading=/)
  assert.doesNotMatch(source, /:loading=/)
  assert.match(source, /const sequence = \+\+loadSequence/)
  assert.match(source, /if \(sequence !== loadSequence\) return/)
})
