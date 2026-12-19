const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { runInNewContext } = require('node:vm')
const ts = require('typescript')

const source = readFileSync(resolve(__dirname, '../src/views/lottery/room/replyTemplates.ts'), 'utf8')
const compiled = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 }
}).outputText
const templateExports = {}
runInNewContext(compiled, { exports: templateExports })
const { roomAmountRecordPresentation, roomReplyTemplates, transferPendingReply } = templateExports

test('open transition uses the requested traditional start wording', () => {
  assert.equal(roomReplyTemplates.issueTransition('OPEN'), '^^★★★開始-答题★★★')
  assert.equal(roomReplyTemplates.issueTransition('CLOSED'), '^^★★★停止-上课★★★')
})

test('rebate credit never creates a fake withdrawal request', () => {
  const result = roomAmountRecordPresentation({
    type: '返水',
    status: '已通过',
    remark: '普通 191.52 / 龙虎 0.00',
    amount: 191.52,
    recordSource: 'REBATE'
  })
  assert.equal(result.memberCommand, '')
  assert.equal(result.relatedCommandType, 'FLOW_REBATE')
  assert.equal(result.robotReply, '返水已入账')
})

test('rebate source takes priority over an inconsistent transfer type', () => {
  const result = roomAmountRecordPresentation({
    type: '下分',
    status: '已通过',
    remark: '系统发放',
    amount: 191.52,
    recordSource: 'REBATE'
  })
  assert.equal(result.memberCommand, '')
  assert.equal(result.relatedCommandType, 'FLOW_REBATE')
  assert.equal(result.robotReply, '返水已入账')
})

test('actual member withdrawal keeps its existing request bubbles', () => {
  const result = roomAmountRecordPresentation({
    type: '下分',
    status: '已通过',
    remark: '网页群消息申请',
    amount: 191.52,
    recordSource: 'PLAYER'
  })
  assert.equal(result.memberCommand, '下191.52')
  assert.equal(result.relatedCommandType, 'WITHDRAW_REQUEST')
  assert.equal(result.robotReply, '下分申请已通过')
})

test('manual transfer does not fabricate a member command', () => {
  const result = roomAmountRecordPresentation({
    type: '上分',
    status: '已通过',
    remark: '后台手动操作',
    amount: 10,
    recordSource: 'PLAYER'
  })
  assert.equal(result.memberCommand, '')
  assert.equal(result.relatedCommandType, 'DEPOSIT_REQUEST')
  assert.equal(result.robotReply, '上分已通过')
})

test('admin top-up is not synthesized because its persisted approval reply is shown instead', () => {
  const result = roomAmountRecordPresentation({
    member: '22232',
    type: '上分',
    status: '已通过',
    remark: '后台即时操作',
    amount: 10000,
    recordSource: 'ADMIN'
  })
  assert.equal(result.memberCommand, '')
  assert.equal(result.hidden, true)
})

test('admin withdrawal is not synthesized because its persisted approval reply is shown instead', () => {
  const result = roomAmountRecordPresentation({
    member: '22232',
    type: '下分',
    status: '已通过',
    remark: '后台即时操作',
    amount: 250.5,
    recordSource: 'ADMIN'
  })
  assert.equal(result.memberCommand, '')
  assert.equal(result.hidden, true)
})

test('member top-up still keeps the member request and audit reply', () => {
  const result = roomAmountRecordPresentation({
    member: '22232',
    type: '上分',
    status: '已通过',
    remark: '网页群消息申请',
    amount: 100,
    recordSource: 'PLAYER'
  })
  assert.equal(result.memberCommand, '上100.00')
  assert.equal(result.hidden, false)
  assert.equal(result.plainRobotReply, false)
  assert.equal(result.robotReply, '上分申请已通过')
})

test('completed member top-up keeps the original waiting reply before approval', () => {
  assert.equal(
    transferPendingReply({
      member: '半城',
      commandType: 'DEPOSIT_REQUEST',
      reply: '@半城\n审批通过[加油4000.00]\n现在:4405.63'
    }),
    '@半城\n请稍后'
  )
})

test('automatic proxy top-up is an internal transfer without a fake waiting reply', () => {
  assert.equal(
    transferPendingReply({
      member: '测试01',
      commandType: 'DEPOSIT_REQUEST',
      reply: '@测试01\n审批通过[加油10000.00]\n现在:10000.00',
      messageType: 'AUTO_PROXY'
    }),
    ''
  )
})

test('pending transfer and admin transfer do not create duplicate waiting replies', () => {
  assert.equal(
    transferPendingReply({
      member: '半城',
      commandType: 'DEPOSIT_REQUEST',
      reply: '@半城\n请稍等'
    }),
    ''
  )
  assert.equal(
    transferPendingReply({
      member: '半城',
      commandType: 'DEPOSIT_REQUEST',
      reply: '@半城\n请稍后'
    }),
    ''
  )
  assert.equal(
    transferPendingReply({
      member: '半城',
      commandType: 'DEPOSIT_REQUEST',
      reply: '@半城\n审批通过[加油4000.00]\n现在:4405.63',
      adminTransfer: true
    }),
    ''
  )
})
