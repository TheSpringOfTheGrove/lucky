const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')

const mobileStyles = readFileSync(resolve(__dirname, '../src/styles/admin-mobile.scss'), 'utf8')

test('mobile member nicknames wrap after two Chinese characters', () => {
  const nickname = mobileStyles.match(
    /body\.lucky-admin-theme \.legacy-mobile-table--member-scroll\s*\{[\s\S]*?\.member-name\s*\{([^}]+)\}/
  )?.[1]
  assert.ok(nickname)
  assert.match(nickname, /width:\s*2em;/)
  assert.match(nickname, /min-width:\s*2em;/)
  assert.match(nickname, /max-width:\s*2em;/)
  assert.match(nickname, /white-space:\s*normal\s*!important;/)
  assert.match(nickname, /overflow-wrap:\s*anywhere\s*!important;/)
  assert.match(nickname, /word-break:\s*break-all\s*!important;/)
})
