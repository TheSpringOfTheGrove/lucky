import { onBeforeUnmount, onMounted, watch, type Ref } from 'vue'
import drawSoundUrl from '@/assets/audio/lottery-draw.mp3'

type AudioWindow = Window & { webkitAudioContext?: typeof AudioContext }

export const useRoomDrawSound = (roomReady: Readonly<Ref<boolean>>, period: Readonly<Ref<string>>) => {
  let context: AudioContext | undefined
  let sound: Promise<AudioBuffer> | undefined
  let playing: AudioBufferSourceNode | undefined
  let latestPeriod: string | undefined
  let pendingPeriod = ''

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

  const playPendingSound = async () => {
    const nextPeriod = pendingPeriod
    if (!nextPeriod) return

    try {
      const audio = getContext()
      if (audio?.state !== 'running') return
      sound ||= fetch(drawSoundUrl).then(async (response) => {
        if (!response.ok) throw new Error('开奖音频加载失败')
        return audio.decodeAudioData(await response.arrayBuffer())
      })
      const buffer = await sound
      if (pendingPeriod !== nextPeriod || audio.state !== 'running') return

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
    try {
      const audio = getContext()
      // Resume in the original click or keyboard interaction for browsers that block autoplay.
      if (audio && audio.state !== 'running') await audio.resume()
      await playPendingSound()
    } catch {
      // The newest draw stays queued for the next interaction.
    }
  }

  watch([roomReady, period], ([ready, currentPeriod]) => {
    if (!ready) {
      latestPeriod = undefined
      pendingPeriod = ''
      stopPlaying()
    } else if (latestPeriod === undefined) {
      // Use the first room snapshot as a baseline without replaying history.
      latestPeriod = currentPeriod
    } else if (currentPeriod && currentPeriod > latestPeriod) {
      latestPeriod = currentPeriod
      pendingPeriod = currentPeriod
      void playPendingSound()
    }
  })

  onMounted(() => {
    document.addEventListener('click', unlockSound, true)
    document.addEventListener('keydown', unlockSound, true)
  })

  onBeforeUnmount(() => {
    document.removeEventListener('click', unlockSound, true)
    document.removeEventListener('keydown', unlockSound, true)
    pendingPeriod = ''
    stopPlaying()
    if (context && context.state !== 'closed') void context.close().catch(() => undefined)
  })
}
