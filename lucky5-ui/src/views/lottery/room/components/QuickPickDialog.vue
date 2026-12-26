<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { previewRoomBetApi, type RoomCredential } from '@/api/lottery/room'
import QuickPickChoice from './QuickPickChoice.vue'
import {
  buildQuickPickExpression,
  createQuickPickForm,
  hasQuickPickMultiplierBase,
  QUICK_PICK_DEFINITIONS,
  quickPickBrotherOptions,
  quickPickPositions,
  quickPickRepeatOptions,
  type QuickPickChoice as Choice,
  type QuickPickPosition,
  type QuickPickUnpositionedSum
} from './quickPick'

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
const form = reactive(createQuickPickForm(definition.value))
const amount = ref<number | null>(null)
const textSource = ref('')
const generated = ref<Awaited<ReturnType<typeof previewRoomBetApi>> | null>(null)
const previewing = ref(false)
const sourceMode = ref<'form' | 'text'>('form')
const numberGrid = ref<HTMLElement | null>(null)
let previewRequest = 0

const positions = computed(() => quickPickPositions(definition.value))
const isFifth = computed(() => definition.value.kind === 'fifth')
const canChooseMultiplier = computed(() => hasQuickPickMultiplierBase(definition.value, form))
const multiplierLimit = computed(() => definition.value.positionCount - definition.value.count)
const repeats = computed(() => quickPickRepeatOptions(definition.value))
const brothers = computed(() => quickPickBrotherOptions(definition.value))
const attributePairs = [
  ['单', '双'],
  ['大', '小']
] as const
const isFixed = computed(() => definition.value.kind !== 'current')
const showThreeSum = computed(() => definition.value.count >= 3)
const positionLabel = (position: QuickPickPosition) =>
  ({ 千: '仟', 百: '佰', 十: '拾', 个: '个', 五: '五' })[position]
const noteCount = computed(() => generated.value?.count ?? 0)
const pageCount = computed(() =>
  generated.value ? Math.ceil(noteCount.value / generated.value.pageSize) : 0
)
const amountsFixed = computed(() => !!generated.value && generated.value.amountPrefix == null)
const total = computed(() => {
  if (amountsFixed.value) return generated.value?.total ?? 0
  return Number((noteCount.value * Math.max(0, Number(amount.value || 0))).toFixed(2))
})
const prizeDisabled = computed(
  () =>
    Boolean(form.positionAction) &&
    positions.value.filter((position) => /\d/.test(form.positions[position])).length >=
      definition.value.count
)

const clearResult = () => {
  previewRequest += 1
  generated.value = null
  previewing.value = false
}

const reset = () => {
  Object.assign(form, createQuickPickForm(definition.value))
  amount.value = null
  sourceMode.value = 'form'
  clearResult()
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
  reset()
}

const setBaseChoice = (field: 'positionAction' | 'rotationAction', value: Choice) => {
  form[field] = value
  if (!value) return
  if (field === 'positionAction') form.rotationAction = ''
  else form.positionAction = ''
}

const toggleUnpositionedSumType = (value: Exclude<QuickPickUnpositionedSum, ''>) => {
  form.unpositionedSumType = form.unpositionedSumType === value ? '' : value
}

const togglePosition = (items: QuickPickPosition[], position: QuickPickPosition) => {
  const index = items.indexOf(position)
  if (index >= 0) items.splice(index, 1)
  else items.push(position)
}

const readDigits = (event: Event, allowDuplicates = false) => {
  const input = event.target as HTMLInputElement
  const digits = input.value.replace(/\D/g, '')
  const value = allowDuplicates ? digits : [...new Set(digits)].join('')
  if (input.value !== value) input.value = value
  return value
}

const preview = async (content: string, page = 1) => {
  const request = ++previewRequest
  previewing.value = true
  try {
    const result = await previewRoomBetApi(props.credential, content, page)
    if (request !== previewRequest) return
    generated.value = result
    if (numberGrid.value) numberGrid.value.scrollTop = 0
    return result
  } catch (reason: any) {
    if (request === previewRequest) ElMessage.error(reason?.message || '无法生成对应号码组')
  } finally {
    if (request === previewRequest) previewing.value = false
  }
}

const build = async () => {
  try {
    const expression = buildQuickPickExpression(definition.value, form)
    clearResult()
    sourceMode.value = 'form'
    await preview(expression)
  } catch (reason: any) {
    ElMessage.warning(reason?.message || '请完整填写生成条件')
  }
}

const buildFromText = async () => {
  const content = textSource.value.trim()
  if (!content) return ElMessage.warning('请输入要生成的下注文字')
  clearResult()
  sourceMode.value = 'text'
  const result = await preview(content)
  if (result && result.amountPrefix == null) amount.value = null
  else if (result?.unitAmount != null) amount.value = Number(result.unitAmount)
}

const changePage = (page: number) => {
  if (!generated.value || previewing.value || page < 1 || page > pageCount.value) return
  void preview(generated.value.content, page)
}

const submitGenerated = () => {
  const result = generated.value
  if (!result?.content || noteCount.value === 0 || previewing.value) return
  if (result.amountPrefix == null) {
    emit('submit', result.content)
    return
  }
  const numericAmount = Number(amount.value || 0)
  if (!Number.isFinite(numericAmount) || numericAmount <= 0) {
    return ElMessage.warning('请输入正确金额')
  }
  emit('submit', `${result.amountPrefix}${numericAmount}`)
}

watch(form, () => {
  if (sourceMode.value === 'form') clearResult()
})
watch(canChooseMultiplier, (canChoose) => {
  if (!canChoose) form.multiplierPositions = []
})
watch(textSource, () => {
  if (sourceMode.value === 'text') clearResult()
})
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
        <label
          ><input
            type="checkbox"
            :checked="form.unpositionedSumType === 'two'"
            @change="toggleUnpositionedSumType('two')"
          />两数合</label
        >
        <label v-if="showThreeSum"
          ><input
            type="checkbox"
            :checked="form.unpositionedSumType === 'three'"
            @change="toggleUnpositionedSumType('three')"
          />三数合</label
        >
        <input
          :value="form.unpositionedSum"
          inputmode="numeric"
          maxlength="10"
          aria-label="不定位合分"
          @input="form.unpositionedSum = readDigits($event)"
        />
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
            maxlength="10"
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
              :disabled="
                position === '五' ||
                !canChooseMultiplier ||
                (!form.multiplierPositions.includes(position) &&
                  form.multiplierPositions.length >= multiplierLimit)
              "
              :aria-label="`乘号${position}位`"
              @change="togglePosition(form.multiplierPositions, position)"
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
          maxlength="2"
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

      <textarea v-model="textSource" rows="2" placeholder="输入要生成的文字"></textarea>
      <div class="actions">
        <button type="button" :disabled="previewing" @click="build">生成</button>
        <button type="button" @click="reset">复位</button>
        <button type="button" :disabled="previewing" @click="buildFromText">根据文字生成</button>
      </div>

      <p v-if="generated" class="generated-expression"> 生成的文字为：{{ generated.content }} </p>

      <label class="box-title">生成号码框</label>
      <div ref="numberGrid" class="number-grid">
        <span v-for="(number, index) in generated?.selections" :key="`${number}-${index}`">
          {{ number }}
        </span>
        <div v-if="!generated?.selections.length" class="number-empty" role="status">
          {{ previewing ? '正在生成…' : generated ? '没有这样的号码' : '' }}
        </div>
      </div>
      <nav v-if="generated && pageCount > 1" class="number-pagination" aria-label="号码预览分页">
        <button
          type="button"
          :disabled="previewing || generated.page <= 1"
          @click="changePage(generated.page - 1)"
        >
          上一页
        </button>
        <span aria-live="polite">{{ generated.page }} / {{ pageCount }} 页</span>
        <button
          type="button"
          :disabled="previewing || generated.page >= pageCount"
          @click="changePage(generated.page + 1)"
        >
          下一页
        </button>
      </nav>

      <label class="box-title">发送框</label>
      <div class="send-box">
        <div class="amount-cell">
          <span v-if="amountsFixed">按指令金额</span>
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
  width: 88px;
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
  display: grid;
  height: 100px;
  min-height: 100px;
  margin: 0 6px 8px;
  overflow-y: auto;
  border-top: 1px solid #f6d3bc;
  border-left: 1px solid #f6d3bc;
  grid-template-columns: repeat(3, 1fr);
  align-content: start;
}

.number-grid > span {
  min-width: 0;
  padding: 5px 3px;
  text-align: center;
  border-right: 1px solid #f6d3bc;
  border-bottom: 1px solid #f6d3bc;
  overflow-wrap: anywhere;
}

.number-empty {
  min-height: 98px;
  border-right: 1px solid #f6d3bc;
  border-bottom: 1px solid #f6d3bc;
  grid-column: 1 / -1;
  padding: 8px;
  text-align: center;
}

.number-pagination {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  margin: 0 6px 8px;
  font-size: 13px;
}

.number-pagination button {
  min-height: 30px;
  padding: 2px 8px;
  border: 1px solid #d6e0eb;
  border-radius: 4px;
  color: #175b90;
  background: #fff;
}

.number-pagination button:disabled {
  opacity: 0.5;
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
