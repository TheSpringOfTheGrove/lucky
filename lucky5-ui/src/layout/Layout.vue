<script lang="tsx">
import { computed, defineComponent, onBeforeUnmount, onMounted, unref, watch } from 'vue'
import { useAppStore } from '@/store/modules/app'
import { Backtop } from '@/components/Backtop'
import { Setting } from '@/layout/components/Setting'
import { useRenderLayout } from './components/useRenderLayout'
import { useDesign } from '@/hooks/web/useDesign'
import { getLayoutRenderMode } from '@/utils/layout'
import MarketBalanceAlarm from './components/MarketBalanceAlarm.vue'

const { getPrefixCls } = useDesign()

const prefixCls = getPrefixCls('layout')

const appStore = useAppStore()

// 是否是移动端
const mobile = computed(() => appStore.getMobile)

// 菜单折叠
const collapse = computed(() => appStore.getCollapse)

const layout = computed(() => appStore.getLayout)

const handleClickOutside = () => {
  appStore.setCollapse(true)
}

const renderLayout = () => {
  switch (getLayoutRenderMode(unref(layout))) {
    case 'classic':
      const { renderClassic } = useRenderLayout()
      return renderClassic()
    case 'topLeft':
      const { renderTopLeft } = useRenderLayout()
      return renderTopLeft()
    case 'top':
      const { renderTop } = useRenderLayout()
      return renderTop()
    case 'cutMenu':
      const { renderCutMenu } = useRenderLayout()
      return renderCutMenu()
    default:
      break
  }
}

export default defineComponent({
  name: 'Layout',
  setup() {
    let pageScrollLocked = false
    let lockedScrollTop = 0

    const lockPageScroll = () => {
      if (pageScrollLocked) return
      lockedScrollTop = window.scrollY || document.documentElement.scrollTop || 0
      document.documentElement.classList.add('lucky-admin-menu-open')
      document.body.classList.add('lucky-admin-menu-open')
      document.body.style.setProperty(
        '--lucky-admin-menu-scroll-offset',
        `${-lockedScrollTop}px`
      )
      pageScrollLocked = true
    }

    const unlockPageScroll = () => {
      if (!pageScrollLocked) return
      const scrollTop = lockedScrollTop
      document.documentElement.classList.remove('lucky-admin-menu-open')
      document.body.classList.remove('lucky-admin-menu-open')
      document.body.style.removeProperty('--lucky-admin-menu-scroll-offset')
      pageScrollLocked = false
      window.scrollTo({ top: scrollTop, left: 0, behavior: 'auto' })
    }

    const stopMenuScrollLock = watch(
      () => mobile.value && !collapse.value,
      (menuOpened) => (menuOpened ? lockPageScroll() : unlockPageScroll()),
      { immediate: true, flush: 'sync' }
    )

    onMounted(() => {
      document.body.classList.add('lucky-admin-theme')
    })

    onBeforeUnmount(() => {
      stopMenuScrollLock()
      unlockPageScroll()
      document.body.classList.remove('lucky-admin-theme')
    })

    return () => (
      <section
        class={[
          prefixCls,
          'luck-layout',
          `${prefixCls}__${layout.value}`,
          `${prefixCls}__${getLayoutRenderMode(layout.value)}`,
          'w-[100%] h-[100%] relative'
        ]}
      >
        {mobile.value && !collapse.value ? (
          <div
            class="lucky-admin-drawer-mask fixed inset-0 z-99 bg-[var(--el-color-black)] opacity-30"
            onClick={handleClickOutside}
          ></div>
        ) : undefined}

        {renderLayout()}

        <MarketBalanceAlarm></MarketBalanceAlarm>

        <Backtop></Backtop>

        <Setting></Setting>
      </section>
    )
  }
})
</script>

<style lang="scss" scoped>
$prefix-cls: #{$namespace}-layout;

.#{$prefix-cls} {
  background-color: var(--app-content-bg-color);
}
</style>
