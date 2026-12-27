const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { test } = require('node:test')
const { runInNewContext } = require('node:vm')
const ts = require('typescript')

function loadQuickPickModule(name, dependencies = {}) {
  const source = readFileSync(
    resolve(__dirname, `../src/views/lottery/room/components/${name}.ts`),
    'utf8'
  )
  const compiled = ts.transpileModule(source, {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 }
  })
  const exports = {}
  runInNewContext(compiled.outputText, { exports, require: (key) => dependencies[key] })
  return exports
}

const quickPick = loadQuickPickModule('quickPick')
const { parseQuickPickText, restoreQuickPickText } = loadQuickPickModule('quickPickText', {
  './quickPick': quickPick,
  './quickPickGroups': loadQuickPickModule('quickPickGroups')
})

test('generates the complete default number list for each empty form', () => {
  const expected = [
    ['二定', 600, '00XX', 'XX99', '二定两数合0123456789各'],
    ['三定', 4000, '000X', 'X999', '三定三数合0123456789各'],
    ['四定', 10000, '0000', '9999', '四定四数合0123456789各'],
    ['二现', 55, '00', '99', '二现各'],
    ['三现', 220, '000', '999', '三现各'],
    ['四现', 715, '0000现', '9999现', '四现各'],
    ['五位二定', 400, '0XXX0', 'XXX99', '五位二定各']
  ]
  for (const [command, count, first, last, amountPrefix] of expected) {
    const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === command)
    const result = quickPick.buildDefaultQuickPickPreview(definition)
    assert.equal(result.content, command)
    assert.equal(result.amountPrefix, amountPrefix)
    assert.equal(result.selections.length, count)
    assert.equal(new Set(result.selections).size, count)
    assert.equal(result.selections[0], first)
    assert.equal(result.selections.at(-1), last)
    if (command === '三定') assert.equal(result.selections[1000], '0X00')
    if (command === '五位二定') assert.equal(result.selections[100], 'XX0X0')
  }
})

test('only builds quick-pick orders with positive amounts in tenths', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS[0]
  const form = quickPick.createQuickPickForm(definition)
  for (const amount of [0.1, 0.3, 1, 10.9]) {
    assert.equal(quickPick.isQuickPickAmount(amount), true)
    assert.equal(quickPick.buildQuickPickCommand(definition, form, amount), `二定两数合0123456789各${amount}`)
  }
  for (const amount of [0, -1, 0.01, 0.37, 1.25, NaN, Infinity]) {
    assert.equal(quickPick.isQuickPickAmount(amount), false)
    assert.throws(() => quickPick.buildQuickPickCommand(definition, form, amount), /最多一位小数/)
  }
})

test('generates the reference combination wording for each play', () => {
  const cases = [
    ['二定', { 千: '45', 个: '78' }, '除千45个78二定取千个合2'],
    ['三定', { 千: '29', 百: '98', 个: '15' }, '除千29百98个15三定取千个合2'],
    ['四定', { 千: '263', 百: '456', 十: '859', 个: '895' }, '除千263百456十859个895四定取千个合2'],
    ['二现', {}, '配12配34二现含13二现复式13578'],
    ['三现', {}, '配12配34三现含13三现复式13578'],
    ['四现', {}, '配12配34四现含13四现复式13578'],
    ['五位二定', { 千: '56', 五: '71' }, '除千56五71五位二定取千五合2']
  ]
  for (const [command, positions, expected] of cases) {
    const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === command)
    const form = quickPick.createQuickPickForm(definition)
    if (definition.kind === 'current') {
      form.pools = ['12', '34', '', '']
      form.include = '13'
      form.complex = '13578'
    } else {
      Object.assign(form.positions, positions)
      form.positionAction = '除'
      form.sumRules[0] = { positions: ['千', definition.kind === 'fifth' ? '五' : '个'], digits: '2' }
    }
    assert.equal(quickPick.buildQuickPickExpression(definition, form, true), expected, command)
  }
})

test('locks upper-prize entry at full positioning or after entering any active paired pool', () => {
  for (const definition of quickPick.QUICK_PICK_DEFINITIONS) {
    const form = quickPick.createQuickPickForm(definition)
    const isDisabled = () => quickPick.isQuickPickPrizeDisabled(definition, form)
    if (definition.kind === 'current') {
      assert.equal(isDisabled(), true, definition.label)
      continue
    }

    assert.equal(isDisabled(), false, definition.label)
    form.prize = '45'
    const slots = definition.kind === 'fifth' ? ['千', '五'] : ['千', '百', '十', '个']
    for (const slot of slots.slice(0, definition.count - 1)) form.positions[slot] = '12'
    assert.equal(isDisabled(), false, definition.label)
    form.positions[slots[definition.count - 1]] = '34'
    assert.equal(isDisabled(), true, definition.label)
    form.positionAction = '除'
    assert.equal(isDisabled(), true, definition.label)
    form.positions[slots[0]] = ''
    assert.equal(isDisabled(), false, definition.label)
    assert.equal(form.prize, '45')

    form.positionAction = ''
    for (const action of ['取', '除']) {
      form.rotationAction = action
      assert.equal(isDisabled(), false, definition.label)
      form.pools[definition.count - 1] = '12'
      assert.equal(isDisabled(), true, definition.label)
      assert.match(quickPick.buildQuickPickExpression(definition, form, true), /上奖45/)
      form.pools[definition.count - 1] = ''
      assert.equal(isDisabled(), false, definition.label)
    }
  }
})

test('orders four-position range after shape, opposite and attribute rules', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === '四定')
  const form = quickPick.createQuickPickForm(definition)
  form.sumAction = '除'
  form.sumRules[0] = { positions: ['千', '百'], digits: '2' }
  form.sumRules[1] = { positions: ['千', '十'], digits: '3' }
  form.allTurn = '01234567'
  form.repeats.双重 = '除'
  form.brothers.二兄弟 = '除'
  form.oppositeAction = '取'
  form.opposites = ['05', '16', '']
  form.attributes.单 = { action: '取', positions: ['千'] }
  form.rangeMin = '8'
  form.rangeMax = '28'
  const expected = '四定除千百合2千十合3全倒01234567除双重两兄弟取对数05-16取单+++值8值28'
  assert.equal(quickPick.buildQuickPickExpression(definition, form, true), expected)
  assert.equal(
    quickPick.quickPickFormPreviewInput(expected),
    '四定全倒01234567除千百合2千十合3除双重两兄弟取对数05-16取单+++值8值28'
  )
  assert.equal(quickPick.quickPickFormPreviewInput('千12三定全倒01234567'), '取千12三定全倒01234567')
  assert.equal(quickPick.quickPickFormPreviewInput('配12三现'), '配12配0123456789配0123456789三现')
})

test('ignores incomplete criteria and still applies complete conditions', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === '四定')
  const form = quickPick.createQuickPickForm(definition)
  form.sumRules[0].digits = '7'
  form.attributes.大.positions.push('千')
  form.attributes.小.action = '取'
  form.opposites[0] = '27'
  form.unpositionedSums.two.enabled = true
  assert.equal(quickPick.buildQuickPickExpression(definition, form), '四定')
  form.sumRules[0].positions.push('千')
  assert.equal(quickPick.buildQuickPickExpression(definition, form), '四定取千合7')
})

test('generates from a single pool in each play', () => {
  for (const definition of quickPick.QUICK_PICK_DEFINITIONS) {
    const form = quickPick.createQuickPickForm(definition)
    form.positionAction = ''
    form.rotationAction = '取'
    form.pools[0] = '1'
    const unrestricted = definition.kind === 'fixed' ? 0 : definition.count - 1
    assert.equal(
      quickPick.buildQuickPickExpression(definition, form),
      `配1${'配0123456789'.repeat(unrestricted)}${definition.command}`
    )
  }
})

test('uses a single entered value and a single opposite digit as filters', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === '四定')
  const form = quickPick.createQuickPickForm(definition)
  form.rangeMax = '10'
  assert.equal(quickPick.buildQuickPickExpression(definition, form), '四定')
  form.rangeMin = '8'
  assert.equal(quickPick.buildQuickPickExpression(definition, form), '四定取值8值10')
  form.rangeMax = ''
  assert.equal(quickPick.buildQuickPickExpression(definition, form), '四定取值8')
  form.oppositeAction = '取'
  form.opposites[0] = '2'
  form.opposites[1] = '27'
  assert.equal(quickPick.buildQuickPickExpression(definition, form), '四定取值8取对数22取对数27')
})

test('generates the available upper-prize groups when the requested number is larger', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === '四定')
  const form = quickPick.createQuickPickForm(definition)
  form.prizeMode = 'groups'
  form.prize = '123'
  form.prizeGroups = '900'
  assert.equal(quickPick.buildQuickPickExpression(definition, form), '123上奖204组')
})

test('generates the verified four-position combinations from the form', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === '四定')
  const paired = quickPick.createQuickPickForm(definition)
  paired.positionAction = ''
  paired.rotationAction = '取'
  paired.pools = ['1', '2', '', '']
  assert.equal(quickPick.buildQuickPickExpression(definition, paired), '配1配2四定')

  const singleSum = quickPick.createQuickPickForm(definition)
  singleSum.sumRules[0] = { positions: ['千'], digits: '7' }
  assert.equal(quickPick.buildQuickPickExpression(definition, singleSum), '四定取千合7')

  const positioned = quickPick.createQuickPickForm(definition)
  positioned.positions.千 = '1'
  positioned.allTurn = '1234'
  assert.equal(quickPick.buildQuickPickExpression(definition, positioned), '1234全倒四定取千1')
  positioned.positionAction = '除'
  positioned.positions.百 = '2'
  assert.equal(quickPick.buildQuickPickExpression(definition, positioned), '1234全倒四定除千1百2')

  paired.rotationAction = '除'
  paired.allTurn = '1356'
  assert.equal(quickPick.buildQuickPickExpression(definition, paired), '1356全倒四定除配1配2')
  assert.equal(quickPick.buildQuickPickCommand(definition, paired, 0.1), '1356全倒四定除配1配2各0.1')
})

test('groups four-position exclusions and preserves individually excluded text on backfill', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === '四定')
  const form = quickPick.createQuickPickForm(definition)
  form.positionAction = '除'
  Object.assign(form.positions, { 千: '263', 百: '456', 十: '859', 个: '895' })
  const grouped = '除千263百456十859个895四定'
  const individual = '除千263除百456除十859除个895四定'
  assert.equal(quickPick.buildQuickPickExpression(definition, form), grouped)
  for (const command of [grouped, individual]) {
    const restored = parseQuickPickText(`${command}各0.1`)
    assert.equal(restored.form.positionAction, '除')
    assert.equal(quickPick.buildQuickPickCommand(definition, restored.form, 0.1), `${command}各0.1`)
  }
})

test('groups three-position exclusions without requiring the unused position', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === '三定')
  const form = quickPick.createQuickPickForm(definition)
  form.positionAction = '除'
  form.sumAction = '除'
  form.includeAction = '除'
  Object.assign(form.positions, { 千: '29', 百: '98', 个: '15' })
  const grouped = '除千29百98个15三定'
  const individual = '除千29除百98除个15三定'
  assert.equal(quickPick.buildQuickPickExpression(definition, form), grouped)
  for (const expression of [grouped, individual]) {
    const restored = parseQuickPickText(`${expression}各0.1`)
    assert.ok(restored, expression)
    assert.deepEqual({ ...restored.form.positions }, { 千: '29', 百: '98', 十: '', 个: '15', 五: '' })
    assert.equal(quickPick.buildQuickPickCommand(definition, restored.form, 0.1), `${expression}各0.1`)
  }
})

test('generates reference two-position commands while keeping legacy text round-trippable', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === '二定')
  const form = quickPick.createQuickPickForm(definition)
  form.positionAction = '除'
  Object.assign(form.positions, { 千: '45', 个: '78' })
  assert.equal(quickPick.buildQuickPickExpression(definition, form, true), '除千45个78二定')
  assert.equal(quickPick.quickPickFormPreviewInput('除千45个78二定'), '除千45个78二定')
  assert.equal(quickPick.quickPickFormPreviewInput('千45二定'), '取千45二定')

  const examples = [
    ['除千45除个78二定', '除千45除个78二定'],
    ['除千45个78二定全倒456789', '除千45个78二定全倒456789'],
    ['1234全倒二定', '二定全倒1234'],
    ['二定取千个合2取千个合3', '二定取千个合2千个合3'],
    ['二定除含45', '二定排45'],
    ['二定排45', '二定排45'],
    ['二定除二兄弟', '二定除两兄弟'],
    ['二定除对数05-16', '二定除对数05-16']
  ]
  for (const [text, generated] of examples) {
    const restored = parseQuickPickText(`${text}各0.1`)
    assert.ok(restored, text)
    assert.equal(quickPick.buildQuickPickExpression(definition, restored.form, true), generated)
  }
})

test('generates independent position attributes with their own take or exclude actions', () => {
  const definition = quickPick.QUICK_PICK_DEFINITIONS.find((play) => play.command === '四定')
  const form = quickPick.createQuickPickForm(definition)
  form.attributes.双 = { action: '取', positions: ['百'] }
  form.attributes.大 = { action: '取', positions: ['十', '个'] }
  form.attributes.小 = { action: '除', positions: ['千', '百'] }
  assert.equal(quickPick.buildQuickPickExpression(definition, form), '四定取+双++取++大大除小小++')
  form.combineAttributes = true
  assert.equal(quickPick.buildQuickPickExpression(definition, form), '四定取+双++取++大大除小小++')
})

test('restores position pools and both unpositioned sums', () => {
  const result = parseQuickPickText('仟12佰34拾56尾78四字定二数合24680三数合5678各0.3；')
  assert.equal(result.definition.label, '四字定')
  assert.equal(result.form.positionAction, '取')
  assert.deepEqual(Object.entries(result.form.positions), [
    ['千', '12'],
    ['百', '34'],
    ['十', '56'],
    ['个', '78'],
    ['五', '']
  ])
  assert.equal(result.form.unpositionedSums.two.enabled, true)
  assert.equal(result.form.unpositionedSums.two.digits, '24680')
  assert.equal(result.form.unpositionedSums.three.enabled, true)
  assert.equal(result.form.unpositionedSums.three.digits, '5678')
  assert.equal(
    quickPick.buildQuickPickExpression(result.definition, result.form),
    '千12百34十56个78四定两数合24680三数合5678'
  )
})

test('round-trips expressions across all seven plays', () => {
  const expressions = [
    '除千1除百2二定取乘号位置十个',
    '配12配34配56三定取千百合579两数合24三数合678',
    '123344全倒四定上奖12排除8除含012除四定复式0123取值9值27除双双重取二兄弟除对数27',
    '配12配34二现取单+++',
    '除配1配2配34三现三数合123除三重',
    '配1配2配3配45四现取三兄弟',
    '五位二定全倒0012取千五合1取百五合2'
  ]
  for (const expression of expressions) {
    const result = parseQuickPickText(`${expression}各0.3`)
    assert.ok(result, expression)
    assert.equal(quickPick.buildQuickPickExpression(result.definition, result.form), expression)
  }
})

test('backfills digit-first position pools separated from their filters by a full stop', () => {
  const result = parseQuickPickText(
    '123456780头123467890百234567890十。两数合234567除三重除三兄弟各0.5'
  )
  assert.equal(result.definition.label, '三字定')
  assert.equal(result.form.positionAction, '取')
  assert.equal(result.form.positions.千, '123456780')
  assert.equal(result.form.positions.百, '123467890')
  assert.equal(result.form.positions.十, '234567890')
  assert.equal(result.form.positions.个, '')
  assert.equal(result.form.unpositionedSums.two.digits, '234567')
  assert.equal(result.form.unpositionedSums.two.enabled, true)
  assert.equal(result.form.repeats.三重, '除')
  assert.equal(result.form.brothers.三兄弟, '除')
  assert.equal(
    quickPick.buildQuickPickCommand(result.definition, result.form, 0.5),
    '千123456780百123467890十234567890三定两数合234567除三重除三兄弟各0.5'
  )
})

test('retains repeated rotation digits and maps fifth-position sum rules to their visible rows', () => {
  const result = parseQuickPickText('五位二定全倒0012取百五合2取千五合1各0.3')
  assert.equal(result.form.allTurn, '0012')
  assert.equal(result.form.sumRules[0].digits, '1')
  assert.equal(result.form.sumRules[1].digits, '2')
  assert.equal(
    quickPick.buildQuickPickExpression(result.definition, result.form),
    '五位二定全倒0012取千五合1取百五合2'
  )
})

test('restores legacy upper-prize word orders without changing the digit inventory', () => {
  const cases = [
    ['000上奖四字定除两兄弟各1', '四定上奖000除二兄弟', '000', ''],
    ['四定01上奖各1', '四定上奖01', '01', ''],
    ['12上奖二定各1', '二定上奖12', '12', ''],
    ['两定上奖5全倒35179各1', '35179全倒二定上奖5', '5', '35179']
  ]
  for (const [text, command, prize, allTurn] of cases) {
    const result = parseQuickPickText(text)
    assert.ok(result, text)
    assert.equal(result.form.prize, prize)
    assert.equal(result.form.allTurn, allTurn)
    assert.equal(quickPick.buildQuickPickExpression(result.definition, result.form), command)
  }
})

test('keeps advanced rules out of the standard form', () => {
  for (const expression of [
    '龙虎和各100',
    '1234/1',
    '千12百34二定各0.3\n千56百78二定各1',
    '配12配34四定含6各1',
    '千12四定除千单各1',
    '三定取大X大大各1',
    '554\n551上奖四定各1'
  ]) {
    assert.equal(parseQuickPickText(expression), undefined, expression)
  }
})

test('backfills explicit take with paired pools in the standard form', () => {
  const result = parseQuickPickText('取配1配2二定各1')
  assert.equal(result.form.rotationAction, '取')
  assert.equal(quickPick.buildQuickPickCommand(result.definition, result.form, 1), '配1配2二定各1')
})

test('edits single-digit and fixed-count upper-prize commands independently', () => {
  const template = parseQuickPickText('3上奖二定各1')
  assert.equal(template.form.prizeMode, 'template')
  assert.equal(quickPick.buildQuickPickCommand(template.definition, template.form, 1), '3上奖各1')
  assert.equal(parseQuickPickText('二定上奖3各1').form.prize, '3')

  const groups = parseQuickPickText('8上奖114组各1')
  assert.equal(groups.form.prizeMode, 'groups')
  assert.equal(groups.form.prize, '8')
  assert.equal(groups.form.prizeGroups, '114')
  groups.form.prizeGroups = '40'
  assert.equal(quickPick.buildQuickPickCommand(groups.definition, groups.form, 0.5), '8上奖40组各0.5')
})

test('backfills inherited upper-prize rules and retains duplicate groups', () => {
  const groups = restoreQuickPickText('554\n554\n551上奖四定各1')
  assert.equal(groups.length, 3)
  const serialize = () => groups.map(({ definition, form, amount }) =>
    quickPick.buildQuickPickCommand(definition, form, Number(amount))
  ).join('\n')
  assert.equal(serialize(), '四定上奖554各1\n四定上奖554各1\n四定上奖551各1')
  groups[1].amount = '0.5'
  assert.equal(serialize(), '四定上奖554各1\n四定上奖554各0.5\n四定上奖551各1')
})

test('keeps independent group amounts and declines partial native backfills', () => {
  const groups = restoreQuickPickText('5679各1.1 9765各1')
  assert.equal(groups.length, 2)
  assert.equal(groups[0].amount, '1.1')
  assert.equal(groups[1].amount, '1')
  assert.equal(restoreQuickPickText('5679各1\n四定取千12除个34各1'), undefined)
  assert.equal(restoreQuickPickText('千0123456789四字定除千单各1'), undefined)
})

test('backfills a compound attribute exclusion into the native positioning and attribute fields', () => {
  const text = '除个4四定取千百十个合023697458百十个合623957104两数合0268除对数49除单单大双除四兄弟除四重除两双重各1'
  const result = restoreQuickPickText(text)[0]
  assert.equal(result.definition.label, '四字定')
  assert.equal(result.form.positionAction, '除')
  assert.equal(result.form.positions.个, '4')
  assert.equal(result.form.sumRules[1].digits, '623957104')
  assert.equal(result.form.unpositionedSums.two.digits, '0268')
  assert.equal(result.form.opposites[0], '49')
  assert.equal(result.form.brothers.四兄弟, '除')
  assert.equal(result.form.repeats.双双重, '除')
  assert.equal(result.form.combineAttributes, true)
  assert.equal(result.form.attributes.单.positions.join(''), '千百')
  assert.equal(result.form.attributes.大.positions.join(''), '十')
  assert.equal(result.form.attributes.双.positions.join(''), '个')
  assert.equal(
    quickPick.buildQuickPickCommand(result.definition, result.form, 1),
    '除个4四定取千百十个合023697458取百十个合623957104两数合0268除双双重除四重除四兄弟除对数49除单单大双各1'
  )
})

test('backfills mode-first four-position pools and preserves a three-digit opposite group', () => {
  const text = '四定千123457906百123567890十123457890取千百十个合123456789取千百个合012345689除三重除四重除四兄弟除对数371各0.8'
  const { definition, form, amount } = restoreQuickPickText(text)[0]
  assert.equal(definition.label, '四字定')
  assert.equal(form.positionAction, '取')
  assert.equal(form.positions.千, '123457906')
  assert.equal(form.positions.百, '123567890')
  assert.equal(form.positions.十, '123457890')
  assert.equal(form.positions.个, '')
  assert.equal(form.sumRules[1].positions.join(''), '千百个')
  assert.equal(form.oppositeAction, '除')
  assert.equal(form.opposites.join(','), '371,,')
  assert.equal(amount, '0.8')
  assert.equal(
    quickPick.buildQuickPickCommand(definition, form, Number(amount)),
    '千123457906百123567890十123457890四定取千百十个合123456789取千百个合012345689除三重除四重除四兄弟除对数371各0.8'
  )
})

test('backfills full reverse, paired pools and mixed actions into the existing rule rows', () => {
  const inventory = '8122334455667789900'
  const pairs = '配14769配25803配12345678配12465780'
  const sums = '千百个合123456780除千百合56789百十合56789千十合56789十个合56789'
  const rest = '两数合13579三数合56789取值7值29含0123456除对数10各0.1'
  const text = `${inventory}全倒${pairs}${sums}四定${rest}`
  const { definition, form, amount } = restoreQuickPickText(text)[0]
  assert.equal(definition.label, '四字定')
  assert.equal(form.positionAction, '')
  assert.equal(form.rotationAction, '取')
  assert.equal(form.allTurn, inventory)
  assert.equal(form.pools.join(','), '14769,25803,12345678,12465780')
  assert.equal(form.sumRules.length, 5)
  assert.equal(form.sumRules.map((rule) => rule.action || form.sumAction).join(''), '取除除除除')
  assert.equal(form.sumRules.map((rule) => rule.positions.join('')).join(','), '千百个,千百,百十,千十,十个')
  assert.equal(form.rangeMin, '7')
  assert.equal(form.rangeMax, '29')
  assert.equal(form.include, '0123456')
  assert.equal(form.opposites[0], '10')
  assert.equal(amount, '0.1')
  const canonical = `${inventory}全倒${pairs}四定取千百个合123456780除千百合56789除百十合56789除千十合56789除十个合56789`
  assert.equal(
    quickPick.buildQuickPickCommand(definition, form, Number(amount)),
    `${canonical}两数合13579三数合56789含0123456取值7值29除对数10各0.1`
  )

  for (const pool of ['', '配14769']) {
    const single = restoreQuickPickText(`${inventory}全倒${pool}${sums}四定${rest}`)[0]
    assert.ok(quickPick.buildQuickPickExpression(single.definition, single.form).startsWith(
      `${inventory}全倒${pool}四定`
    ))
  }
})

test('uses position sums to infer implicit four-position play and its unrestricted pools', () => {
  const text = '千1234567890个1234567890两数合246三数合234567千百合1234567890十个合1234567890除双双重三重四重四兄弟除全大各1'
  const { definition, form, amount } = restoreQuickPickText(text)[0]
  assert.equal(definition.label, '四字定')
  assert.equal(form.positions.千, '1234567890')
  assert.equal(form.positions.百, '0123456789')
  assert.equal(form.positions.十, '0123456789')
  assert.equal(form.positions.个, '1234567890')
  assert.equal(form.repeats.双双重, '除')
  assert.equal(form.repeats.三重, '除')
  assert.equal(form.repeats.四重, '除')
  assert.equal(form.brothers.四兄弟, '除')
  assert.equal(form.attributes.大.action, '除')
  assert.equal(form.attributes.大.positions.join(''), '千百十个')
  assert.equal(
    quickPick.buildQuickPickCommand(definition, form, Number(amount)),
    '千1234567890百0123456789十0123456789个1234567890四定取千百合1234567890取十个合1234567890两数合246三数合234567除双双重除三重除四重除四兄弟除大大大大各1'
  )
})

test('keeps the correct implicit third position when the form generates an explicit play', () => {
  const { definition, form } = parseQuickPickText('千12个34千十合0123456789各1')
  assert.equal(definition.label, '三字定')
  assert.equal(form.positions.百, '')
  assert.equal(form.positions.十, '0123456789')
  assert.equal(quickPick.buildQuickPickCommand(definition, form, 1), '千12十0123456789个34三定取千十合0123456789各1')
})

test('backfills the full-position include alias into the existing four-position form', () => {
  const text = '3249678千百十个。两数合147三数合2468千百十个含12345678除三重除两双重除三兄弟各0.1'
  const { definition, form, amount } = restoreQuickPickText(text)[0]
  assert.equal(definition.label, '四字定')
  assert.equal(form.positions.千, '3249678')
  assert.equal(form.positions.个, '3249678')
  assert.equal(form.unpositionedSums.two.digits, '147')
  assert.equal(form.unpositionedSums.three.digits, '2468')
  assert.equal(form.includeAction, '取')
  assert.equal(form.include, '12345678')
  assert.equal(form.repeats.三重, '除')
  assert.equal(form.repeats.双双重, '除')
  assert.equal(form.brothers.三兄弟, '除')
  assert.equal(amount, '0.1')
  assert.equal(
    quickPick.buildQuickPickCommand(definition, form, Number(amount)),
    '千3249678百3249678十3249678个3249678四定两数合147三数合2468含12345678除双双重除三重除三兄弟各0.1'
  )
  assert.equal(parseQuickPickText(text.replace('千百十个含', '除千百十个含')), undefined)
})
