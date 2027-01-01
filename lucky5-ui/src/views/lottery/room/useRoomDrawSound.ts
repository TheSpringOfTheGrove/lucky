import { onBeforeUnmount, onMounted, watch, type Ref } from 'vue'
import drawSoundUrl from '@/assets/audio/lottery-draw.mp3'

type AudioWindow = Window & { webkitAudioContext?: typeof AudioContext }
type DrawSoundCue = { expiresAt: number }

const DRAW_SOUND_RETRY_MS = 15_000

export const useRoomDrawSound = (
  roomReady: Readonly<Ref<boolean>>,
  draw: Readonly<Ref<{ period: string; drawAt: number; currentIssue: boolean } | null>>,
  enabled: Readonly<Ref<boolean>>,
  roomNow: () => number
) => {
  let context: AudioContext | undefined
  let sound: Promise<AudioBuffer> | undefined
  let playing: AudioBufferSourceNode | undefined
  let media: HTMLAudioElement | undefined
  let latestPeriod: string | undefined
  let pending: DrawSoundCue | undefined
  let attempting: DrawSoundCue | undefined
  let resumedAt: number | undefined

  const getContext = () => {
    const AudioContextClass = window.AudioContext || (window as AudioWindow).webkitAudioContext
    if (AudioContextClass) context ||= new AudioContextClass()
    return context
  }

  const stopPlaying = () => {
    media?.pause()
    if (!playing) return
    playing.onended = null
    playing.stop()
    playing.disconnect()
    playing = undefined
  }

  const discardPendingSound = () => {
    pending = undefined
    attempting = undefined
    stopPlaying()
  }

  const canPlay = () => enabled.value && document.visibilityState === 'visible'
  const isCurrentCue = (cue: DrawSoundCue) =>
    canPlay() && pending === cue && Date.now() < cue.expiresAt

  const playWithWebAudio = async (cue: DrawSoundCue, audio: AudioContext) => {
    try {
      sound ||= fetch(drawSoundUrl).then(async (response) => {
        if (!response.ok) throw new Error('开奖音频加载失败')
        return audio.decodeAudioData(await response.arrayBuffer())
      })
      const buffer = await sound
      if (!isCurrentCue(cue) || audio.state !== 'running') return false

      stopPlaying()
      const source = audio.createBufferSource()
      source.buffer = buffer
      source.connect(audio.destination)
      source.onended = () => {
        source.disconnect()
        if (playing === source) playing = undefined
      }
      source.start()
      playing = source
      return true
    } catch {
      sound = undefined
      return false
    }
  }

  const playPendingSound = async () => {
    const cue = pending
    if (!cue || !isCurrentCue(cue) || attempting === cue) return

    attempting = cue
    try {
      if (context?.state === 'running' && (await playWithWebAudio(cue, context))) {
        if (pending === cue) pending = undefined
        return
      }
      if (!isCurrentCue(cue)) return

      // Native media can play in browsers that cannot resume or decode Web Audio.
      stopPlaying()
      media ||= new Audio(drawSoundUrl)
      media.currentTime = 0
      await media.play()
      if (isCurrentCue(cue)) pending = undefined
      else if (attempting === cue) media.pause()
    } catch {
      // Keep a fresh cue available for a direct tap if autoplay is denied.
    } finally {
      if (attempting === cue) attempting = undefined
    }
  }

  const unlockSound = () => {
    if (!canPlay()) return
    try {
      const audio = getContext()
      if (audio && audio.state !== 'running') {
        // Start the resume inside the gesture and retry once the browser accepts it.
        void audio.resume().then(playPendingSound, () => undefined)
      }
    } catch {
      // Native media remains available if AudioContext could not be created.
    }
    void playPendingSound()
  }

  const handleVisibilityChange = () => {
    discardPendingSound()
    if (document.visibilityState === 'visible') {
      resumedAt = roomNow()
      if (context) unlockSound()
    }
  }

  const handlePageShow = (event: PageTransitionEvent) => {
    if (event.persisted) handleVisibilityChange()
  }

  watch([roomReady, draw, enabled], ([ready, currentDraw, soundEnabled]) => {
    if (!ready || !soundEnabled) discardPendingSound()

    if (!ready) {
      latestPeriod = undefined
    } else if (latestPeriod === undefined) {
      // Use the first room snapshot as a baseline without replaying history.
      latestPeriod = currentDraw?.period ?? ''
    } else if (currentDraw && currentDraw.period > latestPeriod) {
      latestPeriod = currentDraw.period
      const drawnInForeground = resumedAt === undefined || currentDraw.drawAt >= resumedAt
      const currentDrawJustFinished =
        currentDraw.currentIssue && roomNow() - currentDraw.drawAt <= DRAW_SOUND_RETRY_MS
      // A result arriving as the room finishes the current issue can still be announced on return.
      if (canPlay() && (drawnInForeground || currentDrawJustFinished)) {
        pending = { expiresAt: Date.now() + DRAW_SOUND_RETRY_MS }
        void playPendingSound()
      }
    }
  })

  onMounted(() => {
    document.addEventListener('click', unlockSound, true)
    document.addEventListener('keydown', unlockSound, true)
    document.addEventListener('touchend', unlockSound, { capture: true, passive: true })
    document.addEventListener('visibilitychange', handleVisibilityChange)
    window.addEventListener('pagehide', discardPendingSound)
    window.addEventListener('pageshow', handlePageShow)
  })

  onBeforeUnmount(() => {
    document.removeEventListener('click', unlockSound, true)
    document.removeEventListener('keydown', unlockSound, true)
    document.removeEventListener('touchend', unlockSound, true)
    document.removeEventListener('visibilitychange', handleVisibilityChange)
    window.removeEventListener('pagehide', discardPendingSound)
    window.removeEventListener('pageshow', handlePageShow)
    discardPendingSound()
    if (context && context.state !== 'closed') void context.close().catch(() => undefined)
  })

  return unlockSound
}
