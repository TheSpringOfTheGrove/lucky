import type { AmountReviewNoticeType } from './amountReviewNotices'
import topUpAudioUrl from '@/assets/audio/lottery/shangfen.mp3'
import withdrawAudioUrl from '@/assets/audio/lottery/xiafen.mp3'

type AmountAlertWindow = typeof window & {
  webkitAudioContext?: typeof AudioContext
  __lucky5AmountReviewAudioContext?: AudioContext
}

const alertAudios: Partial<Record<AmountReviewNoticeType, HTMLAudioElement>> = {}
const decodedAudios: Partial<Record<AmountReviewNoticeType, AudioBuffer>> = {}

const getAudioContext = () => {
  const alertWindow = window as AmountAlertWindow
  const AudioContextClass = window.AudioContext || alertWindow.webkitAudioContext
  if (!AudioContextClass) return undefined
  alertWindow.__lucky5AmountReviewAudioContext ||= new AudioContextClass()
  return alertWindow.__lucky5AmountReviewAudioContext
}

export const unlockAmountReviewAlertAudio = async () => {
  const audioContext = getAudioContext()
  if (!audioContext) return false
  try {
    if (audioContext.state === 'suspended') await audioContext.resume()
    return audioContext.state === 'running'
  } catch {
    return false
  }
}

const playDecodedAudio = async (type: AmountReviewNoticeType, audioUrl: string) => {
  const unlocked = await unlockAmountReviewAlertAudio()
  const audioContext = getAudioContext()
  if (!unlocked || !audioContext) throw new Error('Web Audio playback is blocked')

  let audioBuffer = decodedAudios[type]
  if (!audioBuffer) {
    const response = await fetch(audioUrl, { cache: 'force-cache' })
    if (!response.ok) throw new Error(`Audio request failed: ${response.status}`)
    audioBuffer = await audioContext.decodeAudioData(await response.arrayBuffer())
    decodedAudios[type] = audioBuffer
  }

  const source = audioContext.createBufferSource()
  const gain = audioContext.createGain()
  source.buffer = audioBuffer
  gain.gain.value = 1
  source.connect(gain)
  gain.connect(audioContext.destination)
  source.start()
}

export const playAmountReviewAlert = async (type: AmountReviewNoticeType) => {
  const audioUrl = type === '上分' ? topUpAudioUrl : withdrawAudioUrl
  try {
    await playDecodedAudio(type, audioUrl)
    return
  } catch {
    const alertAudio = (alertAudios[type] ||= new Audio(audioUrl))
    alertAudio.pause()
    alertAudio.currentTime = 0
    alertAudio.muted = false
    alertAudio.volume = 1
    alertAudio.playbackRate = 1
    await alertAudio.play()
  }
}

export const vibrateForAmountReview = (type: AmountReviewNoticeType) => {
  if (!('vibrate' in navigator)) return false
  const pattern = type === '上分' ? [140, 70, 140, 70, 140] : [260, 100, 120]
  return navigator.vibrate(pattern)
}
