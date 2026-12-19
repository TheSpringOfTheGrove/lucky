const { test } = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { runInNewContext } = require('node:vm')
const ts = require('typescript')

const source = readFileSync(
  resolve(__dirname, '../src/layout/components/Menu/src/Menu.vue'),
  'utf8'
)
const mobileStyles = readFileSync(resolve(__dirname, '../src/styles/admin-mobile.scss'), 'utf8')
const layoutSource = readFileSync(
  resolve(__dirname, '../src/layout/components/useRenderLayout.tsx'),
  'utf8'
)
const script = source.match(/<script lang="tsx">([\s\S]*?)<\/script>/)[1]
const ast = ts.createSourceFile('Menu.tsx', script, ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX)
let handler
function visit(node) {
  if (ts.isVariableDeclaration(node) && node.name.getText(ast) === 'menuSelect') {
    handler = node.initializer.getText(ast)
  }
  ts.forEachChild(node, visit)
}
visit(ast)
assert.ok(handler, 'the tests must execute the actual menu selection handler')
const code = ts.transpileModule(`exports.select = ${handler}`, {
  compilerOptions: { target: ts.ScriptTarget.ES2020 }
}).outputText

function menu(mobile) {
  const events = []
  const context = {
    exports: {},
    appStore: { getMobile: mobile, setCollapse: (value) => events.push(['collapse', value]) },
    horizontalOverflowOpened: { value: true },
    props: {},
    isUrl: (path) => path.startsWith('https://'),
    window: {
      innerWidth: mobile ? 375 : 1024,
      open: (path) => events.push(['open', path])
    },
    permissionStore: { getRouters: [] },
    findRouteByPath: () => undefined,
    createRouteLocation: (path) => ({ path }),
    resolve: ({ path }) => ({ fullPath: path }),
    unref: (value) => value.value,
    currentRoute: { value: { fullPath: '/current' } },
    push: (location) => events.push(['navigate', location.path])
  }
  runInNewContext(code, context)
  return { select: context.exports.select, events, context }
}

test('mobile selection closes the menu and navigates normally', () => {
  const instance = menu(true)
  instance.select('/next')
  assert.deepEqual(instance.events, [
    ['collapse', true],
    ['navigate', '/next']
  ])
  assert.equal(instance.context.horizontalOverflowOpened.value, false)
})

test('selecting the current page still closes the mobile menu without navigating', () => {
  const instance = menu(true)
  instance.select('/current')
  assert.deepEqual(instance.events, [['collapse', true]])
})

test('desktop selection does not change sidebar collapse state', () => {
  const instance = menu(false)
  instance.select('/next')
  instance.select('/current')
  assert.deepEqual(instance.events, [['navigate', '/next']])
})

test('mobile external links also close the menu before opening', () => {
  const instance = menu(true)
  instance.select('https://example.com')
  assert.deepEqual(instance.events, [
    ['collapse', true],
    ['open', 'https://example.com']
  ])
})

test('opening the mobile menu pushes page content instead of tinting it', () => {
  assert.match(
    mobileStyles,
    /\.lucky-admin-content-shell--drawer-open\s*\{\s*transform:\s*translateX\(230px\);\s*\}/
  )
  assert.match(
    mobileStyles,
    /\.lucky-admin-drawer-mask\s*\{[^}]*left:\s*230px\s*!important;[^}]*background:\s*transparent\s*!important;/s
  )
})

test('opening the mobile menu keeps the document vertically scrollable', () => {
  assert.doesNotMatch(source, /lockPageScroll|unlockPageScroll|lucky-admin-menu-open/)
  assert.doesNotMatch(mobileStyles, /html\.lucky-admin-menu-open/)
  assert.doesNotMatch(mobileStyles, /body\.lucky-admin-theme\.lucky-admin-menu-open/)
  assert.match(
    mobileStyles,
    /\.lucky-admin-drawer-mask\s*\{[^}]*overscroll-behavior-y:\s*auto;[^}]*touch-action:\s*pan-y;/s
  )
  assert.match(
    mobileStyles,
    /\.lucky-admin-menu\s*>\s*\.el-scrollbar\s*>\s*\.el-scrollbar__wrap\s*\{[^}]*overflow-y:\s*auto\s*!important;[^}]*touch-action:\s*pan-y;/s
  )
})

test('the mobile menu scrolls with the page instead of leaving a fixed header gap', () => {
  assert.match(layoutSource, /lucky-admin-sidebar-shell absolute/)
  assert.doesNotMatch(layoutSource, /'!fixed z-3000': mobile\.value/)
  assert.match(
    mobileStyles,
    /\.lucky-admin-sidebar-shell--open\s*\{[^}]*overscroll-behavior-y:\s*auto;/s
  )
  assert.doesNotMatch(
    mobileStyles,
    /\.lucky-admin-sidebar-shell--open\s*\{[^}]*overscroll-behavior(?:-y)?:\s*contain;/s
  )
})

test('the mobile menu background extends to the document bottom', () => {
  assert.match(
    mobileStyles,
    /\.luck-layout\s*\{[^}]*height:\s*auto\s*!important;[^}]*min-height:\s*100dvh;/s
  )
  assert.match(
    mobileStyles,
    /\.lucky-admin-sidebar-shell\s*\{[^}]*bottom:\s*0\s*!important;[^}]*max-height:\s*none;[^}]*min-height:\s*calc\(100dvh - 100px\);[^}]*background:\s*#222d32;/s
  )
})
