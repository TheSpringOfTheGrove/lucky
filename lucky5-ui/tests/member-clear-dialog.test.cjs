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
const lotteryApi = readFileSync(resolve(__dirname, '../src/api/lottery/index.ts'), 'utf8')
const lotteryStore = readFileSync(resolve(__dirname, '../src/store/modules/lottery.ts'), 'utf8')

test('member cleanup uses the titled warning dialog from the reference page', () => {
  assert.match(memberPage, /'member-clear-data-dialog'/)
  assert.match(memberPage, /\? '清理数据' : ''/)
  assert.match(
    memberPage,
    /清理历史流水会一并删除往期未结算的普通订单，会员积分不变。/
  )
  assert.match(memberPage, />密码<\/label/)
  assert.match(memberPage, /\? 'Password' : '请输入密码'/)
  assert.match(memberPage, /class="member-clear-dialog__cancel"[\s\S]*?>取消<\/el-button\s*>/)
  assert.match(memberPage, /class="member-clear-dialog__confirm"[\s\S]*?>确认<\/el-button\s*>/)
  assert.match(
    desktopStyles,
    /member-clear-data-dialog \.el-dialog__footer\s*\{[^}]*justify-content:\s*space-between;/s
  )
  assert.match(
    desktopStyles,
    /member-clear-data-dialog \.member-clear-dialog__cancel\s*\{[^}]*background:\s*#f4f4f4\s*!important;/s
  )
  assert.match(
    desktopStyles,
    /member-clear-data-dialog \.member-clear-dialog__confirm\s*\{[^}]*background:\s*#00c0ef\s*!important;/s
  )
  assert.match(
    mobileStyles,
    /\.el-dialog\.member-clear-data-dialog\s*\{[\s\S]*?\.el-dialog__body\s*\{[^}]*padding:\s*24px 20px 22px;/
  )
})

test('member cleanup and deletion submit the password before the protected API operation', () => {
  assert.match(memberPage, /openProtectedMemberAction\('clearAll'\)/)
  assert.match(memberPage, /openProtectedMemberAction\('clearMember', row\)/)
  assert.match(memberPage, /openProtectedMemberAction\('deleteMember', row\)/)
  assert.match(memberPage, /store\.clearMember\(row\.id, clearPassword\.value\)/)
  assert.match(memberPage, /store\.deleteMember\(row\.id, clearPassword\.value\)/)
  assert.match(lotteryApi, /clearMemberApi = \(id: string, password: string\)[\s\S]*?data: \{ password \}/)
  assert.match(lotteryApi, /deleteMemberApi = \(id: string, password: string\)[\s\S]*?data: \{ password \}/)
  assert.match(lotteryStore, /clearMember\(id: string, password: string\)/)
  assert.match(lotteryStore, /deleteMember\(id: string, password: string\)/)
})

test('copying a member link uses the requested blocking success prompt', () => {
  assert.match(memberPage, /await navigator\.clipboard\.writeText\(value\)/)
  assert.match(memberPage, /window\.alert\('复制成功'\)/)
})
