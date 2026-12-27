<script setup lang="ts">
import { computed, nextTick, ref, shallowReactive, shallowRef, watch } from 'vue'
import { useVirtualList } from '@vueuse/core'
import { ElMessage, ElMessageBox } from 'element-plus'
import { previewRoomBetApi, type RoomCredential } from '@/api/lottery/room'
import QuickPickChoice from './QuickPickChoice.vue'
import {
  buildDefaultQuickPickPreview,
  buildQuickPickCommand,
  buildQuickPickExpression,
  createQuickPickForm,
  isQuickPickAmount,
  isQuickPickPrizeDisabled,
  QUICK_PICK_AMOUNT_MESSAGE,
  QUICK_PICK_DEFINITIONS,
  QUICK_PICK_OPPOSITE_LIMIT,
  QUICK_PICK_UNPOSITIONED_SUMS,
  quickPickBrotherOptions,
  quickPickFormPreviewInput,
  quickPickPositions,
  quickPickRepeatOptions,
  type QuickPickChoice as Choice,
  type QuickPickPosition
} from './quickPick'
import { restoreQuickPickText, type QuickPickFormGroup } from './quickPickText'

const props = defineProps<{
  visible: boolean
  period: string
  balance: number
  credential: RoomCredential
}>()

const emit = defineEmits<{
  close: []
  submit: [content: string]
}>()

const activePlay = ref(QUICK_PICK_DEFINITIONS[0].label)
const definition = computed(
  () => QUICK_PICK_DEFINITIONS.find((item) => item.label === activePlay.value)!
)
const form = ref(createQuickPickForm(definition.value))
const amount = ref<number | null>(null)
const textSource = ref('')
const generated = shallowRef<
  (Awaited<ReturnType<typeof previewRoomBetApi>> & { displayContent?: string }) | null
>(null)
const localPreview = shallowRef<ReturnType<typeof buildDefaultQuickPickPreview>>()
const previewing = ref(false)
const sourceMode = ref<'form' | 'text'>('form')
const textBackfilled = ref(false)
const ruleGroups = ref<QuickPickFormGroup[]>([])
const selectedGroup = ref(0)
const currentGroup = computed(() => ruleGroups.value[selectedGroup.value])
const maxNumberColumns = 7
const numberViewportRows = 7
const numberRowHeight = 44
const numberPages = shallowReactive(new Map<number, string[]>())
const pendingPages = new Set<number>()
const failedPages = shallowReactive(new Set<number>())
let previewRequest = 0

const positions = computed(() => quickPickPositions(definition.value))
const isFifth = computed(() => definition.value.kind === 'fifth')
const repeats = computed(() => quickPickRepeatOptions(definition.value))
const brothers = computed(() => quickPickBrotherOptions(definition.value))
const attributePairs = [
  ['单', '双'],
  ['大', '小']
] as const
const isFixed = computed(() => definition.value.kind !== 'current')
const unpositionedSums = computed(() =>
  QUICK_PICK_UNPOSITIONED_SUMS.filter((item) => item.count <= definition.value.count)
)
const positionLabel = (position: QuickPickPosition) =>
  ({ 千: '仟', 百: '佰', 十: '拾', 个: '个', 五: '五' })[position]
const noteCount = computed(() => generated.value?.count ?? 0)
const numberColumns = computed(() => Math.min(maxNumberColumns, Math.max(1, noteCount.value)))
const numberRows = computed(() =>
  Array.from(
    { length: Math.ceil(noteCount.value / numberColumns.value) },
    (_, index) => index * numberColumns.value
  )
)
const {
  list: visibleRows,
  containerProps: numberContainer,
  wrapperProps: numberWrapper,
  scrollTo: scrollToNumberRow
} = useVirtualList(numberRows, { itemHeight: numberRowHeight, overscan: 4 })
const numberGridStyle = computed(() => ({
  '--number-cols': numberColumns.value,
  '--number-row-height': `${numberRowHeight}px`,
  '--number-grid-height': `${Math.min(numberRows.value.length, numberViewportRows) * numberRowHeight}px`
}))
const visibleNumberPages = computed(() => {
  const result = generated.value
  const rows = visibleRows.value
  if (!result || localPreview.value || !rows.length) return []
  const first = Math.floor(rows[0].data / result.pageSize) + 1
  const lastNumber = Math.min(noteCount.value, rows[rows.length - 1].data + numberColumns.value) - 1
  const last = Math.floor(lastNumber / result.pageSize) + 1
  return Array.from({ length: Math.max(0, last - first + 1) }, (_, index) => first + index)
})
const visibleNumberRows = computed(() =>
  visibleRows.value.map(({ data: start }) => ({
    start,
    cells: Array.from(
      { length: Math.min(numberColumns.value, noteCount.value - start) },
      (_, offset) => {
        const index = start + offset
        if (localPreview.value) return localPreview.value.selections[index]
        const pageSize = generated.value?.pageSize ?? 1
        return numberPages.get(Math.floor(index / pageSize) + 1)?.[index % pageSize]
      }
    )
  }))
)
const hasVisiblePageError = computed(() =>
  visibleNumberPages.value.some((page) => failedPages.has(page))
)
const amountsFixed = computed(() => !!generated.value && generated.value.amountPrefix == null)
const usesGroupAmounts = computed(() => ruleGroups.value.length > 1)
const showFourCurrentSuffix = computed(
  () =>
    definition.value.command === '四现' &&
    !usesGroupAmounts.value &&
    (sourceMode.value === 'form' || textBackfilled.value)
)
const specialPrize = computed(() => form.value.prizeMode !== 'filter')
const showSumRuleActions = computed(() => form.value.sumRules.some((rule) => rule.action))
const showAttributeCombination = computed(
  () =>
    form.value.combineAttributes ||
    Object.values(form.value.attributes).filter((rule) => rule.action && rule.positions.length)
      .length > 1
)
const inactiveAttributeHint = computed(() => {
  const missingAction: string[] = []
  const missingPositions: string[] = []
  for (const attribute of attributePairs.flat()) {
    const { action, positions: selected } = form.value.attributes[attribute]
    if (!action && selected.length) missingAction.push(attribute)
    if (action && !selected.length) missingPositions.push(attribute)
  }
  return [
    missingAction.length ? `${missingAction.join('、')}未选取或除` : '',
    missingPositions.length ? `${missingPositions.join('、')}未选位置` : ''
  ]
    .filter(Boolean)
    .join('；')
})
const total = computed(() => {
  if (amountsFixed.value) return generated.value?.total ?? 0
  const unitAmount = Number(amount.value)
  return isQuickPickAmount(unitAmount) ? Number((noteCount.value * unitAmount).toFixed(2)) : 0
})
const prizeDisabled = computed(() => isQuickPickPrizeDisabled(definition.value, form.value))

const clearResult = () => {
  previewRequest += 1
  generated.value = null
  localPreview.value = undefined
  previewing.value = false
  numberPages.clear()
  pendingPages.clear()
  failedPages.clear()
}

const reset = () => {
  form.value = createQuickPickForm(definition.value)
  ruleGroups.value = []
  selectedGroup.value = 0
  amount.value = null
  sourceMode.value = 'form'
  textBackfilled.value = false
  clearResult()
}

const activateGroup = (index: number) => {
  const group = ruleGroups.value[index]
  if (!group) return
  selectedGroup.value = index
  activePlay.value = group.definition.label
  form.value = group.form
}

const switchPlay = async (play: string) => {
  if (play === activePlay.value) return
  if (noteCount.value > 0) {
    try {
      await ElMessageBox.confirm('已生成的号码尚未提交，确定切换玩法吗？', '切换玩法', {
        confirmButtonText: '确定',
        cancelButtonText: '取消'
      })
    } catch {
      return
    }
  }
  activePlay.value = play
  if (currentGroup.value) {
    form.value = createQuickPickForm(definition.value)
    currentGroup.value.definition = definition.value
    currentGroup.value.form = form.value
    clearResult()
  } else {
    reset()
  }
}

const setBaseChoice = (field: 'positionAction' | 'rotationAction', value: Choice) => {
  form.value[field] = value
  if (!value) return
  if (field === 'positionAction') {
    form.value.excludePositionsIndividually = false
    form.value.rotationAction = ''
  } else {
    form.value.positionAction = ''
  }
}

const togglePosition = (items: QuickPickPosition[], position: QuickPickPosition) => {
  const index = items.indexOf(position)
  if (index >= 0) items.splice(index, 1)
  else items.push(position)
}

const selectUnpositionedSum = (key: 'two' | 'three', event: Event) => {
  const enabled = (event.target as HTMLInputElement).checked
  form.value.unpositionedSums[key].enabled = enabled
  if (enabled) form.value.unpositionedSums[key === 'two' ? 'three' : 'two'].enabled = false
}

const readDigits = (event: Event, allowDuplicates = false) => {
  const input = event.target as HTMLInputElement
  const digits = input.value.replace(/\D/g, '')
  const value = allowDuplicates ? digits : [...new Set(digits)].join('')
  if (input.value !== value) input.value = value
  return value
}

const scrollToNumberEnd = async (request: number) => {
  await nextTick()
  if (request === previewRequest) scrollToNumberRow(Math.max(0, numberRows.value.length - 1))
}

const preview = async (content: string, displayContent?: string) => {
  const request = ++previewRequest
  previewing.value = true
  try {
    // The preview API clamps the requested page to the last available page.
    const result = await previewRoomBetApi(props.credential, content, 2 ** 31 - 1)
    if (request !== previewRequest) return
    if (
      result.amountsInTenths === false ||
      (result.unitAmount != null && !isQuickPickAmount(Number(result.unitAmount)))
    ) {
      ElMessage.warning(QUICK_PICK_AMOUNT_MESSAGE)
      return
    }
    numberPages.set(result.page, result.selections)
    generated.value = { ...result, displayContent }
    await scrollToNumberEnd(request)
    if (request !== previewRequest) return
    return result
  } catch (reason: any) {
    if (request === previewRequest) ElMessage.error(reason?.message || '无法生成对应号码组')
  } finally {
    if (request === previewRequest) previewing.value = false
  }
}

const loadVisibleNumberPages = async (retry = false) => {
  const result = generated.value
  if (!result || localPreview.value || previewing.value) return
  const request = previewRequest
  const pages = visibleNumberPages.value.filter(
    (page) => !numberPages.has(page) && !pendingPages.has(page) && (retry || !failedPages.has(page))
  )
  await Promise.all(
    pages.map(async (page) => {
      pendingPages.add(page)
      failedPages.delete(page)
      try {
        const next = await previewRoomBetApi(props.credential, result.content, page)
        if (request === previewRequest) numberPages.set(next.page, next.selections)
      } catch {
        if (request === previewRequest) failedPages.add(page)
      } finally {
        if (request === previewRequest) pendingPages.delete(page)
      }
    })
  )
}

const showLocalNumbers = () => {
  const result = localPreview.value
  if (!result) return
  generated.value = {
    ...result,
    count: result.selections.length,
    page: 1,
    pageSize: Math.max(1, result.selections.length),
    total: 0,
    unitAmount: null
  }
  void scrollToNumberEnd(previewRequest)
}

const build = async () => {
  try {
    const expression = usesGroupAmounts.value
      ? ruleGroups.value
          .map((group) => buildQuickPickCommand(group.definition, group.form, Number(group.amount)))
          .join('\n')
      : buildQuickPickExpression(definition.value, form.value, true)
    clearResult()
    sourceMode.value = 'form'
    if (expression === definition.value.command) {
      localPreview.value = buildDefaultQuickPickPreview(definition.value)
      showLocalNumbers()
      return
    }
    const range = !usesGroupAmounts.value && /值(\d+)值(\d+)/.exec(expression)
    const selectedPositions = positions.value.filter((position) => form.value.positions[position])
    const tooManyPositions =
      !usesGroupAmounts.value &&
      definition.value.kind === 'fixed' &&
      form.value.prizeMode === 'filter' &&
      form.value.positionAction &&
      selectedPositions.length > definition.value.count
    const incompatibleFifthPositions =
      !usesGroupAmounts.value &&
      isFifth.value &&
      form.value.prizeMode === 'filter' &&
      form.value.positionAction &&
      selectedPositions.filter((position) => position !== '五').length > 1
    const shortRotation =
      !usesGroupAmounts.value &&
      isFifth.value &&
      form.value.prizeMode === 'filter' &&
      form.value.allTurn.length === 1
    if (
      tooManyPositions ||
      incompatibleFifthPositions ||
      shortRotation ||
      (range && Number(range[1]) > Number(range[2]))
    ) {
      localPreview.value = { content: expression, amountPrefix: `${expression}各`, selections: [] }
      showLocalNumbers()
      return
    }
    const content = usesGroupAmounts.value ? expression : quickPickFormPreviewInput(expression)
    await preview(content, content === expression ? undefined : expression)
  } catch (reason: any) {
    ElMessage.warning(reason?.message || '请完整填写生成条件')
  }
}

const buildFromText = async () => {
  const content = textSource.value.trim()
  if (!content) return ElMessage.warning('请输入要生成的下注文字')
  clearResult()
  sourceMode.value = 'text'
  textBackfilled.value = false
  ruleGroups.value = []
  selectedGroup.value = 0
  const result = await preview(content)
  if (!result) return
  amount.value =
    result.amountPrefix != null && result.unitAmount != null ? Number(result.unitAmount) : null

  const groups = restoreQuickPickText(content)
  if (!groups) {
    form.value = createQuickPickForm(definition.value)
    return
  }
  if (groups.length > 1) {
    ruleGroups.value = groups
    activateGroup(0)
  } else {
    activePlay.value = groups[0].definition.label
    form.value = groups[0].form
  }
  textBackfilled.value = true
}

const submitGenerated = () => {
  const result = generated.value
  if (!result?.content || noteCount.value === 0 || previewing.value) return
  if (result.amountPrefix == null) {
    emit('submit', result.content)
    return
  }
  const numericAmount = Number(amount.value || 0)
  if (!isQuickPickAmount(numericAmount)) {
    return ElMessage.warning(QUICK_PICK_AMOUNT_MESSAGE)
  }
  emit('submit', `${result.amountPrefix}${numericAmount}`)
}

watch(
  form,
  (next, previous) => {
    // A complete form replacement is a reset or backfill. Only edits to its fields invalidate the preview.
    if (
      next !== previous ||
      (sourceMode.value === 'text' && !textBackfilled.value && !previewing.value)
    )
      return
    sourceMode.value = 'form'
    textBackfilled.value = false
    clearResult()
  },
  { deep: true, flush: 'sync' }
)
watch(textSource, () => {
  if (sourceMode.value === 'text') clearResult()
})
watch([visibleNumberPages, previewing], () => void loadVisibleNumberPages())
watch(() => props.visible, clearResult)
</script>

<template>
  <div v-if="visible" class="quick-picker-mask" @click.self="emit('close')">
    <section class="quick-picker">
      <header>
        <strong>幸运五</strong>
        <span>{{ period }}期　可用余额:{{ Number(balance).toFixed(2) }}</span>
        <button type="button" aria-label="关闭" @click="emit('close')">×</button>
      </header>

      <div v-if="currentGroup" class="rule-row group-controls">
        <label>
          规则组
          <select
            :value="selectedGroup"
            @change="activateGroup(Number(($event.target as HTMLSelectElement).value))"
          >
            <option v-for="(group, index) in ruleGroups" :key="index" :value="index">
              第 {{ index + 1 }} 组 · {{ group.definition.label }}
            </option>
          </select>
        </label>
        <label>
          单注金额
          <input v-model.trim="currentGroup.amount" inputmode="decimal" @input="clearResult" />
        </label>
      </div>
      <div class="play-tabs">
        <button
          v-for="play in QUICK_PICK_DEFINITIONS"
          :key="play.label"
          type="button"
          :class="{ active: activePlay === play.label }"
          @click="switchPlay(play.label)"
        >
          {{ play.label }}
        </button>
        <span
          v-for="index in (3 - (QUICK_PICK_DEFINITIONS.length % 3)) % 3"
          :key="`empty-play-${index}`"
          class="play-tab-placeholder"
          aria-hidden="true"
        ></span>
      </div>

      <template v-if="!specialPrize">
        <template v-if="isFixed">
          <div class="rule-row split base-actions">
            <label>
              <b>定位置</b>
              <QuickPickChoice
                :model-value="form.positionAction"
                @update:model-value="setBaseChoice('positionAction', $event)"
              />
            </label>
            <label>
              <b>配数全转</b>
              <QuickPickChoice
                :model-value="form.rotationAction"
                @update:model-value="setBaseChoice('rotationAction', $event)"
              />
            </label>
          </div>

          <div v-if="form.positionAction" class="position-grid" :class="{ fifth: isFifth }">
            <label v-for="position in positions" :key="position" class="position-field">
              <span>{{ positionLabel(position) }}</span>
              <input
                :value="form.positions[position]"
                inputmode="numeric"
                maxlength="10"
                @input="form.positions[position] = readDigits($event)"
              />
            </label>
          </div>

          <div v-else-if="form.rotationAction" class="pool-grid">
            <template v-for="poolIndex in definition.count" :key="poolIndex">
              <input
                :value="form.pools[poolIndex - 1]"
                inputmode="numeric"
                maxlength="10"
                :aria-label="`第${poolIndex}组配数`"
                @input="form.pools[poolIndex - 1] = readDigits($event)"
              />
              <span v-if="poolIndex < definition.count"
                >配<span v-if="poolIndex < definition.count - 1">，</span></span
              >
            </template>
          </div>

          <div class="rule-row sum-title">
            <b>合　分</b>
            <QuickPickChoice v-model="form.sumAction" />
          </div>
          <div class="sum-rules">
            <div v-for="(rule, ruleIndex) in form.sumRules" :key="ruleIndex" class="sum-rule">
              <span>{{ ruleIndex + 1 }}.</span>
              <QuickPickChoice
                v-if="showSumRuleActions"
                :model-value="rule.action || form.sumAction || '取'"
                :aria-label="`第${ruleIndex + 1}组合分取除`"
                @update:model-value="rule.action = $event || undefined"
              />
              <template v-for="(position, positionIndex) in positions" :key="position">
                <span v-if="isFifth && positionIndex < 4 && positionIndex !== ruleIndex">X</span>
                <input
                  v-else
                  type="checkbox"
                  :checked="rule.positions.includes(position)"
                  :aria-label="`第${ruleIndex + 1}组合${position}位`"
                  @change="togglePosition(rule.positions, position)"
                />
              </template>
              <input
                :value="rule.digits"
                class="sum-value"
                inputmode="numeric"
                maxlength="10"
                :aria-label="`第${ruleIndex + 1}组合数`"
                @input="rule.digits = readDigits($event)"
              />
            </div>
          </div>
        </template>

        <template v-else>
          <div class="rule-row current-action">
            <b>配数</b>
            <QuickPickChoice
              :model-value="form.rotationAction"
              @update:model-value="setBaseChoice('rotationAction', $event)"
            />
          </div>
          <div class="pool-grid">
            <template v-for="poolIndex in definition.count" :key="poolIndex">
              <input
                :value="form.pools[poolIndex - 1]"
                inputmode="numeric"
                maxlength="10"
                @input="form.pools[poolIndex - 1] = readDigits($event)"
              />
              <span v-if="poolIndex < definition.count"
                >配<span v-if="poolIndex < definition.count - 1">，</span></span
              >
            </template>
          </div>
        </template>

        <div class="rule-row unpositioned-sum">
          <b>不定位合分</b>
          <div v-for="sum in unpositionedSums" :key="sum.key" class="unpositioned-sum-field">
            <label
              ><input
                :checked="form.unpositionedSums[sum.key].enabled"
                type="checkbox"
                @change="selectUnpositionedSum(sum.key, $event)"
              />{{ sum.label }}</label
            >
            <input
              :value="form.unpositionedSums[sum.key].digits"
              inputmode="numeric"
              maxlength="10"
              :aria-label="`${sum.label}合数`"
              @input="form.unpositionedSums[sum.key].digits = readDigits($event)"
            />
          </div>
        </div>

        <div v-if="activePlay === '四字定'" class="rule-row range-row">
          <b>值 范 围</b>
          <span>从</span>
          <input
            :value="form.rangeMin"
            inputmode="numeric"
            maxlength="10"
            @input="form.rangeMin = readDigits($event, true)"
          />
          <span>值 至</span>
          <input
            :value="form.rangeMax"
            inputmode="numeric"
            maxlength="10"
            @input="form.rangeMax = readDigits($event, true)"
          />
          <span>值</span>
        </div>

        <div v-if="isFixed" class="rule-row fixed-tools">
          <label>
            <b>全转</b>
            <input
              :value="form.allTurn"
              inputmode="numeric"
              @input="form.allTurn = readDigits($event, true)"
            />
          </label>
          <label>
            <b>上奖</b>
            <input
              :value="form.prize"
              inputmode="numeric"
              maxlength="10"
              :disabled="prizeDisabled"
              @input="form.prize = readDigits($event, true)"
            />
          </label>
          <label>
            <b>排除</b>
            <input
              :value="form.exclude"
              inputmode="numeric"
              maxlength="10"
              @input="form.exclude = readDigits($event)"
            />
          </label>
          <label v-if="activePlay !== '四字定'" class="multiplier-label">
            <b>乘号位置</b>
            <span v-for="position in positions" :key="position" class="position-choice">
              <input
                type="checkbox"
                :checked="form.multiplierPositions.includes(position)"
                disabled
                :aria-label="`乘号${position}位`"
              />
            </span>
          </label>
          <label v-else-if="form.rotationAction" class="multiplier-label">
            <b>固定位置</b>
            <span v-for="position in positions" :key="position" class="position-choice">
              <input type="checkbox" disabled :aria-label="`固定${position}位`" />
            </span>
          </label>
        </div>

        <div class="rule-row include-row">
          <QuickPickChoice v-model="form.includeAction" />
          <b>{{ definition.label }}含</b>
          <input
            :value="form.include"
            inputmode="numeric"
            maxlength="10"
            @input="form.include = readDigits($event)"
          />
          <label>
            <b>{{ definition.label }}复式</b>
            <input
              :value="form.complex"
              inputmode="numeric"
              maxlength="10"
              @input="form.complex = readDigits($event)"
            />
          </label>
        </div>

        <div class="rule-row shape-row">
          <label v-for="option in repeats" :key="option">
            <QuickPickChoice v-model="form.repeats[option]" />
            <b>（{{ option }}）</b>
          </label>
        </div>

        <div class="rule-row shape-row">
          <label v-for="option in brothers" :key="option">
            <QuickPickChoice v-model="form.brothers[option]" />
            <b>（{{ option }}）</b>
          </label>
        </div>

        <div class="rule-row opposite-row">
          <QuickPickChoice v-model="form.oppositeAction" />
          <b>（对数）</b>
          <input
            v-for="(_, index) in form.opposites"
            :key="index"
            :value="form.opposites[index]"
            inputmode="numeric"
            :maxlength="QUICK_PICK_OPPOSITE_LIMIT"
            :aria-label="`第${index + 1}组对数`"
            @input="form.opposites[index] = readDigits($event, true)"
          />
        </div>

        <div v-for="pair in attributePairs" :key="pair[0]" class="rule-row attribute-row">
          <label v-for="attribute in pair" :key="attribute">
            <QuickPickChoice v-model="form.attributes[attribute].action" />
            <b>（{{ attribute }}）</b>
            <span v-for="position in positions" :key="position" class="position-choice">
              <input
                type="checkbox"
                :checked="form.attributes[attribute].positions.includes(position)"
                :aria-label="`${attribute}${position}位`"
                @change="togglePosition(form.attributes[attribute].positions, position)"
              />
            </span>
          </label>
        </div>
        <p v-if="inactiveAttributeHint" class="attribute-hint" role="status">
          未参与生成：{{ inactiveAttributeHint }}
        </p>
        <label v-if="showAttributeCombination" class="rule-row">
          <input v-model="form.combineAttributes" type="checkbox" />属性按组合匹配
        </label>
      </template>
      <div v-else class="rule-row fixed-tools">
        <label>
          <b>上奖</b>
          <select v-model="form.prizeMode" aria-label="上奖方式">
            <option value="filter">普通上奖</option>
            <option value="template">单数字上奖</option>
            <option value="groups">指定组数</option>
          </select>
        </label>
        <label>
          号码
          <input
            :value="form.prize"
            inputmode="numeric"
            :maxlength="form.prizeMode === 'template' ? 1 : 10"
            @input="form.prize = readDigits($event, true)"
          />
        </label>
        <label v-if="form.prizeMode === 'groups'">
          组数
          <input
            :value="form.prizeGroups"
            inputmode="numeric"
            @input="form.prizeGroups = readDigits($event, true)"
          />
        </label>
      </div>
      <textarea v-model="textSource" rows="2" placeholder="输入要生成的文字"></textarea>
      <div class="actions">
        <button type="button" :disabled="previewing" @click="build">生成</button>
        <button type="button" @click="reset">复位</button>
        <button type="button" :disabled="previewing" @click="buildFromText">根据文字生成</button>
      </div>

      <p v-if="generated" class="generated-expression">
        生成的文字为：{{ generated.displayContent ?? generated.content }}
      </p>
      <p
        v-if="generated && sourceMode === 'text' && !textBackfilled"
        class="backfill-status"
        role="status"
      >
        已按原文生成号码，当前表单无法完整回填。
      </p>

      <label class="box-title">生成号码框</label>
      <div
        v-bind="numberContainer"
        :style="numberGridStyle"
        class="number-grid"
        role="region"
        :tabindex="noteCount ? 0 : undefined"
        aria-label="生成号码框"
      >
        <div v-if="noteCount" v-bind="numberWrapper">
          <div v-for="row in visibleNumberRows" :key="row.start" class="number-row">
            <span v-for="(number, index) in row.cells" :key="index">
              <span
                v-if="
                  number &&
                  (number.endsWith('现') || (showFourCurrentSuffix && /^\d{4}$/.test(number)))
                "
              >
                {{ number.replace(/现$/, '') }}<br />现
              </span>
              <template v-else>{{ number ?? '…' }}</template>
            </span>
          </div>
        </div>
        <div v-else class="number-empty" role="status">
          {{ previewing ? '正在生成…' : generated ? '没有这样的号码' : '' }}
        </div>
      </div>
      <p v-if="hasVisiblePageError" class="number-load-error" role="status">
        部分号码加载失败。<button type="button" @click="loadVisibleNumberPages(true)">重试</button>
      </p>

      <label class="box-title">发送框</label>
      <div class="send-box">
        <div class="amount-cell">
          <span v-if="usesGroupAmounts">按各组金额</span>
          <span v-else-if="amountsFixed">按指令金额</span>
          <label v-else>
            金额 <input v-model.number="amount" type="number" min="0.1" step="0.1" />
          </label>
          <button type="button" :disabled="previewing || !noteCount" @click="submitGenerated"
            >下注</button
          >
        </div>
        <div class="summary-cell">
          <span>笔数: {{ noteCount }}</span>
          <span>金额：{{ total }}元</span>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.quick-picker-mask {
  position: fixed;
  z-index: 50;
  display: flex;
  overflow: auto;
  background: #fff;
  align-items: flex-start;
  justify-content: center;
  inset: 0;
}

.quick-picker {
  width: 100%;
  min-height: 100dvh;
  font-family: Arial, 'Microsoft YaHei', sans-serif;
  font-size: 14px;
  color: #111;
  background: #fff;
  border: 0;
  box-sizing: border-box;
  color-scheme: light;
}

.quick-picker input,
.quick-picker textarea {
  color: #111 !important;
  background: #fff !important;
  border: 1px solid #888;
  border-radius: 0;
  box-sizing: border-box;
  -webkit-text-fill-color: #111 !important;
}

.quick-picker input::placeholder,
.quick-picker textarea::placeholder {
  color: #777 !important;
  opacity: 1;
  -webkit-text-fill-color: #777 !important;
}

.quick-picker input:not([type='checkbox'], [type='radio']) {
  height: 20px;
  min-width: 0;
}

.quick-picker input[type='checkbox'] {
  width: 14px;
  height: 14px;
  margin: 0;
  accent-color: #168eea;
}

.quick-picker input[type='radio'] {
  width: 14px;
  height: 14px;
  margin: 0;
  accent-color: #168eea;
}

.quick-picker header {
  position: relative;
  height: 50px;
  padding: 5px 34px 0;
  color: #fff;
  text-align: center;
  background: #ff5426;
}

.quick-picker header strong {
  display: block;
  font-size: 20px;
  line-height: 22px;
  color: #fff500;
}

.quick-picker header span {
  display: block;
  font-weight: 700;
  line-height: 18px;
}

.quick-picker header button {
  position: absolute;
  top: 8px;
  right: 20px;
  width: 20px;
  height: 20px;
  padding: 0;
  font-size: 17px;
  line-height: 14px;
  color: #ffcf31;
  background: transparent;
  border: 1px solid #ffcf31;
  border-radius: 50%;
}

.group-controls {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.group-controls input {
  width: 64px;
}

.play-tabs {
  display: grid;
  margin: 38px 5px 0;
  border-top: 1px solid #f6d3bc;
  border-left: 1px solid #f6d3bc;
  grid-template-columns: repeat(3, 1fr);
}

.play-tabs button,
.play-tab-placeholder {
  height: 40px;
  border: 0;
  border-right: 1px solid #f6d3bc;
  border-bottom: 1px solid #f6d3bc;
  box-sizing: border-box;
}

.play-tabs button {
  padding: 0;
  font-size: 14px;
  color: #111;
  background: #f5f5f5;
  outline: 0;
}

.play-tabs button.active {
  font-weight: 700;
  color: #fff;
  background: #ff9200;
}

.rule-row,
.position-grid,
.pool-grid,
.sum-rules {
  margin-right: 6px;
  margin-left: 6px;
  border-right: 1px solid #f6d3bc;
  border-bottom: 1px solid #f6d3bc;
  border-left: 1px solid #f6d3bc;
}

.rule-row {
  display: flex;
  min-height: 44px;
  padding: 7px 8px;
  box-sizing: border-box;
  align-items: center;
  gap: 5px;
  flex-wrap: wrap;
}

.rule-row b {
  font-size: 16px;
  color: #b8003a;
}

.rule-row label,
.base-actions label,
.attribute-row label {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.split {
  display: grid;
  grid-template-columns: 1fr 1fr;
  padding: 0;
}

.split > label {
  min-height: 45px;
  justify-content: center;
}

.split > label + label {
  border-left: 1px solid #f6d3bc;
}

.position-grid {
  display: grid;
  min-height: 70px;
  grid-template-columns: repeat(2, 114px);
  place-content: center;
}

.position-field {
  display: grid;
  height: 35px;
  grid-template-columns: 24px 90px;
  align-items: center;
}

.position-field input {
  width: 90px;
}

.position-grid.fifth {
  min-height: 105px;
  grid-template-columns: repeat(2, 50%);
}

.position-grid.fifth .position-field {
  justify-self: center;
}

.current-action {
  justify-content: center;
}

.pool-grid {
  display: flex;
  min-height: 68px;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 8px 14px;
  flex-wrap: wrap;
}

.pool-grid input {
  width: 88px;
}

.sum-title {
  min-height: 44px;
  justify-content: center;
}

.sum-rules {
  padding: 0;
}

.sum-rule {
  display: flex;
  height: 33px;
  align-items: center;
  justify-content: center;
  gap: 3px;
}

.sum-rule > span:first-child {
  width: 23px;
  text-align: right;
}

.sum-rule .sum-value {
  width: 96px;
  margin-left: 6px;
}

.unpositioned-sum input:not([type='checkbox'], [type='radio']) {
  width: 66px;
}

.unpositioned-sum-field {
  display: flex;
  align-items: center;
  gap: 4px;
}

.range-row input {
  width: 29px;
}

.fixed-tools {
  display: flex;
  align-items: center;
  gap: 7px 14px;
  flex-wrap: wrap;
}

.fixed-tools label {
  min-width: 0;
  white-space: nowrap;
}

.fixed-tools label input:not([type='checkbox']) {
  width: 78px;
}

.fixed-tools input:disabled:not([type='checkbox']) {
  color: #737373 !important;
  background: #f5f5f5 !important;
  border-color: #cfcfcf;
  -webkit-text-fill-color: #737373 !important;
}

.position-choice {
  display: inline-flex;
  margin-left: 2px;
}

.include-row input {
  width: 88px;
}

.shape-row {
  min-height: 47px;
}

.shape-row label {
  white-space: nowrap;
}

.opposite-row input {
  width: 61px;
}

.attribute-row {
  display: flex;
  gap: 7px 20px;
  flex-wrap: wrap;
}

.attribute-row label {
  gap: 1px;
  min-width: 0;
  white-space: nowrap;
}

.attribute-row .position-choice {
  margin-left: 0;
}

.attribute-row .position-choice input {
  width: 12px;
  height: 12px;
}

.attribute-hint {
  margin: 6px 3px;
  color: #715133;
  font-size: 12px;
  line-height: 1.5;
}

.quick-picker > textarea {
  display: block;
  width: min(440px, calc(100% - 16px));
  min-height: 48px;
  padding: 3px;
  margin: 8px auto 2px;
  resize: vertical;
}

.actions {
  display: flex;
  min-height: 47px;
  align-items: center;
  justify-content: center;
  gap: 5px;
}

.actions button,
.send-box button {
  padding: 6px 10px;
  font-weight: 700;
  color: #fff;
  background: #079fe5;
  border: 0;
  border-radius: 5px;
}

.actions button:disabled,
.send-box button:disabled {
  opacity: 0.55;
}

.generated-expression {
  margin: -2px 8px 8px;
  font-size: 16px;
  color: #ff3b30;
  text-align: center;
  overflow-wrap: anywhere;
}

.backfill-status {
  margin: 0 8px 8px;
  color: #555;
  text-align: center;
}

.box-title {
  display: block;
  min-height: 29px;
  padding: 5px 7px;
  margin-right: 6px;
  margin-left: 6px;
  font-size: 16px;
  background: #ddf4ff;
  border-right: 1px solid #f6d3bc;
  border-left: 1px solid #f6d3bc;
  box-sizing: border-box;
}

.number-grid {
  --number-grid-line: #303030;

  height: var(--number-grid-height);
  min-height: 100px;
  margin: 0 6px 8px;
  overflow-anchor: none;
  overflow-y: auto;
  border: 1px solid #f6d3bc;
  border-top: 0;
  box-sizing: content-box;
}

.number-row {
  display: grid;
  height: var(--number-row-height);
  grid-template-columns: repeat(var(--number-cols), minmax(0, 1fr));
}

.number-row > span {
  display: grid;
  min-width: 0;
  font-size: clamp(11px, 4vw, 16px);
  line-height: 1.25;
  font-variant-numeric: tabular-nums;
  text-align: center;
  white-space: nowrap;
  place-items: center;
  border-right: 1px solid var(--number-grid-line);
  border-bottom: 1px solid var(--number-grid-line);
}

.number-row:first-child > span {
  border-top: 1px solid var(--number-grid-line);
}

.number-row > span:first-child {
  border-left: 1px solid var(--number-grid-line);
}

.number-empty {
  height: 100%;
  padding: 8px;
  box-sizing: border-box;
  text-align: center;
}

.number-load-error {
  margin: 0 6px 8px;
}

.send-box {
  display: grid;
  min-height: 91px;
  margin: 0 6px 220px;
  border: 1px solid #f6d3bc;
  grid-template-columns: 55% 45%;
}

.amount-cell,
.summary-cell {
  display: flex;
  box-sizing: border-box;
}

.amount-cell {
  align-items: center;
  gap: 4px;
  padding: 8px;
  border-right: 1px solid #f6d3bc;
}

.amount-cell label {
  display: flex;
  align-items: center;
  gap: 3px;
  font-size: 16px;
}

.amount-cell input {
  width: 60px;
  height: 29px !important;
}

.summary-cell {
  flex-direction: column;
}

.summary-cell span {
  display: flex;
  min-height: 45px;
  padding: 7px;
  box-sizing: border-box;
  align-items: center;
}

.summary-cell span + span {
  border-top: 1px solid #f6d3bc;
}

@media (width <= 374px) {
  .pool-grid input {
    width: 76px;
  }

  .rule-row,
  .quick-picker {
    font-size: 13px;
  }

  .rule-row b {
    font-size: 15px;
  }
}
</style>
