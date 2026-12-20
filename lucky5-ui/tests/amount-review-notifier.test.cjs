const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { runInNewContext } = require('node:vm')
const ts = require('typescript')

const utilitySource = readFileSync(
  resolve(__dirname, '../src/utils/amountReviewNotices.ts'),
  'utf8'
)
const componentSource = readFileSync(
  resolve(__dirname, '../src/layout/components/AmountReviewNotifier.vue'),
  'utf8'
)
const audioSource = readFileSync(
  resolve(__dirname, '../src/utils/amountReviewAlert.ts'),
  'utf8'
)
const loginSource = readFileSync(
  resolve(__dirname, '../src/views/Login/components/LoginForm.vue'),
  'utf8'
)
const compiled = ts.transpileModule(utilitySource, {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 }
}).outputText
const context = { exports: {} }
runInNewContext(compiled, context)

test('only unseen pending review ids trigger a notification', () => {
  const notices = [
    { id: '1', type: '上分' },
    { id: '2', type: '下分' },
    { id: '3', type: '上分' }
  ]
  const unseen = context.exports.unseenAmountReviewNotices(notices, new Set(['1', '3']))
  assert.deepEqual(JSON.parse(JSON.stringify(unseen)), [{ id: '2', type: '下分' }])
})

test('up and down reviews keep distinct alert types', () => {
  const types = context.exports.amountReviewNoticeTypes([
    { id: '1', type: '上分' },
    { id: '2', type: '上分' },
    { id: '3', type: '下分' }
  ])
  assert.deepEqual(JSON.parse(JSON.stringify(types)), ['上分', '下分'])
})

test('notifier polls globally, vibrates and retries audio after browser interaction', () => {
  assert.match(componentSource, /POLL_INTERVAL\s*=\s*5_000/)
  assert.match(componentSource, /setInterval\(\(\) => void checkPendingReviews\(\), POLL_INTERVAL\)/)
  assert.match(componentSource, /vibrateForAmountReview\(type\)/)
  assert.match(componentSource, /document\.addEventListener\('pointerdown', flushBlockedAlerts\)/)
  assert.match(componentSource, /id: String\(notice\.id\)/)
  assert.doesNotMatch(componentSource, /notices\.forEach\(\(notice\) => seenIds\.add\(notice\.id\)\)/)
  assert.match(componentSource, /点击开启审核提示音/)
  assert.match(loginSource, /void unlockAmountReviewAlertAudio\(\)/)
  assert.match(audioSource, /lottery\/shang\.wav/)
  assert.match(audioSource, /lottery\/xian\.wav/)
  assert.match(audioSource, /type === '上分' \? topUpAudioUrl : withdrawAudioUrl/)
  assert.match(audioSource, /decodeAudioData\(await response\.arrayBuffer\(\)\)/)
  assert.match(audioSource, /source\.start\(\)/)
  assert.match(audioSource, /new Audio\(audioUrl\)/)
  assert.match(audioSource, /alertAudio\.volume = 1/)
  assert.match(audioSource, /alertAudio\.playbackRate = 1/)
  assert.match(audioSource, /navigator\.vibrate\(pattern\)/)
})
