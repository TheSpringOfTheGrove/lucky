const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')

const roomSource = readFileSync(resolve(__dirname, '../src/views/lottery/room/index.vue'), 'utf8')

test('wide room receipts keep each saved command on one visual line', () => {
  assert.match(roomSource, /'chat-message-receipt': message\.type === 'order'/)
  assert.match(
    roomSource,
    /'chat-message-summary': message\.issueSequenceRole === 'PERIOD_SUMMARY'/
  )
  assert.match(
    roomSource,
    /@media \(width >= 900px\)[\s\S]*?\.chat-message-receipt \.chat-bubble pre\.reference-receipt,\s*\.chat-message-summary \.chat-bubble > pre\s*\{[\s\S]*?overflow-x: auto;[\s\S]*?white-space: pre;/
  )
  assert.match(
    roomSource,
    /\.chat-message-summary \.chat-bubble > pre\s*\{[\s\S]*?overflow-x: auto;[\s\S]*?white-space: pre;/
  )
})
