<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useLucky5Store } from '@/store/modules/lottery'

const store = useLucky5Store()
const form = reactive({
  url: '',
  account: '',
  password: '',
  alertValue: 0,
  bossMode: false,
  playType: 2,
  useProxy: true
})

watch(
  () => store.config,
  (value) =>
    Object.assign(form, value, {
      password: value.password || ''
    }),
  { deep: true, immediate: true }
)

const connection = computed(() => store.market.connection)
const balanceText = computed(() => Number(connection.value.balance || 0).toFixed(2))
const bossModeVisible = ref(false)
const pendingBossMode = ref(false)
const playTypeVisible = ref(false)
const pendingPlayType = ref(2)
const saveButtonRef = ref<any>()
const playDialogTop = ref('0px')
const playTypeLabel = computed(() => ['普通', '龙虎和', '普通+龙虎和'][form.playType] || '普通')

const openBossMode = () => {
  pendingBossMode.value = form.bossMode
  bossModeVisible.value = true
}

const confirmBossMode = () => {
  form.bossMode = pendingBossMode.value
  bossModeVisible.value = false
}

const openPlayType = () => {
  pendingPlayType.value = form.playType
  playTypeVisible.value = true
}

const positionPlayTypeDialog = async () => {
  await nextTick()
  const saveButton = saveButtonRef.value?.$el as HTMLElement | undefined
  const dialog = document.querySelector<HTMLElement>(
    '.config-play-choice-overlay .config-choice-dialog'
  )
  if (!saveButton || !dialog) return
  playDialogTop.value = `${Math.max(16, Math.round(saveButton.getBoundingClientRect().top - dialog.offsetHeight))}px`
}

const confirmPlayType = () => {
  form.playType = pendingPlayType.value
  playTypeVisible.value = false
}

let balanceRefreshTimer: ReturnType<typeof setInterval> | undefined
onMounted(() => {
  void store.refreshMarketConnection()
  balanceRefreshTimer = setInterval(() => void store.refreshMarketConnection(), 30_000)
})
onBeforeUnmount(() => {
  if (balanceRefreshTimer) clearInterval(balanceRefreshTimer)
})

</script>

<template>
  <div class="lucky-page lucky-legacy-content">
    <section class="legacy-box legacy-box-info">
      <header class="legacy-box__header">
        <strong>配置信息</strong>
        <span class="legacy-config-balance">余额：{{ balanceText }}（{{ store.room.open ? '已启动' : '已停止' }}）</span>
      </header>

      <el-form :model="form" class="legacy-horizontal-form">
        <el-form-item label="会员网址">
          <el-input v-model="form.url" placeholder="请输入会员网址，例如：fs.ww369963.xyz" />
        </el-form-item>
        <el-form-item label="会员用户名">
          <el-input v-model="form.account" placeholder="请输入会员用户名" autocomplete="off" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            class="legacy-password-input"
            type="password"
            placeholder="留空沿用原密码，输入新密码才会替换"
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="报警值">
          <el-input-number v-model="form.alertValue" :controls="false" placeholder="报警值" />
        </el-form-item>
        <el-form-item label="老板模式">
          <button class="config-choice-trigger" type="button" @click="openBossMode">
            <span>{{ form.bossMode ? '开启' : '关闭' }}</span>
            <Icon icon="ep:arrow-down" :size="14" />
          </button>
        </el-form-item>
        <el-form-item label="玩法">
          <button class="config-choice-trigger" type="button" @click="openPlayType">
            <span>{{ playTypeLabel }}</span>
            <Icon icon="ep:arrow-down" :size="14" />
          </button>
        </el-form-item>
        <el-form-item class="legacy-form-actions">
          <el-checkbox v-model="form.useProxy">使用代理</el-checkbox>
          <el-button
            type="primary"
            class="legacy-save-button"
            ref="saveButtonRef"
            :loading="store.saving"
            @click="store.saveConfig(form)"
          >
            保存
          </el-button>
        </el-form-item>
      </el-form>
    </section>

    <el-dialog
      v-model="bossModeVisible"
      width="264px"
      :show-close="false"
      :close-on-click-modal="false"
      align-center
      append-to-body
      modal-class="config-choice-overlay"
      class="config-choice-dialog"
    >
      <el-radio-group v-model="pendingBossMode" class="config-choice-options">
        <el-radio :value="false">关闭</el-radio>
        <el-radio :value="true">开启</el-radio>
      </el-radio-group>
      <template #footer>
        <div class="config-choice-actions">
          <el-button @click="bossModeVisible = false">取消</el-button>
          <el-button @click="confirmBossMode">确定</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog
      v-model="playTypeVisible"
      width="264px"
      :show-close="false"
      :close-on-click-modal="false"
      align-center
      append-to-body
      modal-class="config-choice-overlay config-play-choice-overlay"
      class="config-choice-dialog"
      :style="{ top: playDialogTop }"
      @open="positionPlayTypeDialog"
    >
      <el-radio-group v-model="pendingPlayType" class="config-choice-options">
        <el-radio :value="0">普通</el-radio>
        <el-radio :value="1">龙虎和</el-radio>
        <el-radio :value="2">普通+龙虎和</el-radio>
      </el-radio-group>
      <template #footer>
        <div class="config-choice-actions">
          <el-button @click="playTypeVisible = false">取消</el-button>
          <el-button @click="confirmPlayType">确定</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.lucky-legacy-content {
  padding-top: 15px;
}

.legacy-box {
  margin-bottom: 20px;
  background: #fff;
  border: 1px solid #f4f4f4;
  border-top: 3px solid #00c0ef;
  border-radius: 3px;
  box-shadow: 0 1px 1px rgb(0 0 0 / 10%);
}

.legacy-box__header {
  min-height: 47px;
  padding: 13px 15px;
  color: #444;
  border-bottom: 1px solid #f4f4f4;
  box-sizing: border-box;
  font-size: 14px;
  line-height: 20px;
}

.legacy-config-balance {
  margin-left: 96px;
  color: #f00;
}

.legacy-config-notice {
  color: #f00;
}

.legacy-horizontal-form {
  padding: 15px 0 0;
}

.legacy-horizontal-form :deep(.el-form-item) {
  display: grid;
  min-height: 34px;
  margin-bottom: 15px;
  grid-template-columns: 16.6667% minmax(0, 1fr);
}

.legacy-horizontal-form :deep(.el-form-item__label) {
  display: block;
  width: auto !important;
  height: 34px;
  padding: 7px 15px 0 0;
  color: #333;
  font-weight: 400;
  line-height: 20px;
  text-align: right;
  box-sizing: border-box;
  justify-self: stretch;
}

.legacy-horizontal-form :deep(.el-form-item__content) {
  min-width: 0;
  margin-left: 0 !important;
  line-height: 34px;
}

.legacy-horizontal-form :deep(.el-input),
.legacy-horizontal-form :deep(.el-input-number),
.legacy-horizontal-form :deep(.el-select) {
  width: 100%;
}

.legacy-horizontal-form :deep(.el-input__wrapper),
.legacy-horizontal-form :deep(.el-select__wrapper) {
  min-height: 34px;
  border-radius: 0;
  box-shadow: 0 0 0 1px #d2d6de inset;
}

.legacy-horizontal-form :deep(.legacy-password-input .el-input__wrapper) {
  background: #eee;
}

.legacy-horizontal-form :deep(.legacy-password-input .el-input__inner) {
  background: transparent;
}

.config-choice-trigger {
  display: flex;
  width: 100%;
  min-height: 34px;
  padding: 0 12px;
  align-items: center;
  justify-content: space-between;
  color: #606266;
  font: inherit;
  text-align: left;
  background: #fff;
  border: 1px solid #d2d6de;
  cursor: pointer;
}

.config-choice-trigger:focus-visible {
  border-color: #409eff;
  outline: 0;
}

:global(body.lucky-admin-theme .config-choice-overlay .el-dialog.config-choice-dialog) {
  width: min(264px, calc(100vw - 48px)) !important;
  height: auto !important;
  min-height: 0 !important;
  max-width: calc(100vw - 48px) !important;
  margin: 0 !important;
  padding: 0;
  border-radius: 0;
}

:global(.config-choice-overlay .el-overlay-dialog) {
  display: flex;
  align-items: center;
  justify-content: center;
}

:global(.config-play-choice-overlay .el-overlay-dialog) {
  padding-bottom: 0;
  align-items: flex-start;
  box-sizing: border-box;
}

:global(.config-play-choice-overlay .el-dialog.config-choice-dialog) {
  position: absolute;
  left: 50%;
  transform: translateX(-50%) !important;
}

:global(body.lucky-admin-theme .config-choice-overlay .config-choice-dialog .el-dialog__header) {
  display: none !important;
}

:global(body.lucky-admin-theme .config-choice-overlay .config-choice-dialog .el-dialog__body) {
  padding: 0 14px !important;
}

.config-choice-options {
  display: flex;
  width: 100%;
  flex-direction: column;
}

.config-choice-options :deep(.el-radio) {
  display: flex;
  width: 100%;
  height: 44px;
  margin: 0;
  flex-direction: row-reverse;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid #e5e5e5;
}

.config-choice-options :deep(.el-radio__label) {
  padding: 0;
  color: #555;
  font-size: 14px;
  font-weight: 400;
}

.config-choice-options :deep(.el-radio__inner) {
  width: 16px;
  height: 16px;
  background: #d2d6de;
  border-color: #d2d6de;
}

.config-choice-options :deep(.el-radio__input.is-checked .el-radio__inner) {
  background: #3c8dbc;
  border-color: #3c8dbc;
}

.config-choice-options :deep(.el-radio__input.is-checked + .el-radio__label) {
  color: #555;
}

:global(body.lucky-admin-theme .config-choice-overlay .config-choice-dialog .el-dialog__footer) {
  padding: 10px 14px 14px !important;
  border-top: 0;
}

.config-choice-actions {
  display: grid;
  width: 100%;
  grid-template-columns: repeat(2, minmax(0, 104px));
  justify-content: center;
  gap: 10px;
}

.config-choice-actions :deep(.el-button) {
  width: 100%;
  height: 34px;
  margin: 0;
  color: #555 !important;
  font-size: 14px;
  font-weight: 400;
  background: #fff !important;
  border-color: #d2d6de !important;
  border-radius: 0;
}

.legacy-form-actions {
  min-height: 50px !important;
  margin: 0 !important;
  padding: 10px 15px;
  border-top: 1px solid #f4f4f4;
  grid-template-columns: 1fr !important;
}

.legacy-form-actions :deep(.el-form-item__label) {
  display: none;
}

.legacy-form-actions :deep(.el-form-item__content) {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
}

.legacy-save-button {
  min-width: 54px;
  height: 34px;
  margin-top: 0;
  border-radius: 3px;
}

@media (width <= 767px) {
  .legacy-config-balance {
    margin-left: 12px;
  }

  .legacy-horizontal-form :deep(.el-form-item) {
    grid-template-columns: 110px minmax(0, 1fr);
  }
}
</style>
