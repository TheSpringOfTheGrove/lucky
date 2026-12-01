const PHYSICAL_PHONE_CLASS = 'lucky-physical-phone'
const PHONE_SHORT_SIDE_MAX = 600

const PHONE_USER_AGENT = /Android.+Mobile|iPhone|iPod|IEMobile|Windows Phone|webOS/i

export const isPhysicalPhone = (): boolean => {
  if (typeof window === 'undefined' || typeof navigator === 'undefined') return false

  const hasTouch =
    navigator.maxTouchPoints > 0 || window.matchMedia?.('(any-pointer: coarse)').matches === true
  if (!hasTouch) return false

  const screenWidth = Number(window.screen?.width) || Number.POSITIVE_INFINITY
  const screenHeight = Number(window.screen?.height) || Number.POSITIVE_INFINITY
  const shortSide = Math.min(screenWidth, screenHeight)

  return shortSide <= PHONE_SHORT_SIDE_MAX || PHONE_USER_AGENT.test(navigator.userAgent)
}

export const syncPhysicalPhoneClass = (): boolean => {
  const physicalPhone = isPhysicalPhone()
  document.documentElement.classList.toggle(PHYSICAL_PHONE_CLASS, physicalPhone)
  return physicalPhone
}
