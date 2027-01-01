<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type { RoomDraw } from '@/api/lottery/room'

const props = defineProps<{
  visible: boolean
  draw: RoomDraw | null
  resultPeriod: string
  currentPeriod: string
  remainingSeconds: number
  autoPopup: boolean
  drawSoundEnabled: boolean
  drawPushEnabled: boolean
  drawPushDisabled: boolean
  drawPushNotice: string
}>()

const emit = defineEmits<{
  close: []
  refresh: []
  'update:autoPopup': [value: boolean]
  'update:drawSoundEnabled': [value: boolean]
  'update:drawPushEnabled': [value: boolean]
}>()

const canvasRef = ref<HTMLCanvasElement>()
const hasResult = computed(() => (props.draw?.numbers || []).length === 5)
const displayNumbers = computed(() =>
  hasResult.value ? props.draw!.numbers : ['', '', '', '', '']
)
const sizeLabels = computed(() =>
  displayNumbers.value.map((number) =>
    number === '' ? '' : Number(number) >= 5 ? '大' : '小'
  )
)
const parityLabels = computed(() =>
  displayNumbers.value.map((number) =>
    number === '' ? '' : Number(number) % 2 === 0 ? '双' : '单'
  )
)
const resultSum = computed(() =>
  hasResult.value
    ? displayNumbers.value.reduce((sum, number) => sum + Number(number), 0)
    : ''
)
let drawing = false
let context: CanvasRenderingContext2D | null = null
let lastPoint: { x: number; y: number } | null = null

const pointFromEvent = (event: PointerEvent) => {
  const canvas = canvasRef.value
  if (!canvas) return null
  const rect = canvas.getBoundingClientRect()
  return {
    x: event.clientX - rect.left,
    y: event.clientY - rect.top
  }
}

const resetCover = async () => {
  await nextTick()
  const canvas = canvasRef.value
  if (!canvas) return
  const rect = canvas.getBoundingClientRect()
  const ratio = window.devicePixelRatio || 1
  canvas.width = Math.max(1, Math.round(rect.width * ratio))
  canvas.height = Math.max(1, Math.round(rect.height * ratio))
  context = canvas.getContext('2d')
  if (!context) return
  context.setTransform(ratio, 0, 0, ratio, 0, 0)
  context.globalCompositeOperation = 'source-over'
  context.fillStyle = '#c4c6c8'
  context.fillRect(0, 0, rect.width, rect.height)
  context.fillStyle = '#f3f3f3'
  context.font = '700 28px "Microsoft YaHei", Arial, sans-serif'
  context.textAlign = 'center'
  context.textBaseline = 'middle'
  context.fillText('刮开涂层，祝您好运', rect.width / 2, rect.height / 2)
  context.globalCompositeOperation = 'destination-out'
  context.lineCap = 'round'
  context.lineJoin = 'round'
  context.lineWidth = 30
}

const startScratch = (event: PointerEvent) => {
  if (!context || !canvasRef.value) return
  drawing = true
  lastPoint = pointFromEvent(event)
  canvasRef.value.setPointerCapture(event.pointerId)
}

const scratch = (event: PointerEvent) => {
  if (!drawing || !context || !lastPoint) return
  const point = pointFromEvent(event)
  if (!point) return
  context.beginPath()
  context.moveTo(lastPoint.x, lastPoint.y)
  context.lineTo(point.x, point.y)
  context.stroke()
  lastPoint = point
}

const stopScratch = () => {
  drawing = false
  lastPoint = null
}

const refresh = () => {
  emit('refresh')
  void resetCover()
}

const requestDrawPush = (event: Event) => {
  const input = event.target as HTMLInputElement
  const enabled = input.checked
  input.checked = props.drawPushEnabled
  emit('update:drawPushEnabled', enabled)
}

watch(
  () => props.visible,
  (visible, previousVisible) => {
    if (visible && !previousVisible) {
      void resetCover()
    }
  }
)
</script>

<template>
  <div v-if="visible && resultPeriod" class="scratch-mask" @click.self="emit('close')">
    <section class="scratch-dialog" role="dialog" aria-modal="true" aria-label="刮刮卡">
      <h2>第 {{ resultPeriod }} 期</h2>

      <div class="scratch-stage" :class="{ 'is-empty': !hasResult }">
        <div class="scratch-result-grid">
          <div
            v-for="(number, index) in displayNumbers"
            :key="`${number}-${index}`"
            class="scratch-result-column"
          >
            <span class="scratch-attribute scratch-attribute--parity">
              {{ parityLabels[index] }}
            </span>
            <span class="scratch-number">{{ number }}</span>
            <span
              class="scratch-attribute scratch-attribute--size"
              :class="sizeLabels[index] === '大' ? 'is-big' : 'is-small'"
            >
              {{ sizeLabels[index] }}
            </span>
          </div>
        </div>
        <div class="scratch-sum">和值 <strong>{{ resultSum }}</strong></div>
        <canvas
          ref="canvasRef"
          aria-label="刮奖覆盖层"
          @pointerdown="startScratch"
          @pointermove="scratch"
          @pointerup="stopScratch"
          @pointercancel="stopScratch"
          @pointerleave="stopScratch"
        ></canvas>
      </div>

      <h3>当前 {{ currentPeriod || '等待开盘' }} 期</h3>
      <p class="scratch-countdown">
        {{ `距离开奖 ${remainingSeconds}秒` }}
      </p>

      <button class="scratch-refresh" type="button" @click="refresh">刷新</button>
      <button class="scratch-close" type="button" @click="emit('close')">关闭</button>
      <div class="scratch-options">
        <label>
          <span>自动弹出</span>
          <input
            type="checkbox"
            :checked="autoPopup"
            @change="emit('update:autoPopup', ($event.target as HTMLInputElement).checked)"
          />
        </label>
        <label>
          <span>开奖提示音</span>
          <input
            type="checkbox"
            :checked="drawSoundEnabled"
            @change="emit('update:drawSoundEnabled', ($event.target as HTMLInputElement).checked)"
          />
        </label>
      </div>
      <div class="scratch-options scratch-push">
        <label>
          <span>后台开奖通知</span>
          <input
            type="checkbox"
            :checked="drawPushEnabled"
            :disabled="drawPushDisabled"
            @change="requestDrawPush"
          />
        </label>
        <span v-if="drawPushNotice" class="scratch-push-notice" role="status">{{ drawPushNotice }}</span>
      </div>
    </section>
  </div>
</template>

<style scoped>
.scratch-mask {
  position: fixed;
  z-index: 40;
  display: grid;
  padding: 24px;
  background: rgb(0 0 0 / 48%);
  place-items: center;
  inset: 0;
}

.scratch-dialog {
  width: min(340px, 100%);
  height: 600px;
  padding: 20px;
  color: #b44c8d;
  text-align: center;
  background: #f7e6f2;
  border: 0;
  border-radius: 10px;
  box-shadow: none;
  box-sizing: border-box;
}

.scratch-dialog h2,
.scratch-dialog h3 {
  margin: 5px 0 15px;
  font-size: 14px;
  letter-spacing: 0;
}

.scratch-stage {
  position: relative;
  width: 100%;
  height: 190px;
  max-width: 300px;
  margin: 20px auto;
  overflow: hidden;
  background: #fff;
  border-radius: 22px;
  aspect-ratio: auto;
}

.scratch-result-grid {
  position: absolute;
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 5px;
  inset: 18px 10px 34px;
}

.scratch-result-column {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: space-between;
}

.scratch-attribute,
.scratch-number {
  display: grid;
  font-weight: 700;
  color: #fff;
  border-radius: 50%;
  aspect-ratio: 1;
  place-items: center;
}

.scratch-attribute {
  width: 34px;
  font-size: 14px;
}

.scratch-attribute--size.is-big {
  background: #f18c99;
}

.scratch-attribute--size.is-small {
  background: #65abe3;
}

.scratch-number {
  width: 46px;
  font-size: 16px;
  background: #ca6f5d;
}

.scratch-attribute--parity {
  background: #ed8b55;
}

.scratch-sum {
  position: absolute;
  right: 18px;
  bottom: 3px;
  font-size: 14px;
  font-weight: 700;
  color: #75275d;
}

.scratch-sum strong {
  margin-left: 4px;
  font-size: 20px;
}

.scratch-stage canvas {
  position: absolute;
  width: 100%;
  height: 100%;
  cursor: crosshair;
  touch-action: none;
  inset: 0;
}

.scratch-countdown {
  min-height: 21px;
  margin: 5px 0 20px;
  font-size: 14px;
  font-weight: 400;
}

.scratch-refresh,
.scratch-close {
  display: block;
  width: 100%;
  height: 40px;
  margin-top: 20px;
  font-size: 16px;
  color: #fff;
  cursor: pointer;
  border: 0;
  border-radius: 5px;
}

.scratch-refresh {
  background: #c8ce5f;
}

.scratch-close {
  background: #cd635a;
}

.scratch-options {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 16px;
  justify-content: center;
  margin-top: 20px;
  font-size: 14px;
  color: #333;
}

.scratch-options label {
  display: inline-flex;
  gap: 4px;
  align-items: center;
}

.scratch-options input {
  width: 20px;
  height: 20px;
  margin: 0;
}

.scratch-push {
  margin-top: 12px;
}

.scratch-push-notice {
  flex-basis: 100%;
  font-size: 12px;
}

@media (width <= 420px) {
  .scratch-mask {
    padding: 18px;
  }

  .scratch-dialog {
    padding: 26px 18px 22px;
  }

  .scratch-result-grid {
    gap: 3px;
  }
}
</style>
