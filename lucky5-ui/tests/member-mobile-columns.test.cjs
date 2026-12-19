const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')

const memberPage = readFileSync(
  resolve(__dirname, '../src/views/lottery/member/index.vue'),
  'utf8'
)
const legacyTable = readFileSync(
  resolve(__dirname, '../src/components/LegacyTable/index.ts'),
  'utf8'
)
const mobileStyles = readFileSync(resolve(__dirname, '../src/styles/admin-mobile.scss'), 'utf8')

test('member columns can use compact widths only on mobile', () => {
  assert.match(legacyTable, /definition\?\.mobileWidth \?\? definition\?\.\['mobile-width'\]/)
  assert.match(memberPage, /label="积分"[^>]*mobile-width="36"/)
  assert.match(memberPage, /label="投分"[^>]*mobile-width="36"/)
  assert.match(memberPage, /label="盈亏"[^>]*mobile-width="36"/)
  assert.match(mobileStyles, /legacy-mobile-table--member-scroll[\s\S]*?padding:\s*4px 3px;/)
})

test('automatic proxy header is vertical on mobile', () => {
  assert.match(memberPage, /class="member-auto-proxy-header"[^>]*>[\s\S]*?<span>自<\/span><span>动<\/span><span>托<\/span>/)
  assert.match(
    mobileStyles,
    /\.member-auto-proxy-header\s*\{[^}]*flex-direction:\s*column;[^}]*width:\s*1em;/s
  )
})
