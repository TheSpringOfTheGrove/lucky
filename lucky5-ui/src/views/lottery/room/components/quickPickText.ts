import {
  buildQuickPickExpression,
  createQuickPickForm,
  isQuickPickOppositeGroup,
  QUICK_PICK_DEFINITIONS,
  QUICK_PICK_UNPOSITIONED_SUMS,
  quickPickBrotherOptions,
  quickPickPositions,
  quickPickRepeatOptions,
  type QuickPickChoice,
  type QuickPickDefinition,
  type QuickPickForm
} from './quickPick'
import { quickPickTextAmount, splitQuickPickText } from './quickPickGroups'

export interface QuickPickRules {
  definition: QuickPickDefinition
  form: QuickPickForm
}

export interface QuickPickFormGroup extends QuickPickRules {
  amount: string
}

const filterTokens = [
  /(?<sumPositions>[千百十个五]{2,5})合(?<sumDigits>\d+)/,
  /(?<numberSum>两数合|三数合)(?<numberSumDigits>\d+)/,
  /上奖(?<prize>\d+)/,
  /排(?:除)?(?<exclude>\d+)/,
  /(?<includePositions>[千百十个]{4})?含(?<include>\d+)/,
  /(?<complexPlay>五位二定|[二三四][定现])?复式(?<complex>\d+)/,
  /值(?:范围)?(?<min>\d+)(?:(?:值|[-－])(?<max>\d+))?/,
  /(?<shape>双双重|双重|三重|四重|[二三四]?兄弟)/,
  /对数(?<opposite>\d*)/,
  /(?<attributePosition>[千百十个五])(?<positionAttribute>[大小单双])/,
  /(?:全|四)(?<allAttribute>[大小单双])/,
  /(?<attributes>[大小单双+]{4,5})/,
  /乘号位置(?<multipliers>[千百十个五]+)/
]

const digitsOnly = (value: string) => [...new Set(value)].join('')

function normalizeUpperPrize(expression: string) {
  // A single digit before 上奖二定 uses the legacy 40-number template, independent of the form's inventory filter.
  if (/^\d上奖二定$/.test(expression)) return expression

  return expression
    .replace(/^(\d+)上奖([二三四]定)/, '$2上奖$1')
    .replace(/^([二三四]定)(\d+)上奖/, '$1上奖$2')
    .replace(/^([二三四]定)上奖(\d+)(?:全)?[倒转](\d+)/, '$3全倒$1上奖$2')
    .replace(/^(\d+)([二三四]定)上奖/, '$2上奖$1')
}

function normalizeExpression(content: string) {
  const text = content
    .normalize('NFKC')
    .trim()
    .replace(/[,、;，；]+$/u, '')
    .trimEnd()
  if (/\d\s+\d/.test(text)) return ''
  const expression = text
    .replace(/\s/g, '')
    .replace(/(?:各|=|\/|:)(?:\d+(?:\.\d+)?|\.\d+)$/, '')
    .replace(/[头仟]/g, '千')
    .replace(/佰/g, '百')
    .replace(/拾/g, '十')
    .replace(/尾/g, '个')
    .replace(/([二三四])(?:字)?定位/g, '$1定')
    .replace(/([二三四])字([定现])/g, '$1$2')
    .replace(/两定/g, '二定')
    .replace(/二数合/g, '两数合')
    .replace(/两双重/g, '双双重')
    .replace(/两兄弟/g, '二兄弟')
    .replace(/([取除]对数)(\d+(?:-\d+)+)/g, (_, action, groups) =>
      groups.split('-').map((digits: string) => `${action}${digits}`).join('')
    )
    .replace(/^(\d+)([二三四]定)倒/, '$1倒$2')
    .replace(/^(\d+)(全?倒)$/, '$1$2四定')

  if (/^\d{4}$/.test(expression) && /[=/:]/.test(text)) return ''
  return normalizeUpperPrize(expression)
}

function readPositionPools(source: string, definition: QuickPickDefinition, form: QuickPickForm) {
  const positions = quickPickPositions(definition)
  const reversed = /^\d/.test(source)
  const supportsGroupedExclusion = definition.kind !== 'current'
  const excludeTogether = supportsGroupedExclusion && /^除[^除]+$/.test(source)
  const groups = reversed ? /(\d+)([千百十个五]+)/gy : /(除?)([千百十个五]+)(\d+)/gy
  let cursor = 0
  let mode: QuickPickChoice = ''
  while (cursor < source.length) {
    const group = groups.exec(source)
    if (!group) return false
    const action = excludeTogether || (!reversed && group[1] === '除') ? '除' : '取'
    if (mode && mode !== action) return false
    mode = action
    const labels = group[2]
    if (action === '除' && labels.length !== 1) return false
    const digits = digitsOnly(reversed ? group[1] : group[3])
    for (const position of [...labels]) {
      const key = positions.find((item) => item === position)
      if (!key || form.positions[key]) return false
      form.positions[key] = digits
    }
    cursor = groups.lastIndex
  }
  form.positionAction = mode
  form.excludePositionsIndividually = supportsGroupedExclusion && mode === '除' && !excludeTogether
  form.rotationAction = ''
  return Boolean(mode)
}

function readBase(definition: QuickPickDefinition, form: QuickPickForm, prefix: string) {
  if (!prefix) return true

  const inventoryWithPools = /^(\d+)(?:全)?倒配(\d+(?:配\d+)*)$/.exec(prefix)
  if (inventoryWithPools && definition.kind === 'fixed') {
    const pools = inventoryWithPools[2].split('配').map(digitsOnly)
    if (pools.length > definition.count) return false
    form.allTurn = inventoryWithPools[1]
    form.positionAction = ''
    form.rotationAction = '取'
    form.pools.splice(0, pools.length, ...pools)
    return true
  }

  const paired = /^(取|除)?配?(\d+(?:配\d+)+)配?$/.exec(prefix)
  if (paired) {
    const pools = paired[2].split('配').map(digitsOnly)
    if (pools.length !== definition.count) return false
    form.rotationAction = paired[1] === '除' ? '除' : '取'
    form.positionAction = ''
    form.pools.splice(0, pools.length, ...pools)
    return true
  }

  if (definition.kind === 'current') return false
  const rotation = /^(\d+)(?:(?:全)?倒)?$/.exec(prefix)
  if (rotation) {
    // 全转按原始号码池的库存排列，重复数字也是规则的一部分。
    form.allTurn = rotation[1]
    form.positionAction = ''
    return true
  }
  return readPositionPools(prefix, definition, form)
}

function readFilters(definition: QuickPickDefinition, form: QuickPickForm, suffix: string) {
  const positions = quickPickPositions(definition)
  const positionSet = (labels: string) => positions.filter((position) => labels.includes(position))
  const tokens = new RegExp(
    `(?<action>[取除]?)(?:${filterTokens.map((item) => item.source).join('|')})`,
    'y'
  )
  let cursor = 0
  let positionSums = 0
  let lastPositionSum = -1
  let lastSumAction: QuickPickChoice = ''
  let shapeAction: QuickPickChoice = ''
  let oppositeCount = 0
  let includeAction: QuickPickChoice = ''

  while (cursor < suffix.length) {
    const token = tokens.exec(suffix)?.groups
    if (!token) return false
    const action = token.action as QuickPickChoice
    const choice = action || '取'
    if (!token.shape) shapeAction = ''

    if (token.sumPositions) {
      if (definition.kind === 'current') return false
      const selected = positionSet(token.sumPositions)
      if (selected.length !== token.sumPositions.length) return false
      if (positionSums && lastPositionSum !== cursor) return false
      const sumAction: QuickPickChoice = action || lastSumAction || '取'
      if (!positionSums) form.sumAction = sumAction
      // 五位二定的四行各对应一个前位与第五位，普通定位的合分行按输入顺序填写。
      const rowIndex =
        definition.kind === 'fifth'
          ? selected.length === 2 && selected[1] === '五'
            ? positions.indexOf(selected[0])
            : -1
          : positionSums
      if (rowIndex < 0 || form.sumRules[rowIndex]?.digits) return false
      if (definition.kind === 'fifth' && sumAction !== form.sumAction) return false
      form.sumRules[rowIndex] = {
        positions: selected,
        digits: digitsOnly(token.sumDigits),
        ...(sumAction === form.sumAction ? {} : { action: sumAction })
      }
      positionSums += 1
      lastPositionSum = tokens.lastIndex
      lastSumAction = sumAction
    } else if (token.numberSum) {
      const field = QUICK_PICK_UNPOSITIONED_SUMS.find((item) => item.label === token.numberSum)
      if (
        !field ||
        definition.count < field.count ||
        action === '除' ||
        form.unpositionedSums[field.key].enabled
      ) {
        return false
      }
      form.unpositionedSums[field.key] = {
        enabled: true,
        digits: digitsOnly(token.numberSumDigits)
      }
    } else if (token.prize || token.exclude) {
      if (definition.kind === 'current' || action) return false
      if (token.prize) {
        if (form.prize) return false
        form.prize = token.prize
      } else {
        if (form.exclude) return false
        form.exclude = digitsOnly(token.exclude)
      }
    } else if (token.include || token.complex) {
      // 旧版四定的全位置“含”与普通“含”使用同一组号码。
      if (
        token.includePositions &&
        (definition.command !== '四定' || new Set(token.includePositions).size !== 4 || action)
      ) {
        return false
      }
      if (includeAction && includeAction !== choice) return false
      if (token.complexPlay && token.complexPlay !== definition.command) return false
      includeAction = choice
      form.includeAction = choice
      if (token.include) {
        if (form.include) return false
        form.include = digitsOnly(token.include)
      } else {
        if (form.complex) return false
        form.complex = digitsOnly(token.complex)
      }
    } else if (token.min) {
      if (definition.command !== '四定' || action === '除' || form.rangeMin) return false
      form.rangeMin = String(Number(token.min))
      form.rangeMax = String(Number(token.max ?? token.min))
    } else if (token.shape) {
      shapeAction = action || shapeAction
      if (!shapeAction) return false
      const shape = token.shape === '兄弟' ? '二兄弟' : token.shape
      const sibling = shape.endsWith('兄弟')
      const options = sibling
        ? quickPickBrotherOptions(definition)
        : quickPickRepeatOptions(definition)
      const values = sibling ? form.brothers : form.repeats
      if (!options.includes(shape) || values[shape]) return false
      values[shape] = shapeAction
    } else if (token.opposite !== undefined) {
      if (!action || (form.oppositeAction && form.oppositeAction !== action)) return false
      if (
        oppositeCount >= form.opposites.length ||
        (oppositeCount && (!token.opposite || !form.opposites[0]))
      ) {
        return false
      }
      if (token.opposite && !isQuickPickOppositeGroup(token.opposite)) return false
      form.oppositeAction = action
      form.opposites[oppositeCount++] = token.opposite
    } else if (token.positionAttribute || token.attributes || token.allAttribute) {
      const width = Math.max(4, definition.positionCount)
      let pattern = token.attributes
      if (token.positionAttribute) {
        const index = positions.findIndex((position) => position === token.attributePosition)
        // Legacy position exclusions and the form's wildcard exclusions have different matching rules.
        if (index < 0 || action === '除') return false
        pattern = '+'.repeat(index) + token.positionAttribute + '+'.repeat(width - index - 1)
      } else if (token.allAttribute) {
        if (definition.kind !== 'fixed' || definition.count !== 4) return false
        pattern = token.allAttribute.repeat(4)
      }
      const attributes = [...new Set<string>(pattern.replace(/\+/g, ''))] as Array<
        keyof QuickPickForm['attributes']
      >
      if (!action || pattern.length !== width || !attributes.length || form.combineAttributes) {
        return false
      }
      if (attributes.length > 1 && Object.values(form.attributes).some((item) => item.action)) {
        return false
      }
      for (const attribute of attributes) {
        const selected = positions.filter((_, index) => pattern[index] === attribute)
        if (
          form.attributes[attribute].action ||
          selected.length !== pattern.split(attribute).length - 1
        ) {
          return false
        }
        form.attributes[attribute] = { action, positions: selected }
      }
      form.combineAttributes = attributes.length > 1
    } else if (token.multipliers) {
      const selected = positionSet(token.multipliers)
      if (
        action !== '取' ||
        form.multiplierPositions.length ||
        selected.length !== token.multipliers.length
      ) {
        return false
      }
      form.multiplierPositions = selected
    }
    cursor = tokens.lastIndex
  }
  return true
}

function expandDirectNumber(expression: string) {
  const fixed = /^[0-9Xx*]{4,5}$/.test(expression)
  const count = expression.replace(/\D/g, '').length
  if (fixed && count >= 2) {
    const fifth = expression.length === 5
    if (fifth && (count !== 2 || !/\d$/.test(expression))) return expression
    const play = fifth ? '五位二定' : `${'二三四'[count - 2]}定`
    const positioned = [...'千百十个五'].map((position, index) =>
      /^[0-9]$/.test(expression[index] ?? '') ? position + expression[index] : ''
    )
    return positioned.join('') + play
  }
  const current = /^(\d{2,4})(?:([二三四])?现)?$/.exec(expression)
  if (current) {
    const playCount = '二三四'[count - 2]
    const digits = current[1]
    if ((!current[2] || current[2] === playCount) && [...digits].sort().join('') === digits) {
      return [...digits].map((digit) => `配${digit}`).join('') + `${playCount}现`
    }
  }
  return expression
}

function readRules(expression: string): QuickPickRules | undefined {
  const prize = /^(\d+)上奖(?:(\d+)组|(二定))?$/.exec(expression)
  if (prize && (prize[2] || prize[1].length === 1 || !prize[3])) {
    const template = prize[1].length === 1 && !prize[2]
    const definition = QUICK_PICK_DEFINITIONS.find(
      (item) => item.command === (template ? '二定' : '四定')
    )!
    const form = createQuickPickForm(definition)
    form.prizeMode = template ? 'template' : 'groups'
    form.prize = prize[1]
    form.prizeGroups = template ? '' : (prize[2] ?? '40')
    return { definition, form }
  }
  expression = expandDirectNumber(expression)
  const explicit = /^(.*?)(五位二定|[二三四][定现])(.*)$/.exec(expression)
  const implicit = !explicit
    ? /^((?:[千百十个五]+\d+)+|(?:\d+[千百十个五]+)+)(.*)$/.exec(expression)
    : null
  if (!explicit && !implicit) return

  let prefix = explicit?.[1] ?? implicit![1]
  let filters = explicit?.[3] ?? implicit![2]
  // Legacy positioning text may separate the number pools from the filters with a full stop.
  if (filters.startsWith('。')) filters = filters.slice(1)
  const implicitPositions = new Set(implicit?.[1].match(/[千百十个五]/g))
  if (implicit && !implicitPositions.has('五')) {
    for (const [, positions] of filters.matchAll(/([千百十个]{1,4})合\d+/g)) {
      for (const position of positions) implicitPositions.add(position)
    }
  }
  const fixedMode = [null, null, '二定', '三定', '四定'][implicitPositions.size]
  const command =
    explicit?.[2] ??
    (implicitPositions.has('五') && implicitPositions.size === 2 ? '五位二定' : fixedMode)
  if (!explicit && implicitPositions.has('五') && command !== '五位二定') return
  const definition = QUICK_PICK_DEFINITIONS.find((item) => item.command === command)
  if (!definition) return

  if (explicit && definition.kind === 'fixed') {
    // 旧写法允许全倒和配数后的合分写在玩法前面。
    const delayed = /^(\d+(?:全)?倒(?:配\d+)*)((?:(?:取|除)?[千百十个]+合\d+)+)$/.exec(prefix)
    if (delayed) {
      prefix = delayed[1]
      filters = delayed[2] + filters
    }
  }

  if (explicit && definition.kind !== 'current' && !prefix) {
    const reversed = /^(?:全)?倒(\d+)(.*)$/.exec(filters)
    if (reversed) {
      prefix = `${reversed[1]}倒`
      filters = reversed[2]
    } else if (definition.command === '四定') {
      // 四个位置都参与时，玩法写在号码池前后选中的位置相同。
      const positioned = /^((?:[千百十个]+\d+)+)。?/.exec(filters)
      if (positioned) {
        prefix = positioned[1]
        filters = filters.slice(positioned[0].length)
      }
    }
  }

  const form = createQuickPickForm(definition)
  if (definition.kind !== 'current' && /^(?:除)?[千百十个五]/.test(prefix)) {
    const rotation = /^(?:全)?倒(\d+)(.*)$/.exec(filters)
    if (rotation) {
      form.allTurn = rotation[1]
      filters = rotation[2]
    }
  }
  if (!readBase(definition, form, prefix) || !readFilters(definition, form, filters)) return
  if (
    implicit &&
    form.sumRules.some((rule) => rule.positions.some((pos) => !implicitPositions.has(pos)))
  )
    return
  if (implicit && definition.kind === 'fixed') {
    // 合分提到但没有单独指定号码池的位置，按全号回填，避免显式玩法补到其他位置。
    for (const position of quickPickPositions(definition)) {
      if (implicitPositions.has(position) && !form.positions[position]) {
        form.positions[position] = '0123456789'
      }
    }
  }
  return { definition, form }
}

/** Only restore rules that the existing form can write back without dropping a condition. */
export function parseQuickPickText(content: string): QuickPickRules | undefined {
  const rules = readRules(normalizeExpression(content))
  if (!rules) return
  try {
    const regenerated = buildQuickPickExpression(rules.definition, rules.form)
    const readBack = readRules(regenerated)
    if (
      readBack?.definition.command === rules.definition.command &&
      JSON.stringify(readBack.form) === JSON.stringify(rules.form)
    )
      return rules
  } catch {
    // A recognized text instruction may still use a combination that the form cannot represent.
  }
}

export function restoreQuickPickText(content: string): QuickPickFormGroup[] | undefined {
  const commands = splitQuickPickText(content)
  const groups: QuickPickFormGroup[] = []
  for (const command of commands) {
    const rules = parseQuickPickText(command)
    const amount = quickPickTextAmount(command)
    if (!rules || (commands.length > 1 && !amount)) return
    groups.push({ ...rules, amount })
  }
  return groups
}
