<script setup lang="ts">
import { provide, computed, watch, onBeforeUnmount, onMounted, ref } from 'vue'
import { propTypes } from '@/utils/propTypes'
import { ComponentSize, ElConfigProvider } from 'element-plus'
import { useLocaleStore } from '@/store/modules/locale'
import { useWindowSize } from '@vueuse/core'
import { useAppStore } from '@/store/modules/app'
import { setCssVar } from '@/utils'
import { useDesign } from '@/hooks/web/useDesign'
import { normalizeLayout } from '@/utils/layout'
import { syncPhysicalPhoneClass } from '@/utils/mobileViewport'

const { variables } = useDesign()

const appStore = useAppStore()

const props = defineProps({
  size: propTypes.oneOf<ComponentSize>(['default', 'small', 'large']).def('default')
})

provide('configGlobal', props)

// 初始化所有主题色
onMounted(() => {
  appStore.setCssVarTheme()
})

const { width } = useWindowSize()
const physicalPhone = ref(syncPhysicalPhoneClass())

const refreshPhysicalPhone = () => {
  physicalPhone.value = syncPhysicalPhoneClass()
}

onMounted(() => {
  window.addEventListener('orientationchange', refreshPhysicalPhone)
  window.addEventListener('pageshow', refreshPhysicalPhone)
  window.visualViewport?.addEventListener('resize', refreshPhysicalPhone)
})

onBeforeUnmount(() => {
  window.removeEventListener('orientationchange', refreshPhysicalPhone)
  window.removeEventListener('pageshow', refreshPhysicalPhone)
  window.visualViewport?.removeEventListener('resize', refreshPhysicalPhone)
})

// 监听窗口变化
watch(
  () => [width.value, physicalPhone.value] as const,
  ([width, physicalPhone]) => {
    if (width < 768 || physicalPhone) {
      if (!appStore.getMobile) {
        appStore.setMobile(true)
        appStore.setCollapse(true)
      }
      setCssVar('--left-menu-min-width', '0')
      normalizeLayout(appStore.getLayout) !== 'sidebar-nav'
        ? appStore.setLayout('sidebar-nav')
        : undefined
    } else {
      appStore.getMobile ? appStore.setMobile(false) : undefined
      setCssVar('--left-menu-min-width', '50px')
    }
  },
  {
    immediate: true
  }
)

// 多语言相关
const localeStore = useLocaleStore()

const currentLocale = computed(() => localeStore.currentLocale)
</script>

<template>
  <ElConfigProvider
    :namespace="variables.elNamespace"
    :locale="currentLocale.elLocale"
    :message="{ max: 5 }"
    :size="size"
  >
    <slot></slot>
  </ElConfigProvider>
</template>
