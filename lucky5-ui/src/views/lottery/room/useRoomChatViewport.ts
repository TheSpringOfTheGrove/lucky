import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch, type Ref } from 'vue'

export interface RoomChatScrollAnchor {
  messageId: string
  offsetTop: number
}

export const useRoomChatViewport = (
  chatRef: Ref<HTMLElement | undefined>,
  contentRef: Ref<HTMLElement | undefined>,
  composerRef: Ref<HTMLElement | undefined>,
  autoFollow: Ref<boolean>,
  onReachBottom: () => void
) => {
  const viewportHeight = ref(window.visualViewport?.height || window.innerHeight)
  const viewportTop = ref(window.visualViewport?.offsetTop || 0)
  const composerHeight = ref(49)
  const viewportStyle = computed(() => ({
    height: `${viewportHeight.value}px`,
    top: `${viewportTop.value}px`,
    '--composer-height': `${composerHeight.value}px`
  }))
  let disposed = false
  let followFrame: number | undefined
  let remainingPasses = 0
  let previousTop = 0
  let previousHeight = 0
  let previousClientHeight = 0
  let touchY: number | undefined
  let pinnedAnchor: RoomChatScrollAnchor | undefined
  let restoringAnchor = false
  let anchorRestoreFrame: number | undefined

  const rememberScrollPosition = (stream: HTMLElement) => {
    previousTop = stream.scrollTop
    previousHeight = stream.scrollHeight
    previousClientHeight = stream.clientHeight
  }

  // New settlement/draw messages can be inserted above the reader's viewport. Keep the first
  // visible message at the same screen offset instead of relying on a numeric scrollTop value.
  const captureScrollAnchor = (): RoomChatScrollAnchor | undefined => {
    const stream = chatRef.value
    if (!stream || autoFollow.value) return undefined
    const streamRect = stream.getBoundingClientRect()
    const anchor = Array.from(stream.querySelectorAll<HTMLElement>('[data-chat-message-id]')).find(
      (element) => {
        const rect = element.getBoundingClientRect()
        return rect.bottom > streamRect.top + 1 && rect.top < streamRect.bottom - 1
      }
    )
    const messageId = anchor?.dataset.chatMessageId
    if (!anchor || !messageId) return undefined
    return { messageId, offsetTop: anchor.getBoundingClientRect().top - streamRect.top }
  }

  const rememberPinnedAnchor = () => {
    const anchor = captureScrollAnchor()
    if (anchor) pinnedAnchor = anchor
  }

  const restoreScrollAnchor = (anchor = pinnedAnchor) => {
    const stream = chatRef.value
    if (!stream || autoFollow.value || !anchor) return
    const target = Array.from(stream.querySelectorAll<HTMLElement>('[data-chat-message-id]')).find(
      (element) => element.dataset.chatMessageId === anchor.messageId
    )
    if (!target) return
    const actualOffset = target.getBoundingClientRect().top - stream.getBoundingClientRect().top
    const delta = actualOffset - anchor.offsetTop
    if (Math.abs(delta) > 0.5) {
      restoringAnchor = true
      stream.scrollTop += delta
      if (anchorRestoreFrame !== undefined) window.cancelAnimationFrame(anchorRestoreFrame)
      anchorRestoreFrame = window.requestAnimationFrame(() => {
        restoringAnchor = false
        anchorRestoreFrame = undefined
      })
    }
    pinnedAnchor = anchor
    rememberScrollPosition(stream)
  }

  // 回执、图片和 iOS 键盘可能分多次改变布局。每次按最新尺寸贴底，
  // 不使用会被后续布局打断、并产生中间 scroll 事件的平滑滚动。
  const followAfterLayout = () => {
    if (disposed || !autoFollow.value || !chatRef.value) return
    remainingPasses = 2
    if (followFrame !== undefined) return
    const align = () => {
      followFrame = undefined
      const stream = chatRef.value
      if (disposed || !autoFollow.value || !stream) return
      stream.scrollTop = Math.max(0, stream.scrollHeight - stream.clientHeight)
      rememberScrollPosition(stream)
      if (--remainingPasses > 0) followFrame = window.requestAnimationFrame(align)
    }
    followFrame = window.requestAnimationFrame(align)
  }

  const scrollToBottom = async () => {
    autoFollow.value = true
    pinnedAnchor = undefined
    onReachBottom()
    await nextTick()
    followAfterLayout()
  }

  const handleScroll = () => {
    const stream = chatRef.value
    if (!stream) return
    const distance = stream.scrollHeight - stream.scrollTop - stream.clientHeight
    const layoutUnchanged =
      stream.scrollHeight === previousHeight && stream.clientHeight === previousClientHeight
    if (distance <= 4) {
      autoFollow.value = true
      pinnedAnchor = undefined
      onReachBottom()
    } else if (layoutUnchanged && stream.scrollTop < previousTop - 1) {
      // 也支持拖动桌面滚动条或用键盘向上阅读；布局变化不代表用户离开底部。
      autoFollow.value = false
    }
    rememberScrollPosition(stream)
    if (!autoFollow.value && !restoringAnchor) rememberPinnedAnchor()
    if (autoFollow.value) followAfterLayout()
  }

  const handleWheel = (event: WheelEvent) => {
    if (event.deltaY < 0) {
      autoFollow.value = false
      rememberPinnedAnchor()
    }
  }
  const handleTouchStart = (event: TouchEvent) => {
    touchY = event.touches[0]?.clientY
  }
  const handleTouchMove = (event: TouchEvent) => {
    const nextY = event.touches[0]?.clientY
    if (nextY !== undefined && touchY !== undefined && nextY > touchY + 1) {
      autoFollow.value = false
      rememberPinnedAnchor()
    }
    touchY = nextY
  }

  const stopObserving = watch(
    [chatRef, contentRef, composerRef],
    ([stream, content, composer], _previous, onCleanup) => {
      const measureLayout = () => {
        if (composer) composerHeight.value = Math.ceil(composer.getBoundingClientRect().height)
        if (autoFollow.value) followAfterLayout()
        else restoreScrollAnchor()
      }
      const observer = new ResizeObserver(measureLayout)
      for (const element of [stream, content, composer]) {
        if (element) observer.observe(element)
      }
      stream?.addEventListener('wheel', handleWheel, { passive: true })
      stream?.addEventListener('touchstart', handleTouchStart, { passive: true })
      stream?.addEventListener('touchmove', handleTouchMove, { passive: true })
      if (stream) rememberScrollPosition(stream)
      measureLayout()
      onCleanup(() => {
        observer.disconnect()
        stream?.removeEventListener('wheel', handleWheel)
        stream?.removeEventListener('touchstart', handleTouchStart)
        stream?.removeEventListener('touchmove', handleTouchMove)
      })
    },
    { flush: 'post', immediate: true }
  )

  const syncViewport = () => {
    const viewport = window.visualViewport
    viewportHeight.value = viewport?.height || window.innerHeight
    viewportTop.value = Math.max(0, viewport?.offsetTop || 0)
    if (autoFollow.value) followAfterLayout()
    else restoreScrollAnchor()
  }
  onMounted(() => {
    syncViewport()
    window.addEventListener('resize', syncViewport)
    window.visualViewport?.addEventListener('resize', syncViewport)
    window.visualViewport?.addEventListener('scroll', syncViewport)
  })
  onBeforeUnmount(() => {
    disposed = true
    stopObserving()
    if (followFrame !== undefined) window.cancelAnimationFrame(followFrame)
    if (anchorRestoreFrame !== undefined) window.cancelAnimationFrame(anchorRestoreFrame)
    window.removeEventListener('resize', syncViewport)
    window.visualViewport?.removeEventListener('resize', syncViewport)
    window.visualViewport?.removeEventListener('scroll', syncViewport)
  })

  return {
    composerHeight,
    viewportHeight,
    viewportStyle,
    scrollToBottom,
    handleScroll,
    captureScrollAnchor,
    restoreScrollAnchor
  }
}
