const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')

const memberPage = readFileSync(resolve(__dirname, '../src/views/lottery/member/index.vue'), 'utf8')
const desktopStyles = readFileSync(
  resolve(__dirname, '../src/styles/admin-legacy-theme.scss'),
  'utf8'
)
const mobileStyles = readFileSync(resolve(__dirname, '../src/styles/admin-mobile.scss'), 'utf8')

test('member cleanup uses the password confirmation dialog from the reference page', () => {
  assert.match(memberPage, /class="lucky-dialog member-clear-dialog"/)
  assert.match(memberPage, /:show-close="false"/)
  assert.match(memberPage, /placeholder="请输入密码"/)
  assert.match(memberPage, /class="member-clear-dialog__cancel"[\s\S]*?>取消<\/el-button\s*>/)
  assert.match(memberPage, /class="member-clear-dialog__confirm"[\s\S]*?>确认<\/el-button\s*>/)
  assert.match(
    desktopStyles,
    /member-clear-dialog \.el-dialog__footer\s*\{[^}]*flex-direction:\s*column;[^}]*gap:\s*10px;/s
  )
  assert.match(
    desktopStyles,
    /member-clear-dialog \.member-clear-dialog__cancel\s*\{[^}]*background:\s*#00c0ef\s*!important;/s
  )
  assert.match(
    desktopStyles,
    /member-clear-dialog \.member-clear-dialog__confirm\s*\{[^}]*background:\s*#dd4b39\s*!important;/s
  )
  assert.match(
    mobileStyles,
    /\.el-dialog\.member-clear-dialog\s*\{[\s\S]*?\.el-dialog__body\s*\{[^}]*padding:\s*30px;/
  )
})
