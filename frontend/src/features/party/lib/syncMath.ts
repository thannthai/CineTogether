import type { Playback } from '../api/types'

// Playback timing (watch-party.md §6). The server's clock is the reference: `offsetMs` is how far it is ahead of this browser's clock.

// Called when a snapshot arrives. The server stamped it somewhere between our request and its answer, so the middle is the best guess.
export function clockOffsetMs(serverTimeMs: number, requestSentMs: number, answerReceivedMs: number): number {
  return serverTimeMs - (requestSentMs + answerReceivedMs) / 2
}

// Where the shared playback is at `nowMs` (this browser's clock): the reference position, plus the time gone by while it plays.
export function expectedPositionMs(playback: Pick<Playback, 'status' | 'positionMs' | 'referenceAt'>, nowMs: number, offsetMs: number): number {
  if (playback.status !== 'PLAYING') return playback.positionMs
  const elapsed = nowMs + offsetMs - Date.parse(playback.referenceAt)
  return playback.positionMs + Math.max(0, elapsed)
}

// How far off the video may be before it is moved (decision D5). It started at 1.5 s; with two real browsers a video that had just
// (re)loaded kept lagging by about a second, because that was allowed, while the measured drift of a video in step is under 10 ms.
export const DRIFT_THRESHOLD_MS = 1000
// Right after a command the position is the Host's own choice, so it is followed closely.
export const COMMAND_THRESHOLD_MS = 400
// For this long after a command, or after joining or pressing the screen that asks for a click, the video is held to the tight
// threshold: it needs a second or two to start, and in that time the room has moved on, so it is caught up quickly.
export const SETTLE_MS = 4000
// A video that has waited for data this long is stuck, not buffering: moving it is then the way out (it makes the player load elsewhere).
export const STALL_RESCUE_MS = 4000

export type SyncInput = {
  status: Playback['status']
  paused: boolean
  currentMs: number
  expectedMs: number
  // A command (a new version) has just arrived, rather than a routine look.
  fresh: boolean
  // The video cannot play ahead right now (loading or buffering): moving it would only restart the wait.
  stalled: boolean
  // How long it has been like that without a break.
  stalledForMs: number
  // The stream has loaded enough to be moved.
  ready: boolean
}

export type SyncAction = { play?: true; pause?: true; seekToMs?: number }

// What to do to the local video so it matches the room. Nothing while it is not ready; no seeking while it is stalled, unless it has
// been stalled so long that it is stuck; a viewer who is only a little behind is left alone, since a jump is worse than a small lag.
export function decideSync(input: SyncInput): SyncAction {
  if (!input.ready) return {}
  const action: SyncAction = {}
  const threshold = input.fresh ? COMMAND_THRESHOLD_MS : DRIFT_THRESHOLD_MS
  const target = Math.max(0, input.expectedMs)
  const mayMove = !input.stalled || input.stalledForMs >= STALL_RESCUE_MS
  if (mayMove && Math.abs(input.currentMs - target) > threshold) action.seekToMs = Math.round(target)
  if (input.status === 'PLAYING' && input.paused) action.play = true
  if (input.status === 'PAUSED' && !input.paused) action.pause = true
  return action
}
