// Continue watching (docs/design/api.md §2.5): the rules of the page that decide what is worth sending and how to show it.

// The backend does not remember the first seconds of a movie (watchprogress ProgressRules), so they are not even sent.
export const MIN_POSITION_MS = 30_000
// While a movie plays its position is sent this often; it is also sent when the video pauses, ends, or the page is hidden.
export const SAVE_EVERY_MS = 10_000
// A position that moved less than this since the last send is not sent again.
const MIN_MOVE_MS = 2_000

export function worthSending(positionMs: number, lastSentMs: number | null): boolean {
  if (positionMs < MIN_POSITION_MS) return false
  return lastSentMs === null || Math.abs(positionMs - lastSentMs) >= MIN_MOVE_MS
}

// The share of the movie watched, a whole number from 0 to 100; 0 while the duration is not known.
export function progressPercent(positionMs: number, durationMs: number): number {
  if (!Number.isFinite(durationMs) || durationMs <= 0) return 0
  return Math.min(100, Math.max(0, Math.round((positionMs / durationMs) * 100)))
}

// "4:45", "1:37:05": the way the player writes the time (the part of a second is cut, not rounded), so the card and the player agree.
export function clockLabel(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000))
  const hours = Math.floor(total / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  const seconds = String(total % 60).padStart(2, '0')
  return hours > 0 ? `${hours}:${String(minutes).padStart(2, '0')}:${seconds}` : `${minutes}:${seconds}`
}

// Where to start a movie: the saved position, when it is the same episode; otherwise from the beginning (undefined).
export function resumeSeconds(saved: { episodeId: string; positionMs: number } | null, episodeId: string): number | undefined {
  return saved && saved.episodeId === episodeId && saved.positionMs > 0 ? saved.positionMs / 1000 : undefined
}

// What the page knows about the movie it plays, kept with the position so the list needs no other call.
export type ProgressTarget = {
  providerKey: string
  movieId: string
  episodeId: string
  title: string
  originalTitle: string | null
  posterUrl: string | null
  episodeTitle: string | null
}

export type SaveBody = ProgressTarget & { positionMs: number; durationMs: number }

const cut = (text: string | null, max: number) => (text === null ? null : [...text].slice(0, max).join(''))

// The request body: texts cut to the length the backend accepts, a poster only when it is an https link, and a position never past the end.
export function saveBody(target: ProgressTarget, positionMs: number, durationMs: number): SaveBody {
  const duration = Math.round(durationMs)
  return {
    ...target,
    title: cut(target.title, 300) ?? '',
    originalTitle: cut(target.originalTitle, 300),
    episodeTitle: cut(target.episodeTitle, 200),
    posterUrl: target.posterUrl && target.posterUrl.startsWith('https://') && target.posterUrl.length <= 1000 ? target.posterUrl : null,
    positionMs: Math.min(Math.round(positionMs), duration),
    durationMs: duration,
  }
}
