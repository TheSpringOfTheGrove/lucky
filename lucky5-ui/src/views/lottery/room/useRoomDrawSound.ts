import { onBeforeUnmount, onMounted, watch, type Ref } from 'vue'
import drawSoundUrl from '@/assets/audio/lottery-draw.mp3'

type AudioWindow = Window & { webkitAudioContext?: typeof AudioContext }

export const useRoomDrawSound = (
  roomReady: Readonly<Ref<boolean>>,
  draw: Readonly<Ref<{ period: string; drawAt: number } | null>>,
  enabled: Readonly<Ref<boolean>>,
  roomNow: () => number
) => {
  let context: AudioContext | undefined
  let sound: Promise<AudioBuffer> | undefined
  let playing: AudioBufferSourceNode | undefined
  let latestPeriod: string | undefined
  let pendingPeriod = ''
  let resumedAt: number | undefined

  const getContext = () => {
    const AudioContextClass = window.AudioContext || (window as AudioWindow).webkitAudioContext
    if (AudioContextClass) context ||= new AudioContextClass()
    return context
  }

  const stopPlaying = () => {
    if (!playing) return
    playing.onended = null
    playing.stop()
    playing.disconnect()
    playing = undefined
  }

  const discardPendingSound = () => {
    pendingPeriod = ''
    stopPlaying()
  }

  const canPlay = () => enabled.value && document.visibilityState === 'visible'

  const playPendingSound = async () => {
    const nextPeriod = pendingPeriod
    if (!canPlay() || !nextPeriod) return

    try {
      const audio = getContext()
      if (audio?.state !== 'running') return
      sound ||= fetch(drawSoundUrl).then(async (response) => {
        if (!response.ok) throw new Error('开奖音频加载失败')
        return audio.decodeAudioData(await response.arrayBuffer())
      })
      const buffer = await sound
      if (!canPlay() || pendingPeriod !== nextPeriod || audio.state !== 'running') return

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
      pendingPeriod = ''
    } catch {
      sound = undefined
    }
  }

  const unlockSound = async () => {
    if (!canPlay()) return
    try {
      const audio = getContext()
      // Resume in the original click or keyboard interaction for browsers that block autoplay.
      if (audio && audio.state !== 'running') await audio.resume()
      await playPendingSound()
    } catch {
      // The current draw stays queued while the room is visible.
    }
  }

  const handleVisibilityChange = () => {
    discardPendingSound()
    if (document.visibilityState === 'visible') resumedAt = roomNow()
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
      // A result received after returning may belong to a draw that happened while hidden.
      if (canPlay() && (resumedAt === undefined || currentDraw.drawAt >= resumedAt)) {
        pendingPeriod = currentDraw.period
        void playPendingSound()
      }
    }
  })

  onMounted(() => {
    document.addEventListener('click', unlockSound, true)
    document.addEventListener('keydown', unlockSound, true)
    document.addEventListener('visibilitychange', handleVisibilityChange)
    window.addEventListener('pagehide', discardPendingSound)
    window.addEventListener('pageshow', handlePageShow)
  })

  onBeforeUnmount(() => {
    document.removeEventListener('click', unlockSound, true)
    document.removeEventListener('keydown', unlockSound, true)
    document.removeEventListener('visibilitychange', handleVisibilityChange)
    window.removeEventListener('pagehide', discardPendingSound)
    window.removeEventListener('pageshow', handlePageShow)
    discardPendingSound()
    if (context && context.state !== 'closed') void context.close().catch(() => undefined)
  })

  return unlockSound
}
