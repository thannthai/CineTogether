import { useCallback, useEffect, useEffectEvent, useRef, useState } from 'react'
import { fullscreenMethod } from '../lib/fullscreenSupport'
import { loadPrefs, savePrefs } from '../lib/playerPrefs'
import { seekTarget } from '../lib/playerTime'

// The same step as the skip buttons of the phone's own player (iPhone full screen).
export const SEEK_STEP = 10

// What iPhone Safari adds to a <video>; the TypeScript DOM types do not know it.
type IosVideo = {
  webkitEnterFullscreen?: () => void
  webkitExitFullscreen?: () => void
  webkitDisplayingFullscreen?: boolean
}

export type PlayerState = {
  playing: boolean
  time: number
  duration: number
  buffered: number
  volume: number
  muted: boolean
  rate: number
  fullscreen: boolean
  pip: boolean
}

const bufferedEnd = (video: HTMLVideoElement) => {
  const { buffered, currentTime } = video
  for (let i = 0; i < buffered.length; i++) {
    if (buffered.start(i) <= currentTime && currentTime <= buffered.end(i)) return buffered.end(i)
  }
  return currentTime
}

// Owns the refs of the player's <video> and container, mirrors the video into React state and gives the
// actions the controls need.
// In a Watch Party room the speed is always 1x (`inRoom`): the room's position runs at that pace for everybody, so a faster or slower video
// would drift from it and be pulled back every second. The speed chosen for Watch Alone is left as it was.
export function usePlayerState(onEnded: () => void, inRoom = false) {
  const video = useRef<HTMLVideoElement>(null)
  const container = useRef<HTMLDivElement>(null)
  // Always the latest callback, without making the listeners below start over when it changes.
  const handleEnded = useEffectEvent(onEnded)
  const [state, setState] = useState<PlayerState>({
    playing: false,
    time: 0,
    duration: NaN,
    buffered: 0,
    volume: 1,
    muted: false,
    rate: 1,
    fullscreen: false,
    pip: false,
  })

  useEffect(() => {
    const element = video.current
    if (!element) return

    // The volume and the speed chosen earlier carry over to the next episode.
    const prefs = loadPrefs()
    element.volume = prefs.volume
    element.muted = prefs.muted
    // Loading a stream resets the speed to the default one, so the default is set too.
    const rate = inRoom ? 1 : prefs.rate
    element.defaultPlaybackRate = rate
    element.playbackRate = rate

    const sync = () =>
      setState((previous) => ({
        ...previous,
        playing: !element.paused && !element.ended,
        time: element.currentTime,
        duration: element.duration,
        buffered: bufferedEnd(element),
        volume: element.volume,
        muted: element.muted,
        rate: element.playbackRate,
      }))
    // A silence the room forced on the video (autoplay refused) is not the viewer's choice, so it is not remembered.
    const remember = () => element.dataset.autoMuted !== '1' && savePrefs({ volume: element.volume, muted: element.muted, rate: inRoom ? prefs.rate : element.playbackRate })
    const setPip = (pip: boolean) => setState((previous) => ({ ...previous, pip }))
    const enterPip = () => setPip(true)
    const leavePip = () => setPip(false)
    const ended = () => {
      sync()
      handleEnded()
    }

    const events = ['play', 'pause', 'timeupdate', 'durationchange', 'loadedmetadata', 'progress', 'seeked', 'volumechange', 'ratechange']
    events.forEach((name) => element.addEventListener(name, sync))
    element.addEventListener('volumechange', remember)
    element.addEventListener('ratechange', remember)
    element.addEventListener('ended', ended)
    element.addEventListener('enterpictureinpicture', enterPip)
    element.addEventListener('leavepictureinpicture', leavePip)
    sync()
    return () => {
      events.forEach((name) => element.removeEventListener(name, sync))
      element.removeEventListener('volumechange', remember)
      element.removeEventListener('ratechange', remember)
      element.removeEventListener('ended', ended)
      element.removeEventListener('enterpictureinpicture', enterPip)
      element.removeEventListener('leavepictureinpicture', leavePip)
    }
  }, [video, inRoom])

  useEffect(() => {
    const element = video.current
    const onChange = () =>
      setState((previous) => ({ ...previous, fullscreen: document.fullscreenElement === container.current }))
    const iosBegin = () => setState((previous) => ({ ...previous, fullscreen: true }))
    const iosEnd = () => setState((previous) => ({ ...previous, fullscreen: false }))
    document.addEventListener('fullscreenchange', onChange)
    element?.addEventListener('webkitbeginfullscreen', iosBegin)
    element?.addEventListener('webkitendfullscreen', iosEnd)
    return () => {
      document.removeEventListener('fullscreenchange', onChange)
      element?.removeEventListener('webkitbeginfullscreen', iosBegin)
      element?.removeEventListener('webkitendfullscreen', iosEnd)
    }
  }, [container, video])

  const togglePlay = useCallback(() => {
    const element = video.current
    if (!element) return
    if (element.paused) void element.play().catch(() => {})
    else element.pause()
  }, [video])

  const seekBy = useCallback(
    (delta: number) => {
      const element = video.current
      if (element) element.currentTime = seekTarget(element.currentTime, delta, element.duration)
    },
    [video],
  )

  const seekTo = useCallback(
    (time: number) => {
      const element = video.current
      if (element) element.currentTime = time
    },
    [video],
  )

  const setVolume = useCallback(
    (volume: number) => {
      const element = video.current
      if (!element) return
      element.volume = volume
      element.muted = volume === 0
    },
    [video],
  )

  const toggleMute = useCallback(() => {
    const element = video.current
    if (element) element.muted = !element.muted
  }, [video])

  const setRate = useCallback(
    (rate: number) => {
      const element = video.current
      if (!element) return
      element.defaultPlaybackRate = rate
      element.playbackRate = rate
    },
    [video],
  )

  // The container goes full screen, not the <video>, so our controls stay on screen. iPhone Safari cannot do that:
  // there the <video> goes full screen with the phone's own player.
  const toggleFullscreen = useCallback(() => {
    const surface = container.current
    const element = video.current as (HTMLVideoElement & IosVideo) | null
    if (!surface || !element) return
    // The browser may refuse (no user gesture, or full screen turned off): the player simply stays as it is.
    switch (fullscreenMethod(surface, element)) {
      case 'container':
        if (document.fullscreenElement) void document.exitFullscreen().catch(() => {})
        else void surface.requestFullscreen().catch(() => {})
        break
      case 'video':
        if (element.webkitDisplayingFullscreen) element.webkitExitFullscreen?.()
        else element.webkitEnterFullscreen?.()
        break
    }
  }, [container, video])

  const togglePip = useCallback(() => {
    const element = video.current
    if (!element) return
    if (document.pictureInPictureElement) void document.exitPictureInPicture()
    else void element.requestPictureInPicture().catch(() => {})
  }, [video])

  return { video, container, state, togglePlay, seekBy, seekTo, setVolume, toggleMute, setRate, toggleFullscreen, togglePip }
}
