import { useEffect, useRef, type RefObject } from 'react'
import { saveProgress } from '../api/progressApi'
import { SAVE_EVERY_MS, saveBody, worthSending, type ProgressTarget } from '../lib/progressMath'

// Keeps the backend told how far the user has watched (continue watching). The position goes while the movie plays, when it pauses or
// ends, and when the page is hidden or closed (the phone's browser may throw the page away then, so this is the save that matters).
// Failures are ignored: it is a convenience, and the next save tries again. Pass undefined to save nothing (a guest, a Watch Party room).
export function useSaveProgress(video: RefObject<HTMLVideoElement | null>, target: ProgressTarget | undefined) {
  // The last position sent, so the same place is not sent twice; a new episode starts again.
  const lastSent = useRef<number | null>(null)

  const providerKey = target?.providerKey
  const movieId = target?.movieId
  const episodeId = target?.episodeId
  const title = target?.title
  const originalTitle = target?.originalTitle ?? null
  const posterUrl = target?.posterUrl ?? null
  const episodeTitle = target?.episodeTitle ?? null

  useEffect(() => {
    const element = video.current
    if (!element || !providerKey || !movieId || !episodeId || !title) return
    const current: ProgressTarget = { providerKey, movieId, episodeId, title, originalTitle, posterUrl, episodeTitle }
    lastSent.current = null

    // The place is remembered as the video reports it, not read when it is needed: when the page goes, the stream is detached first
    // (useHls), and a detached video says 0.
    let positionMs = 0
    let durationMs = Number.NaN
    const remember = () => {
      positionMs = element.currentTime * 1000
      durationMs = element.duration * 1000
    }

    const send = (keepalive: boolean) => {
      if (!Number.isFinite(durationMs) || durationMs <= 0 || !worthSending(positionMs, lastSent.current)) return
      lastSent.current = positionMs
      saveProgress(saveBody(current, positionMs, durationMs), keepalive).catch(() => {})
    }

    const timer = window.setInterval(() => {
      if (!element.paused) send(false)
    }, SAVE_EVERY_MS)
    const onHide = () => {
      if (document.visibilityState === 'hidden') send(true)
    }
    const onPageHide = () => send(true)
    const remembered = ['timeupdate', 'durationchange', 'seeked']
    remembered.forEach((name) => element.addEventListener(name, remember))
    const onPause = () => {
      remember()
      send(false)
    }
    const onEnded = () => {
      remember()
      send(false)
    }
    element.addEventListener('pause', onPause)
    element.addEventListener('ended', onEnded)
    document.addEventListener('visibilitychange', onHide)
    window.addEventListener('pagehide', onPageHide)
    return () => {
      window.clearInterval(timer)
      remembered.forEach((name) => element.removeEventListener(name, remember))
      element.removeEventListener('pause', onPause)
      element.removeEventListener('ended', onEnded)
      document.removeEventListener('visibilitychange', onHide)
      window.removeEventListener('pagehide', onPageHide)
      // Leaving the page inside the app (another movie, the home page) is the last chance to keep the place.
      send(true)
    }
  }, [video, providerKey, movieId, episodeId, title, originalTitle, posterUrl, episodeTitle])
}
