const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const test = require('node:test')

const root = resolve(__dirname, '..')

test('disables mobile scaling for public rooms and admin routes', () => {
  const html = readFileSync(resolve(root, 'index.html'), 'utf8')
  const main = readFileSync(resolve(root, 'src/main.ts'), 'utf8')
  const styles = readFileSync(resolve(root, 'src/styles/index.scss'), 'utf8')

  assert.match(html, /minimum-scale=1\.0/)
  assert.match(html, /maximum-scale=1\.0/)
  assert.match(html, /user-scalable=no/)
  assert.match(main, /\['gesturestart', 'gesturechange', 'gestureend'\]/)
  assert.match(main, /event\.touches\.length > 1/)
  assert.match(styles, /touch-action:\s*pan-x pan-y/)
})
