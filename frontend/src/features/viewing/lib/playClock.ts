// Watch time (docs/design/api.md §2.6): the time the video really plays, counted from the events of the video and not from its position, so
// seeking adds nothing (the time of a seek is not playing, and the distance it covers is never measured).

// A report is made every few seconds; a gap longer than this between two moments the clock was looked at is a page that was frozen (a closed
// laptop, a tab put to sleep) and not time of watching, so only this much of it counts.
const MAX_GAP_MS = 15_000

export type PlayClock = {
  /** The video plays (or plays again). Ignored while it is already playing. */
  start: (nowMs: number) => void
  /** The video pauses, waits for data, seeks, ends, or goes. Ignored while it is not playing. */
  stop: (nowMs: number) => void
  /** The whole seconds played since the last take, and the whole seconds played in all; the part of a second is kept for the next take. */
  take: (nowMs: number) => { seconds: number; sessionSeconds: number }
}

export function createPlayClock(): PlayClock {
  let since: number | null = null
  let pendingMs = 0
  let totalMs = 0

  // What has played since `since` is added to what waits to be reported.
  const settle = (nowMs: number) => {
    if (since === null) return
    const played = Math.min(Math.max(0, nowMs - since), MAX_GAP_MS)
    pendingMs += played
    totalMs += played
  }

  return {
    start(nowMs) {
      if (since === null) since = nowMs
    },
    stop(nowMs) {
      if (since === null) return
      settle(nowMs)
      since = null
    },
    take(nowMs) {
      if (since !== null) {
        settle(nowMs)
        since = nowMs
      }
      const seconds = Math.floor(pendingMs / 1000)
      pendingMs -= seconds * 1000
      return { seconds, sessionSeconds: Math.floor(totalMs / 1000) }
    },
  }
}

// What the page knows about the movie it plays; shown to everybody in the list of the most watched, so it is cut to what the backend accepts.
export type ViewingTarget = {
  providerKey: string
  movieId: string
  title: string
  originalTitle: string | null
  posterUrl: string | null
  releaseYear: number | null
  type: 'MOVIE' | 'SERIES'
}

export type ViewingBody = ViewingTarget & { seconds: number; sessionSeconds: number }

const cut = (text: string | null, max: number) => (text === null ? null : [...text].slice(0, max).join(''))

export function viewingBody(target: ViewingTarget, seconds: number, sessionSeconds: number): ViewingBody {
  return {
    providerKey: target.providerKey,
    movieId: target.movieId,
    title: cut(target.title, 300) ?? '',
    originalTitle: cut(target.originalTitle, 300),
    posterUrl: target.posterUrl && target.posterUrl.startsWith('https://') && target.posterUrl.length <= 1000 ? target.posterUrl : null,
    releaseYear: target.releaseYear,
    type: target.type,
    seconds,
    sessionSeconds,
  }
}
