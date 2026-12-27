export const QUICK_PICK_POSITIONS = ['千', '百', '十', '个', '五'] as const
export const QUICK_PICK_OPPOSITE_LIMIT = 10
export const QUICK_PICK_AMOUNT_MESSAGE = '单注金额最少 0.1，最多一位小数'
export const QUICK_PICK_UNPOSITIONED_SUMS = [
  { key: 'two', label: '两数合', count: 2 },
  { key: 'three', label: '三数合', count: 3 }
] as const

export type QuickPickPosition = (typeof QUICK_PICK_POSITIONS)[number]
export type QuickPickChoice = '' | '取' | '除'
export type QuickPickKind = 'fixed' | 'current' | 'fifth'
type QuickPickUnpositionedSum = (typeof QUICK_PICK_UNPOSITIONED_SUMS)[number]['key']

export interface QuickPickDefinition {
  label: string
  command: string
  kind: QuickPickKind
  count: number
  positionCount: number
}

export interface QuickPickSumRule {
  positions: QuickPickPosition[]
  digits: string
  action?: QuickPickChoice
}

export interface QuickPickAttributeRule {
  action: QuickPickChoice
  positions: QuickPickPosition[]
}

export interface QuickPickForm {
  positions: Record<QuickPickPosition, string>
  pools: string[]
  positionAction: QuickPickChoice
  excludePositionsIndividually: boolean
  rotationAction: QuickPickChoice
  sumAction: QuickPickChoice
  sumRules: QuickPickSumRule[]
  unpositionedSums: Record<QuickPickUnpositionedSum, { enabled: boolean; digits: string }>
  allTurn: string
  prize: string
  prizeMode: 'filter' | 'template' | 'groups'
  prizeGroups: string
  exclude: string
  multiplierPositions: QuickPickPosition[]
  includeAction: QuickPickChoice
  include: string
  complex: string
  rangeMin: string
  rangeMax: string
  repeats: Record<string, QuickPickChoice>
  brothers: Record<string, QuickPickChoice>
  oppositeAction: QuickPickChoice
  opposites: string[]
  attributes: Record<'单' | '双' | '大' | '小', QuickPickAttributeRule>
  combineAttributes: boolean
}

export const QUICK_PICK_DEFINITIONS: QuickPickDefinition[] = [
  { label: '二字定', command: '二定', kind: 'fixed', count: 2, positionCount: 4 },
  { label: '三字定', command: '三定', kind: 'fixed', count: 3, positionCount: 4 },
  { label: '四字定', command: '四定', kind: 'fixed', count: 4, positionCount: 4 },
  { label: '二字现', command: '二现', kind: 'current', count: 2, positionCount: 2 },
  { label: '三字现', command: '三现', kind: 'current', count: 3, positionCount: 3 },
  { label: '四字现', command: '四现', kind: 'current', count: 4, positionCount: 4 },
  { label: '五位二定', command: '五位二定', kind: 'fifth', count: 2, positionCount: 5 }
]

// Keep the position groups in the same order as the quick-pick form's full-number preview.
const fullPositionPatterns: Record<string, string[]> = {
  二定: ['00XX', '0X0X', '0XX0', 'X00X', 'X0X0', 'XX00'],
  三定: ['000X', '0X00', '00X0', 'X000'],
  四定: ['0000'],
  五位二定: ['0XXX0', 'XX0X0', 'X0XX0', 'XXX00']
}

const fullPositionSums: Record<string, string> = {
  二定: '两数合',
  三定: '三数合',
  四定: '四数合'
}
const allDigits = '0123456789'

export const createQuickPickForm = (definition: QuickPickDefinition): QuickPickForm => ({
  positions: { 千: '', 百: '', 十: '', 个: '', 五: '' },
  pools: ['', '', '', ''],
  positionAction: definition.kind === 'current' ? '' : '取',
  excludePositionsIndividually: false,
  rotationAction: definition.kind === 'current' ? '取' : '',
  sumAction: '取',
  sumRules: Array.from({ length: 4 }, () => ({ positions: [], digits: '' })),
  unpositionedSums: {
    two: { enabled: false, digits: '' },
    three: { enabled: false, digits: '' }
  },
  allTurn: '',
  prize: '',
  prizeMode: 'filter',
  prizeGroups: '',
  exclude: '',
  multiplierPositions: [],
  includeAction: '取',
  include: '',
  complex: '',
  rangeMin: '',
  rangeMax: '',
  repeats: { 双重: '', 双双重: '', 三重: '', 四重: '' },
  brothers: { 二兄弟: '', 三兄弟: '', 四兄弟: '' },
  oppositeAction: '',
  opposites: ['', '', ''],
  combineAttributes: false,
  attributes: {
    单: { action: '', positions: [] },
    双: { action: '', positions: [] },
    大: { action: '', positions: [] },
    小: { action: '', positions: [] }
  }
})

const fullPlayCommand = (definition: QuickPickDefinition) => {
  const sum = fullPositionSums[definition.command]
  return sum ? `${definition.command}${sum}${allDigits}` : definition.command
}

const allNumbers = (count: number) =>
  Array.from({ length: 10 ** count }, (_, index) => String(index).padStart(count, '0'))

const countUpperPrizeGroups = (prize: string) => {
  const digitCounts = (digits: string) =>
    [...digits].reduce<number[]>((counts, digit) => {
      counts[Number(digit)] += 1
      return counts
    }, Array(10).fill(0))
  const available = digitCounts(prize)
  return allNumbers(4).filter((number) => {
    const counts = digitCounts(number)
    return prize.length < 4
      ? counts.every((count, digit) => count >= available[digit])
      : counts.every((count, digit) => count <= available[digit])
  }).length
}

export const buildDefaultQuickPickPreview = (definition: QuickPickDefinition) => {
  const numbers = allNumbers(definition.count)
  const selections =
    definition.kind === 'current'
      ? numbers
          .filter((number) =>
            [...number].every((digit, index) => !index || digit >= number[index - 1])
          )
          .map((number) => (definition.count === 4 ? `${number}现` : number))
      : fullPositionPatterns[definition.command].flatMap((pattern) =>
          numbers.map((number) => {
            let index = 0
            return pattern.replace(/0/g, () => number[index++])
          })
        )

  // Fixed plays need an explicit full-range condition for the existing submission parser.
  return {
    content: definition.command,
    amountPrefix: `${fullPlayCommand(definition)}各`,
    selections
  }
}

export const quickPickPositions = (definition: QuickPickDefinition): QuickPickPosition[] =>
  QUICK_PICK_POSITIONS.slice(0, definition.positionCount)

export const quickPickRepeatOptions = (definition: QuickPickDefinition): string[] => {
  if (definition.kind === 'fifth' || definition.count === 2) return ['双重']
  if (definition.count === 3) return ['双重', '三重']
  if (definition.kind === 'current') return ['双重', '三重', '四重']
  return ['双重', '双双重', '三重', '四重']
}

export const quickPickBrotherOptions = (definition: QuickPickDefinition): string[] => {
  if (definition.kind === 'fifth' || definition.count === 2) return ['二兄弟']
  if (definition.count === 3) return ['二兄弟', '三兄弟']
  return ['二兄弟', '三兄弟', '四兄弟']
}

const uniqueDigits = (value: string) => [...new Set(value.replace(/\D/g, ''))].join('')
const rawDigits = (value: string) => value.replace(/\D/g, '')

export const isQuickPickOppositeGroup = (value: string) =>
  /^\d+$/.test(value) && value.length <= QUICK_PICK_OPPOSITE_LIMIT && new Set(value).size >= 2

const buildBase = (definition: QuickPickDefinition, form: QuickPickForm, useReferenceWords: boolean) => {
  const allTurn = useReferenceWords ? '' : rawDigits(form.allTurn)
  const pools = form.pools.slice(0, definition.count).map(uniqueDigits).filter(Boolean)

  if (definition.kind === 'current') {
    if (pools.length && form.rotationAction) {
      const completePools = useReferenceWords ? pools : Array.from(
        { length: definition.count },
        (_, index) => pools[index] || allDigits
      )
      return `${form.rotationAction === '除' ? '除' : ''}配${completePools.join('配')}${definition.command}`
    }
    return definition.command
  }

  const positions = quickPickPositions(definition)
  const groups = form.positionAction
    ? positions
        .map((position) => ({ position, digits: uniqueDigits(form.positions[position]) }))
        .filter((item) => item.digits)
    : []
  const positionPools = groups.map(({ position, digits }) => `${position}${digits}`)
  const excludeTogether =
    (definition.kind === 'fixed' || useReferenceWords) && !form.excludePositionsIndividually
  const positionPrefix =
    form.positionAction === '除' && positionPools.length
      ? `除${positionPools.join(excludeTogether ? '' : '除')}`
      : positionPools.join('')
  if (form.rotationAction && pools.length) {
    const action = form.rotationAction
    if (allTurn) {
      if (definition.kind === 'fixed' && action === '取') {
        return `${allTurn}全倒配${pools.join('配')}${definition.command}`
      }
      const paired =
        definition.kind === 'fifth' && pools.length === 1 ? [...pools, allDigits] : pools
      return `${allTurn}全倒${definition.command}${action}配${paired.join('配')}`
    }
    const paired = !useReferenceWords && definition.kind === 'fifth' && pools.length === 1
      ? [...pools, allDigits]
      : pools
    return `${action === '除' ? '除' : ''}配${paired.join('配')}${definition.command}`
  }
  if (allTurn) {
    if (
      definition.command === '二定' &&
      !form.excludePositionsIndividually &&
      positionPools.length
    ) {
      return `${positionPrefix}${definition.command}全倒${allTurn}`
    }
    if (positionPools.length) {
      const positionFilters =
        form.positionAction === '除' && definition.command === '四定' && excludeTogether
          ? `除${positionPools.join('')}`
          : positionPools.map((pool) => `${form.positionAction}${pool}`).join('')
      return `${allTurn}全倒${definition.command}${positionFilters}`
    }
    return definition.kind === 'fifth'
      ? `${definition.command}全倒${allTurn}`
      : `${allTurn}全倒${definition.command}`
  }
  return `${positionPrefix}${definition.command}`
}

const buildAttributeFilters = (
  definition: QuickPickDefinition,
  form: QuickPickForm,
  useReferenceWords: boolean
) => {
  const positions = quickPickPositions(definition)
  const attributes = ['单', '双', '大', '小'] as const
  if (form.combineAttributes) {
    const active = attributes.filter((attribute) => {
      const rule = form.attributes[attribute]
      return rule.action && rule.positions.length
    })
    if (active.length) {
      const action = form.attributes[active[0]].action
      const slots = active.flatMap((attribute) => form.attributes[attribute].positions)
      if (
        active.every((attribute) => form.attributes[attribute].action === action) &&
        new Set(slots).size === slots.length
      ) {
        const pattern = Array.from({ length: Math.max(4, definition.positionCount) }, () => '+')
        for (const attribute of active) {
          for (const position of form.attributes[attribute].positions) {
            const index = positions.indexOf(position)
            if (index >= 0) pattern[index] = attribute
          }
        }
        return `${action}${pattern.join('')}`
      }
    }
  }
  const filters: string[] = []
  const orderedAttributes = useReferenceWords
    ? attributes
    : attributes.filter((item) => form.attributes[item].action === '取')
        .concat(attributes.filter((item) => form.attributes[item].action === '除'))
  for (const attribute of orderedAttributes) {
    const rule = form.attributes[attribute]
    if (!rule.action || !rule.positions.length) continue
    const pattern = Array.from({ length: Math.max(4, definition.positionCount) }, () => '+')
    for (const position of rule.positions) {
      const index = positions.indexOf(position)
      if (index >= 0) pattern[index] = attribute
    }
    filters.push(`${rule.action}${pattern.join('')}`)
  }
  return filters.join('')
}

export const hasQuickPickMultiplierBase = (definition: QuickPickDefinition, form: QuickPickForm) =>
  (Boolean(form.positionAction) &&
    quickPickPositions(definition).some((position) => uniqueDigits(form.positions[position]))) ||
  (Boolean(form.rotationAction) &&
    form.pools.slice(0, definition.count).some((pool) => uniqueDigits(pool))) ||
  Boolean(rawDigits(form.allTurn) || uniqueDigits(form.complex))

export const isQuickPickPrizeDisabled = (definition: QuickPickDefinition, form: QuickPickForm) => {
  if (definition.kind === 'current') return true
  if (form.rotationAction) return form.pools.slice(0, definition.count).some((pool) => !!rawDigits(pool))
  return (
    Boolean(form.positionAction) &&
    quickPickPositions(definition).filter((position) => rawDigits(form.positions[position])).length >=
      definition.count
  )
}

export const buildQuickPickExpression = (
  definition: QuickPickDefinition,
  form: QuickPickForm,
  useReferenceWords = false
) => {
  if (form.prizeMode === 'template') {
    return /^\d$/.test(form.prize) ? `${form.prize}上奖` : definition.command
  }
  if (form.prizeMode === 'groups') {
    if (!/^\d+$/.test(form.prize)) return definition.command
    const groups = /^[1-9]\d*$/.test(form.prizeGroups) ? Number(form.prizeGroups) : 40
    return `${form.prize}上奖${Math.min(groups, countUpperPrizeGroups(form.prize))}组`
  }
  const positions = quickPickPositions(definition)
  const base = buildBase(definition, form, useReferenceWords)
  let value = base
  let previousSumAction: QuickPickChoice = ''

  for (const item of form.sumRules) {
    const selected = positions.filter((position) => item.positions.includes(position))
    const digits = uniqueDigits(item.digits)
    if (!digits || !selected.length) continue
    const action = item.action || form.sumAction || '取'
    value += `${useReferenceWords && action === previousSumAction ? '' : action}${selected.join('')}合${digits}`
    previousSumAction = action
  }
  for (const sum of QUICK_PICK_UNPOSITIONED_SUMS) {
    const rule = form.unpositionedSums[sum.key]
    const digits = uniqueDigits(rule.digits)
    if (!rule.enabled || !digits || definition.count < sum.count) continue
    value += `${sum.label}${digits}`
  }
  if (form.prize) value += `上奖${rawDigits(form.prize)}`
  const excluded = uniqueDigits(form.exclude)
  const excludedInclude =
    useReferenceWords && form.includeAction === '除' ? uniqueDigits(form.include) : ''
  if (excluded || excludedInclude) {
    value += useReferenceWords ? `排${excluded}${excludedInclude}` : `排除${excluded}`
  }
  const rotation = useReferenceWords && definition.kind !== 'current' ? rawDigits(form.allTurn) : ''
  if (rotation) value += `全倒${rotation}`
  if (form.include && !excludedInclude) {
    const label = form.includeAction === '除' ? '除含' : '含'
    value += `${label}${uniqueDigits(form.include)}`
  }
  if (form.complex) {
    const complex = uniqueDigits(form.complex)
    let prefix = ''
    if (form.includeAction === '除') prefix = `除${definition.command}`
    else if (useReferenceWords && value !== base) prefix = definition.command
    value += `${prefix}复式${complex}`
  }
  let range = ''
  if (definition.command === '四定' && form.rangeMin) {
    range = `值${Math.min(37, Number(form.rangeMin))}`
    if (form.rangeMax) range += `值${Math.min(37, Number(form.rangeMax))}`
    if (!useReferenceWords) value += `取${range}`
  }
  let previousShapeAction: QuickPickChoice = ''
  const shapes = [...quickPickRepeatOptions(definition), ...quickPickBrotherOptions(definition)]
  for (const option of shapes) {
    const action = form.repeats[option] || form.brothers[option]
    if (!action) continue
    if (!useReferenceWords || action !== previousShapeAction) value += action
    value += useReferenceWords && option === '二兄弟' ? '两兄弟' : option
    previousShapeAction = action
  }
  if (form.oppositeAction) {
    const groups = form.opposites.map(rawDigits).filter(Boolean)
    if (!groups.length) {
      value += `${form.oppositeAction}对数`
    } else if (useReferenceWords) {
      value += `${form.oppositeAction}对数${groups.join('-')}`
    } else {
      for (const digits of groups) {
        value += `${form.oppositeAction}对数${digits.length === 1 ? digits.repeat(2) : digits}`
      }
    }
  }
  value += buildAttributeFilters(definition, form, useReferenceWords)
  if (useReferenceWords) value += range
  const selected = positions.filter(
    (position) => position !== '五' && form.multiplierPositions.includes(position)
  )
  if (
    definition.kind !== 'current' &&
    selected.length > 0 &&
    selected.length === definition.positionCount - definition.count &&
    hasQuickPickMultiplierBase(definition, form)
  ) {
    value += `取乘号位置${selected.join('')}`
  }
  const pairedTwo = /^(除)?(配\d+配\d+)二定$/.exec(base)
  if (!useReferenceWords && pairedTwo && value !== base) {
    return `二定${pairedTwo[1] || '取'}${pairedTwo[2]}${value.slice(base.length)}`
  }
  return value
}

// Keep the generated wording on screen and use the explicit aliases for preview and submission.
export const quickPickFormPreviewInput = (expression: string) => {
  let content = expression.replace(/([取除]对数)(\d)(?![\d-])/g, '$1$2$2')
  const paired = /^(除)?((?:配\d+)+)(五位二定|[二三四]现)/.exec(content)
  if (paired) {
    const count = QUICK_PICK_DEFINITIONS.find(({ command }) => command === paired[3])!.count
    const missing = count - (paired[2].match(/配/g)?.length ?? 0)
    if (missing > 0) {
      content = `${paired[1] || ''}${paired[2]}${`配${allDigits}`.repeat(missing)}${paired[3]}${content.slice(paired[0].length)}`
    }
  }

  const rotation = /^(.*?)(五位二定|[二三四]定)(.*?)全倒(\d+)(.*)$/.exec(content)
  if (rotation) {
    const [, prefix, play, earlyFilters, inventory, remaining] = rotation
    const filters = earlyFilters + remaining
    if (/^(?:除)?配/.test(prefix)) {
      content = prefix.startsWith('除') || play === '五位二定'
        ? `${inventory}全倒${play}${prefix.startsWith('除') ? '' : '取'}${prefix}${filters}`
        : `${inventory}全倒${prefix}${play}${filters}`
    } else {
      content = `${prefix}${play}全倒${inventory}${filters}`
    }
  }

  const play = /五位二定|[二三四][定现]/.exec(content)
  if (play) {
    const end = play.index + play[0].length
    content = content.slice(0, end) + content.slice(end).replace(/(?:五位二定|[二三四][定现])复式/g, '复式')
  }
  const pairedTwo = /^(除)?(配\d+配\d+)二定(.+)$/.exec(content)
  if (pairedTwo) return `二定${pairedTwo[1] || '取'}${pairedTwo[2]}${pairedTwo[3]}`

  // Position-only shorthand in legacy chat retains its original implicit slots.
  return /^(?:[千百十个五]+\d+)+(?:[二三]定|五位二定)/.test(content) ? `取${content}` : content
}

export const isQuickPickAmount = (amount: number) => amount > 0 && /^\d+(?:\.\d)?$/.test(String(amount))

export const buildQuickPickCommand = (
  definition: QuickPickDefinition,
  form: QuickPickForm,
  amount: number
) => {
  if (!isQuickPickAmount(amount)) throw new Error(QUICK_PICK_AMOUNT_MESSAGE)
  const expression = buildQuickPickExpression(definition, form)
  const command = expression === definition.command ? fullPlayCommand(definition) : expression
  return `${command}各${Number(amount)}`
}
