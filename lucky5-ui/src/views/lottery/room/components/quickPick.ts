export const QUICK_PICK_POSITIONS = ['千', '百', '十', '个', '五'] as const
export const QUICK_PICK_OPPOSITE_LIMIT = 10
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

export const createQuickPickForm = (definition: QuickPickDefinition): QuickPickForm => ({
  positions: { 千: '', 百: '', 十: '', 个: '', 五: '' },
  pools: ['', '', '', ''],
  positionAction: definition.kind === 'current' ? '' : '取',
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

const hasFilters = (form: QuickPickForm) =>
  form.sumRules.some((item) => item.positions.length >= 2 && uniqueDigits(item.digits)) ||
  Object.values(form.unpositionedSums).some((item) => item.enabled && uniqueDigits(item.digits)) ||
  uniqueDigits(form.prize) ||
  uniqueDigits(form.exclude) ||
  uniqueDigits(form.include) ||
  uniqueDigits(form.complex) ||
  Object.values(form.repeats).some(Boolean) ||
  Object.values(form.brothers).some(Boolean) ||
  Boolean(form.oppositeAction) ||
  Object.values(form.attributes).some((item) => item.action && item.positions.length) ||
  form.multiplierPositions.length > 0 ||
  (form.rangeMin && form.rangeMax)

const buildBase = (definition: QuickPickDefinition, form: QuickPickForm) => {
  const allTurn = rawDigits(form.allTurn)

  if (definition.kind === 'current') {
    const pools = form.pools.slice(0, definition.count).map(uniqueDigits)
    if (pools.some(Boolean)) {
      if (pools.some((item) => !item))
        throw new Error(`${definition.label}需要填写 ${definition.count} 组配数`)
      return `${form.rotationAction === '除' ? '除' : ''}配${pools.join('配')}${definition.command}`
    }
    if (!hasFilters(form)) throw new Error('请填写配数或筛选条件')
    return definition.command
  }

  const positions = quickPickPositions(definition)
  const groups = positions
    .map((position) => ({ position, digits: uniqueDigits(form.positions[position]) }))
    .filter((item) => item.digits)
  const pools = form.pools.slice(0, definition.count).map(uniqueDigits)
  if (form.rotationAction) {
    if (allTurn && definition.kind === 'fixed') {
      if (form.rotationAction === '除') throw new Error('全转和配数同时填写时，请选择取配数')
      const paired = pools.filter(Boolean)
      if (!paired.length) throw new Error('请至少填写一组配数')
      return `${allTurn}全倒配${paired.join('配')}${definition.command}`
    }
    if (pools.some((item) => !item))
      throw new Error(`${definition.label}配数全转需要填写 ${definition.count} 组配数`)
    return `${form.rotationAction === '除' ? '除' : ''}${pools
      .map((item) => `配${item}`)
      .join('')}${definition.command}`
  }
  if (allTurn) {
    if (groups.length) throw new Error('定位号码和全转号码不能同时填写')
    return definition.kind === 'fifth'
      ? `${definition.command}全倒${allTurn}`
      : `${allTurn}全倒${definition.command}`
  }
  if (groups.length) {
    if (!form.positionAction) throw new Error('请选择定位置的取或除')
    if (form.positionAction === '除') {
      return `${groups.map((item) => `除${item.position}${item.digits}`).join('')}${definition.command}`
    }
    return `${groups.map((item) => `${item.position}${item.digits}`).join('')}${definition.command}`
  }
  if (!hasFilters(form)) throw new Error('请填写定位号码、配数全转、全转、复式或筛选条件')
  return definition.command
}

const buildAttributeFilters = (definition: QuickPickDefinition, form: QuickPickForm) => {
  const positions = quickPickPositions(definition)
  const attributes = ['单', '双', '大', '小'] as const
  if (form.combineAttributes) {
    const pattern = Array.from({ length: Math.max(4, definition.positionCount) }, () => '+')
    let action: QuickPickChoice = ''
    for (const attribute of attributes) {
      const rule = form.attributes[attribute]
      if (!rule.action || !rule.positions.length) continue
      if (action && action !== rule.action) throw new Error('属性组合必须统一选择取或除')
      action = rule.action
      for (const position of rule.positions) {
        const index = positions.indexOf(position)
        if (index < 0 || pattern[index] !== '+') throw new Error('属性组合每个位置只能选择一项')
        pattern[index] = attribute
      }
    }
    return action ? `${action}${pattern.join('')}` : ''
  }
  const filters: string[] = []
  for (const action of ['取', '除'] as const) {
    for (const attribute of attributes) {
      const rule = form.attributes[attribute]
      if (rule.action !== action) continue
      const pattern = Array.from({ length: Math.max(4, definition.positionCount) }, () => '+')
      for (const position of rule.positions) {
        const index = positions.indexOf(position)
        if (index >= 0) pattern[index] = attribute
      }
      if (rule.positions.length) filters.push(`${action}${pattern.join('')}`)
    }
  }
  return filters.join('')
}

export const hasQuickPickMultiplierBase = (definition: QuickPickDefinition, form: QuickPickForm) =>
  (Boolean(form.positionAction) &&
    quickPickPositions(definition).some((position) => uniqueDigits(form.positions[position]))) ||
  (Boolean(form.rotationAction) &&
    form.pools.slice(0, definition.count).every((pool) => uniqueDigits(pool))) ||
  Boolean(rawDigits(form.allTurn) || uniqueDigits(form.complex))

export const buildQuickPickExpression = (definition: QuickPickDefinition, form: QuickPickForm) => {
  if (form.prizeMode === 'template') {
    if (!/^\d$/.test(form.prize)) throw new Error('单数字上奖请输入一个数字')
    return `${form.prize}上奖`
  }
  if (form.prizeMode === 'groups') {
    if (!/^\d+$/.test(form.prize) || !/^[1-9]\d*$/.test(form.prizeGroups)) {
      throw new Error('请填写上奖号码和有效组数')
    }
    return `${form.prize}上奖${form.prizeGroups}组`
  }
  const positions = quickPickPositions(definition)
  if (form.multiplierPositions.length) {
    if (definition.kind === 'current' || definition.label === '四字定') {
      throw new Error('当前玩法没有乘号位置')
    }
    const requiredMultiplierCount = definition.positionCount - definition.count
    if (form.multiplierPositions.length !== requiredMultiplierCount) {
      throw new Error(`${definition.label}乘号位置必须选择${requiredMultiplierCount}个位置`)
    }
    if (definition.kind === 'fifth' && form.multiplierPositions.includes('五')) {
      throw new Error('五位二定的第五位不能作为乘号位置')
    }
    if (!hasQuickPickMultiplierBase(definition, form)) {
      throw new Error('乘号位置需先填写定位、配数全转、全转或复式号码')
    }
  }
  let value = buildBase(definition, form)

  for (const item of form.sumRules) {
    const selected = positions.filter((position) => item.positions.includes(position))
    const digits = uniqueDigits(item.digits)
    if (!digits && selected.length === 0) continue
    if (!digits || selected.length < 2) throw new Error('合分必须选择至少两个位置并填写合数')
    value += `${item.action || form.sumAction || '取'}${selected.join('')}合${digits}`
  }
  for (const sum of QUICK_PICK_UNPOSITIONED_SUMS) {
    const rule = form.unpositionedSums[sum.key]
    if (!rule.enabled) continue
    const digits = uniqueDigits(rule.digits)
    if (!digits) throw new Error('请填写不定位胆合分')
    if (definition.count < sum.count) {
      throw new Error(`当前玩法不支持${sum.label}`)
    }
    value += `${sum.label}${digits}`
  }
  if (form.prize) value += `上奖${rawDigits(form.prize)}`
  if (form.exclude) value += `排除${uniqueDigits(form.exclude)}`
  if (form.include) {
    value += `${form.includeAction === '除' ? '除' : ''}含${uniqueDigits(form.include)}`
  }
  if (form.complex) {
    const complex = uniqueDigits(form.complex)
    value += `${form.includeAction === '除' ? `除${definition.command}` : ''}复式${complex}`
  }
  if (definition.label === '四字定' && form.rangeMin && form.rangeMax) {
    value += `取值${Number(form.rangeMin)}值${Number(form.rangeMax)}`
  }
  for (const option of quickPickRepeatOptions(definition)) {
    const action = form.repeats[option]
    if (action) value += `${action}${option}`
  }
  for (const option of quickPickBrotherOptions(definition)) {
    const action = form.brothers[option]
    if (action) value += `${action}${option}`
  }
  if (form.oppositeAction) {
    const groups = form.opposites.map(rawDigits).filter(Boolean)
    if (!groups.length) {
      value += `${form.oppositeAction}对数`
    } else {
      for (const digits of groups) {
        if (!isQuickPickOppositeGroup(digits)) {
          throw new Error('每组对数最多填写10位，至少包含两个不同数字')
        }
        value += `${form.oppositeAction}对数${digits}`
      }
    }
  }
  value += buildAttributeFilters(definition, form)
  if (form.multiplierPositions.length) {
    const selected = positions.filter((position) => form.multiplierPositions.includes(position))
    value += `取乘号位置${selected.join('')}`
  }
  return value
}

export const buildQuickPickCommand = (
  definition: QuickPickDefinition,
  form: QuickPickForm,
  amount: number
) => {
  if (!Number.isFinite(amount) || amount <= 0) throw new Error('请输入正确金额')
  return `${buildQuickPickExpression(definition, form)}各${Number(amount)}`
}
