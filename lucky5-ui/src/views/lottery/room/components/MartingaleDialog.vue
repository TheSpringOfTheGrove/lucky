<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  controlRoomMartingaleApi,
  deleteRoomMartingaleApi,
  getRoomMartingalesApi,
  previewRoomMartingaleApi,
  saveRoomMartingaleApi,
  type RoomCredential,
  type RoomMartingalePlan
} from '@/api/lottery/room'

const props = defineProps<{
  visible: boolean
  credential: RoomCredential
  initialContent: string
}>()

const emit = defineEmits<{ close: [] }>()
const plans = ref<RoomMartingalePlan[]>([])
const loading = ref(false)
const saving = ref(false)
const editing = ref(false)
const previewCount = ref(0)
const previewBase = ref(0)
const previewTotal = ref(0)
const amountsExpanded = ref(false)
const activeTab = ref<'active' | 'ended'>('active')

const form = reactive({
  id: '',
  content: '',
  winPolicy: 'STOP' as 'STOP' | 'NEXT' | 'RESET',
  multiplier: 2,
  maxExecutions: 5,
  endPolicy: 'STOP' as 'STOP' | 'RESET',
  simulationEnabled: false,
  simulationCount: 5,
  amounts: Array.from({ length: 10 }, () => 0)
})

const activePlans = computed(() =>
  plans.value.filter((plan) => ['RUNNING', 'PAUSED', 'REVIEW', 'STOPPING'].includes(plan.status))
)
const endedPlans = computed(() =>
  plans.value.filter((plan) => !['RUNNING', 'PAUSED', 'REVIEW', 'STOPPING'].includes(plan.status))
)
const runningPlans = computed(() => activePlans.value.filter((plan) => plan.status === 'RUNNING'))
const displayedPlans = computed(() => activeTab.value === 'active' ? activePlans.value : endedPlans.value)
const visibleAmounts = computed(() =>
  form.maxExecutions === 0 ? form.amounts.slice(0, 1) : form.amounts.slice(0, form.maxExecutions)
)
const multiplierText = computed(() => form.multiplier === 1 ? '固定金额' : `${form.multiplier}倍`)

const statusText: Record<string, string> = {
  DRAFT: '未开始',
  RUNNING: '运行中',
  PAUSED: '已暂停',
  REVIEW: '待处理',
  STOPPING: '本期结算后停止',
  STOPPED: '已停止',
  FINISHED: '已完成'
}

const winPolicyText: Record<RoomMartingalePlan['winPolicy'], string> = {
  STOP: '中奖停止',
  NEXT: '中奖继续',
  RESET: '中奖回首档'
}

const executionText = (plan: RoomMartingalePlan) =>
  plan.maxExecutions === 0 ? '无限次' : `${plan.maxExecutions}次`

const executedText = (plan: RoomMartingalePlan) =>
  plan.maxExecutions === 0
    ? `已执行 ${plan.totalExecuted} 次`
    : `已执行 ${Math.min(plan.totalExecuted, plan.maxExecutions)}/${plan.maxExecutions} 次`

const pauseRunningPlans = async () => {
  if (!runningPlans.value.length) return
  try {
    await Promise.all(runningPlans.value.map((plan) =>
      controlRoomMartingaleApi(props.credential, plan.id, 'PAUSE')
    ))
    await loadPlans()
  } catch (reason: any) {
    ElMessage.error(reason?.message || '暂停失败')
  }
}

const loadPlans = async () => {
  loading.value = true
  try {
    plans.value = await getRoomMartingalesApi(props.credential)
  } catch (reason: any) {
    ElMessage.error(reason?.message || '倍投计划加载失败')
  } finally {
    loading.value = false
  }
}

const rebuildAmounts = () => {
  if (!previewBase.value) return
  form.amounts = Array.from({ length: 10 }, (_, index) =>
    Number((previewBase.value * form.multiplier ** index).toFixed(2))
  )
}

const changeMultiplier = () => {
  rebuildAmounts()
  amountsExpanded.value = false
}

const changeExecutionCount = () => {
  if (form.maxExecutions === 0) rebuildAmounts()
  amountsExpanded.value = false
}

const preview = async (resetAmounts = true) => {
  if (!form.content.trim()) {
    ElMessage.warning('请输入下注内容')
    return false
  }
  try {
    const result = await previewRoomMartingaleApi(props.credential, form.content.trim())
    previewCount.value = Number(result.count || 0)
    previewBase.value = Number(result.baseAmount || 0)
    previewTotal.value = Number(result.totalAmount || 0)
    if (resetAmounts || !form.amounts[0]) rebuildAmounts()
    return true
  } catch (reason: any) {
    previewCount.value = 0
    ElMessage.error(reason?.message || '下注内容无法生成倍投计划')
    return false
  }
}

const newPlan = async () => {
  form.id = ''
  form.content = props.initialContent.trim()
  form.winPolicy = 'STOP'
  form.multiplier = 2
  form.maxExecutions = 5
  form.endPolicy = 'STOP'
  form.simulationEnabled = false
  form.simulationCount = 5
  form.amounts = Array.from({ length: 10 }, () => 0)
  previewCount.value = 0
  previewBase.value = 0
  previewTotal.value = 0
  amountsExpanded.value = false
  editing.value = true
  if (form.content) await preview()
}

const editPlan = (plan: RoomMartingalePlan) => {
  form.id = plan.id
  form.content = plan.content
  form.winPolicy = plan.winPolicy
  form.multiplier = plan.multiplier
  form.maxExecutions = plan.maxExecutions
  form.endPolicy = plan.endPolicy
  form.simulationEnabled = plan.simulationEnabled
  form.simulationCount = Math.max(1, plan.simulationCount || 5)
  form.amounts = [...plan.amounts]
  previewCount.value = plan.itemCount
  previewBase.value = Number(plan.baseAmount)
  previewTotal.value = Number((plan.itemCount * plan.baseAmount).toFixed(2))
  amountsExpanded.value = false
  editing.value = true
}

const save = async (start: boolean) => {
  if (!(await preview(false))) return
  saving.value = true
  try {
    const plan = await saveRoomMartingaleApi(props.credential, {
      id: form.id || undefined,
      content: form.content.trim(),
      winPolicy: form.winPolicy,
      multiplier: form.multiplier,
      maxExecutions: form.maxExecutions,
      endPolicy: form.endPolicy,
      simulationEnabled: form.simulationEnabled,
      simulationCount: form.simulationCount,
      amounts: form.amounts.slice(0, 10).map((amount) => Number(amount))
    })
    if (start) await controlRoomMartingaleApi(props.credential, plan.id, 'START')
    ElMessage.success(start ? '倍投计划已开始' : '倍投计划已保存')
    editing.value = false
    await loadPlans()
  } catch (reason: any) {
    ElMessage.error(reason?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

const control = async (
  plan: RoomMartingalePlan,
  action: 'START' | 'PAUSE' | 'RESUME' | 'STOP'
) => {
  try {
    await controlRoomMartingaleApi(props.credential, plan.id, action)
    await loadPlans()
  } catch (reason: any) {
    ElMessage.error(reason?.message || '操作失败')
  }
}

const remove = async (plan: RoomMartingalePlan) => {
  if (!window.confirm('确定删除这条倍投计划吗？')) return
  try {
    await deleteRoomMartingaleApi(props.credential, plan.id)
    await loadPlans()
  } catch (reason: any) {
    ElMessage.error(reason?.message || '删除失败')
  }
}

watch(
  () => props.visible,
  async (visible) => {
    if (!visible) return
    editing.value = false
    activeTab.value = 'active'
    await loadPlans()
  }
)

</script>

<template>
  <div v-if="visible" class="martingale-mask" @click.self="emit('close')">
    <section class="martingale-dialog" :class="{ 'is-editing': editing }">
      <header class="dialog-header" :class="{ 'editing-header': editing }">
        <button v-if="editing" type="button" class="cancel" @click="editing = false">取消</button>
        <div class="dialog-title">
          <strong>{{ editing ? (form.id ? '编辑规则' : '新增规则') : '倍投' }}</strong>
          <small v-if="!editing">{{ plans.length }}条规则</small>
        </div>
        <button
          v-if="!editing"
          type="button"
          class="header-add"
          :disabled="plans.length >= 10"
          @click="newPlan"
        >＋新增</button>
        <button type="button" class="close" aria-label="关闭" @click="emit('close')">×</button>
      </header>

      <template v-if="editing">
        <main class="rule-form">
          <label class="block-label">
            <b>下注内容</b><span>{{ form.content.length }}/3000</span>
            <textarea
              v-model="form.content"
              maxlength="3000"
              rows="4"
              placeholder="例如：112 113 114 各1"
              @blur="form.content.trim() && preview()"
            ></textarea>
          </label>
          <p v-if="previewCount" class="preview-summary">
            每注 {{ previewBase }}，共 {{ previewCount }} 注，首期合计 {{ previewTotal }}
          </p>

          <label class="setting-row"><span>中奖后</span>
            <select v-model="form.winPolicy">
              <option value="STOP">停止这条</option>
              <option value="NEXT">继续下一档</option>
              <option value="RESET">回到第一档</option>
            </select>
          </label>
          <label class="setting-row"><span>递增倍数</span>
            <select v-model.number="form.multiplier" @change="changeMultiplier">
              <option :value="1">固定金额</option>
              <option v-for="value in [2, 3, 4, 5]" :key="value" :value="value">{{ value }}倍</option>
            </select>
          </label>
          <label class="setting-row"><span>执行次数 <small>含首注</small></span>
            <select v-model.number="form.maxExecutions" @change="changeExecutionCount">
              <option v-for="value in 10" :key="value" :value="value">{{ value }}次</option>
              <option :value="0">无限次</option>
            </select>
          </label>
          <label v-if="form.maxExecutions > 0" class="setting-row"><span>跑满次数后</span>
            <select v-model="form.endPolicy">
              <option value="STOP">停止计划</option>
              <option value="RESET">回到第一档</option>
            </select>
          </label>
          <label class="setting-row switch-row"><span>模拟观察 <small>不真实扣分</small></span>
            <input v-model="form.simulationEnabled" class="simulation-switch-input" type="checkbox" />
            <span class="simulation-switch" aria-hidden="true"></span>
          </label>
          <label v-if="form.simulationEnabled" class="setting-row"><span>模拟次数</span>
            <select v-model.number="form.simulationCount">
              <option v-for="value in 10" :key="value" :value="value">{{ value }}期</option>
            </select>
          </label>

          <div v-if="previewCount" class="amount-section">
            <div class="amount-heading">
              <b>每注金额</b>
              <small>首档取自下注内容</small>
            </div>
            <div class="amount-strip">
              <span v-for="(amount, index) in visibleAmounts" :key="index">{{ amount }}</span>
              <em v-if="form.maxExecutions === 0">
                后续按{{ multiplierText }}{{ form.multiplier === 1 ? '' : '递增' }}
              </em>
            </div>
            <button
              v-if="form.maxExecutions > 0"
              type="button"
              class="amount-toggle"
              :class="{ expanded: amountsExpanded }"
              @click="amountsExpanded = !amountsExpanded"
            >
              <span>逐档调整</span><i>{{ amountsExpanded ? '▾' : '▸' }}</i>
            </button>
            <div v-if="form.maxExecutions > 0 && amountsExpanded" class="amount-levels">
              <label v-for="index in form.maxExecutions" :key="index">
                <span>第 {{ index }} 档</span>
                <input v-model.number="form.amounts[index - 1]" type="number" min="0.01" step="0.1" />
                <em>合计 {{ Number((form.amounts[index - 1] * previewCount).toFixed(2)) }}</em>
              </label>
            </div>
          </div>
        </main>
        <footer>
          <button type="button" class="secondary" :disabled="saving" @click="save(true)">开始这条</button>
          <button type="button" class="primary" :disabled="saving" @click="save(false)">保存</button>
        </footer>
      </template>

      <main v-else class="plan-list">
        <nav class="plan-tabs" aria-label="倍投规则状态">
          <button
            type="button"
            :class="{ active: activeTab === 'active' }"
            @click="activeTab = 'active'"
          >当前（{{ activePlans.length }}）</button>
          <button
            type="button"
            :class="{ active: activeTab === 'ended' }"
            @click="activeTab = 'ended'"
          >已结束（{{ endedPlans.length }}）</button>
        </nav>

        <div class="plan-content">
          <p v-if="loading" class="empty">正在加载…</p>
          <p v-else-if="!displayedPlans.length" class="empty">
            {{ activeTab === 'active' ? '暂无当前规则' : '暂无已结束规则' }}
          </p>

          <article v-for="plan in displayedPlans" v-else :key="plan.id" class="plan-card">
            <div class="plan-primary">
              <b>{{ plan.content }}</b>
              <span>{{ statusText[plan.status] }}</span>
            </div>
            <div class="plan-summary">
              <span>{{ plan.multiplier === 1 ? '固定金额' : `${plan.multiplier}倍` }}</span>
              <span>{{ executionText(plan) }}</span>
              <span>{{ winPolicyText[plan.winPolicy] }}</span>
            </div>
            <div class="plan-progress">
              <span>第{{ plan.currentStep + 1 }}档</span>
              <span>{{ executedText(plan) }}</span>
            </div>
            <p v-if="plan.reason" class="plan-reason">{{ plan.reason }}</p>

            <div v-if="activeTab === 'ended'" class="plan-actions">
              <button type="button" @click="editPlan(plan)">编辑</button>
              <button type="button" @click="control(plan, 'START')">开始</button>
              <button type="button" class="danger" @click="remove(plan)">删除</button>
            </div>
          </article>
        </div>

        <div v-if="activeTab === 'active' && activePlans.length" class="list-footer">
          <button type="button" :disabled="!runningPlans.length" @click="pauseRunningPlans">
            本页暂停（{{ runningPlans.length }}）
          </button>
        </div>
      </main>
    </section>
  </div>
</template>

<style scoped>
.martingale-mask {
  position: fixed;
  z-index: 70;
  display: flex;
  overflow: auto;
  padding: max(14px, env(safe-area-inset-top)) 8px max(14px, env(safe-area-inset-bottom));
  background: rgb(0 0 0 / 42%);
  align-items: flex-start;
  justify-content: center;
  inset: 0;
  box-sizing: border-box;
}

.martingale-dialog {
  display: flex;
  width: min(calc(100vw - 16px), 360px);
  max-height: calc(100dvh - 28px);
  overflow: hidden;
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', sans-serif;
  font-size: 14px;
  line-height: 1.45;
  color: #303133;
  background: #fff;
  border-radius: 8px;
  box-shadow: 7px 8px 0 rgb(0 0 0 / 22%);
  color-scheme: light;
  flex-direction: column;
}

.dialog-header {
  display: grid;
  min-height: 74px;
  padding: 0 16px;
  background: #fff;
  border-bottom: 1px solid #e4e7ed;
  align-items: center;
  grid-template-columns: 1fr auto 24px;
  gap: 10px;
}

.editing-header { min-height: 64px; grid-template-columns: 48px 1fr 24px; }
.dialog-title { display: flex; min-width: 0; align-items: baseline; gap: 8px; }
.dialog-title strong { font-size: 20px; font-weight: 700; color: #303133; }
.dialog-title small { color: #6b6f76; font-size: 12px; white-space: nowrap; }
.martingale-dialog button { cursor: pointer; }
.cancel, .close, .header-add { padding: 0; background: transparent; border: 0; }
.cancel { color: #15852f; font-size: 14px; text-align: left; }
.close { width: 24px; height: 32px; font-size: 25px; line-height: 28px; color: #6f7378; }
.header-add { color: #16852f; font-size: 14px; white-space: nowrap; }
.header-add:disabled { color: #b3b6ba; cursor: not-allowed; }

.rule-form { overflow-y: auto; padding: 14px 16px 6px; }
.plan-list { min-height: 0; }
.block-label { display: grid; grid-template-columns: 1fr auto; gap: 8px; }
.block-label b { font-size: 14px; }
.block-label span, .block-label small { color: #777; font-size: 11px; }
.block-label textarea { grid-column: 1 / -1; width: 100%; min-height: 85px; padding: 10px; font: inherit; color: #303133; background: #fff; border: 1px solid #cfd3d8; border-radius: 5px; box-sizing: border-box; resize: vertical; }
.preview-summary { margin: 7px 0 0; padding: 7px 9px; color: #7a5a16; background: #fff9eb; border-radius: 4px; font-size: 12px; }

.setting-row { display: flex; min-height: 54px; border-bottom: 1px solid #e8e8e8; align-items: center; justify-content: space-between; }
.setting-row span { font-size: 14px; font-weight: 700; }
.setting-row small { margin-left: 3px; color: #8b8e93; font-size: 11px; font-weight: 400; }
.setting-row select { width: 112px; height: 40px; padding: 0 9px; font: inherit; color: #303133; background: #fff; border: 1px solid #cfd3d8; border-radius: 5px; }
.switch-row { position: relative; cursor: pointer; }
.simulation-switch-input { position: absolute; width: 1px; height: 1px; opacity: 0; }
.setting-row .simulation-switch {
  position: relative;
  width: 42px;
  height: 24px;
  flex: 0 0 42px;
  background: #8c8f93;
  border-radius: 999px;
  transition: background-color 0.18s ease;
}
.setting-row .simulation-switch::after {
  position: absolute;
  top: 2px;
  left: 2px;
  width: 20px;
  height: 20px;
  content: '';
  background: #fff;
  border-radius: 50%;
  box-shadow: 0 1px 3px rgb(0 0 0 / 28%);
  transition: transform 0.18s ease;
}
.simulation-switch-input:checked + .simulation-switch { background: #12a934; }
.simulation-switch-input:checked + .simulation-switch::after { transform: translateX(18px); }
.simulation-switch-input:focus-visible + .simulation-switch { outline: 2px solid #159447; outline-offset: 2px; }
.amount-section { margin-top: 12px; padding-top: 10px; border-top: 1px solid #e8e8e8; }
.amount-heading { display: flex; align-items: center; justify-content: space-between; }
.amount-heading b { font-size: 14px; }
.amount-heading small { color: #777; font-size: 11px; }
.amount-strip { display: flex; flex-wrap: wrap; margin-top: 10px; align-items: center; gap: 8px; }
.amount-strip span { min-width: 34px; padding: 7px 8px; color: #19833a; background: #edf8ef; border-radius: 4px; box-sizing: border-box; text-align: center; }
.amount-strip em { padding: 7px 10px; color: #555; background: #f4f4f4; border-radius: 4px; font-size: 12px; font-style: normal; }
.amount-toggle { display: flex; width: 100%; height: 36px; margin-top: 8px; padding: 0; color: #21843a; background: transparent; border: 0; align-items: center; justify-content: flex-start; gap: 6px; }
.amount-toggle i { font-size: 11px; font-style: normal; }
.amount-levels { padding-top: 2px; }
.amount-levels label { display: grid; min-height: 42px; align-items: center; grid-template-columns: 66px 92px 1fr; gap: 8px; font-size: 13px; }
.amount-levels input { width: 92px; height: 32px; padding: 0 7px; color: #222; background: #fff; border: 1px solid #cfd3d8; border-radius: 4px; box-sizing: border-box; }
.amount-levels em { color: #777; font-size: 11px; font-style: normal; }

.martingale-dialog footer { display: grid; padding: 12px 16px 14px; background: #fff; border-top: 1px solid #e6e6e6; grid-template-columns: 1fr 1.6fr; gap: 10px; }
.martingale-dialog footer button { height: 44px; font-weight: 700; border-radius: 6px; }
.secondary { color: #666; background: #fff; border: 1px solid #d4d4d4; }
.primary { color: #fff; background: #76bd79; border: 1px solid #6aaf6e; }
.empty { margin: 0; padding: 40px 0; color: #96999e; text-align: center; }

.plan-tabs { display: flex; height: 47px; margin: 0 16px; border-bottom: 1px solid #dfe2e6; align-items: flex-end; gap: 28px; }
.plan-tabs button { position: relative; height: 47px; padding: 0; color: #696d73; background: transparent; border: 0; font-size: 14px; }
.plan-tabs button.active { color: #15852f; font-weight: 700; }
.plan-tabs button.active::after { position: absolute; right: 0; bottom: -1px; left: 0; height: 2px; background: #17913a; content: ''; }
.plan-content { max-height: calc(100dvh - 190px); overflow-y: auto; padding: 0 16px; }
.plan-card { padding: 16px 0 14px; border-bottom: 1px solid #e1e4e8; }
.plan-primary, .plan-summary, .plan-progress { display: flex; align-items: center; justify-content: space-between; }
.plan-primary b { max-width: 76%; overflow: hidden; color: #303133; font-size: 14px; font-weight: 700; text-overflow: ellipsis; white-space: nowrap; }
.plan-primary span { color: #168632; font-size: 12px; }
.plan-summary { margin-top: 8px; padding-right: 20px; color: #666a70; font-size: 12px; justify-content: flex-start; gap: 34px; }
.plan-progress { margin-top: 8px; color: #168632; font-size: 12px; }
.plan-reason { margin: 7px 0 0; color: #8b8e93; font-size: 11px; }
.plan-actions { display: flex; margin-top: 11px; gap: 8px; }
.plan-actions button { min-width: 54px; height: 30px; color: #177d2d; background: #fff; border: 1px solid #b9dcbc; border-radius: 4px; font-size: 12px; }
.plan-actions .danger { color: #c33; background: #fff5f5; border-color: #e7bebe; }
.list-footer { padding: 15px 16px 14px; }
.list-footer button { width: 100%; height: 44px; color: #303133; background: #fff; border: 1px solid #cfd3d8; border-radius: 5px; font-size: 14px; font-weight: 700; }
.list-footer button:disabled { color: #a7a9ad; background: #fafafa; cursor: not-allowed; }

@media (max-width: 360px) {
  .martingale-mask { padding-right: 6px; padding-left: 6px; }
  .martingale-dialog { width: calc(100vw - 12px); }
  .plan-summary { gap: 24px; }
}
</style>
