import { useEffect, type RefObject } from 'react'
import { sendViewing } from '../api/viewingApi'
import { createPlayClock, viewingBody, type ViewingTarget } from '../lib/playClock'

// A report is made this often while the video plays.
const REPORT_EVERY_MS = 10_000

// Tells the backend how long the video has really played (watch time, streaks, and the people who have seen the movie). The clock follows
// the events of the video: it runs while the video plays and stops when it pauses, waits for data, seeks or ends. Failures are ignored: it
// is a statistic, and the next report tries again. Pass undefined to report nothing (a guest, a Watch Party room).
export function useViewing(video: RefObject<HTMLVideoElement | null>, target: ViewingTarget | undefined) {
  const providerKey = target?.providerKey
  const movieId = target?.movieId
  const title = target?.title
  const originalTitle = target?.originalTitle ?? null
  const posterUrl = target?.posterUrl ?? null
  const releaseYear = target?.releaseYear ?? null
  const type = target?.type

  useEffect(() => {
    const element = video.current
    if (!element || !providerKey || !movieId || !title || !type) return
    const current: ViewingTarget = { providerKey, movieId, title, originalTitle, posterUrl, releaseYear, type }
    const clock = createPlayClock()

    const start = () => clock.start(performance.now())
    const stop = () => clock.stop(performance.now())
    const report = (keepalive: boolean) => {
      const { seconds, sessionSeconds } = clock.take(performance.now())
      if (seconds > 0) sendViewing(viewingBody(current, seconds, sessionSeconds), keepalive).catch(() => {})
    }

    const stops = ['pause', 'waiting', 'seeking', 'ended', 'emptied', 'error']
    element.addEventListener('playing', start)
    stops.forEach((name) => element.addEventListener(name, stop))
    // Already playing when the page starts to listen (the video can begin before this effect runs).
    if (!element.paused && !element.ended && element.readyState >= 3) start()

    const timer = window.setInterval(() => report(false), REPORT_EVERY_MS)
    const onHide = () => {
      if (document.visibilityState === 'hidden') report(true)
    }
    const onPageHide = () => report(true)
    document.addEventListener('visibilitychange', onHide)
    window.addEventListener('pagehide', onPageHide)
    return () => {
      window.clearInterval(timer)
      element.removeEventListener('playing', start)
      stops.forEach((name) => element.removeEventListener(name, stop))
      document.removeEventListener('visibilitychange', onHide)
      window.removeEventListener('pagehide', onPageHide)
      // Leaving the page inside the app: what has played since the last report is not lost.
      stop()
      report(true)
    }
  }, [video, providerKey, movieId, title, originalTitle, posterUrl, releaseYear, type])
}
