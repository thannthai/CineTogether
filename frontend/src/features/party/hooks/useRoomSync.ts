import { useCallback, useEffect, useRef, useState, type RefObject } from 'react'
import type { PlayerApi } from '../../watch'
import type { Playback } from '../api/types'
import { decideSync, expectedPositionMs, SETTLE_MS } from '../lib/syncMath'

const LOOK_EVERY_MS = 1000

const debugOn = () => {
  try {
    return localStorage.getItem('debug-room-sync') === '1'
  } catch {
    return false
  }
}

// Keeps the local video in step with the room (watch-party.md §6.3): a new command is followed at once, and every second the video is
// looked at and moved only if it drifted too far. A browser may refuse to start a video nobody clicked: then `blocked` is true and the
// screen asks for one click, after which `resume` starts it.
export function useRoomSync(playback: Playback | null, clockOffsetMs: number, apiRef: RefObject<PlayerApi | null>) {
  const [blocked, setBlocked] = useState(false)
  // The video plays, but with the sound off because the browser would not play it with sound yet.
  const [autoMuted, setAutoMuted] = useState(false)
  const blockedRef = useRef(false)
  const latest = useRef({ playback, clockOffsetMs })
  const seenVersion = useRef<number | null>(null)
  // Since when the video has been waiting for data, without a break (null while it is not).
  const stalledSince = useRef<number | null>(null)
  // Until when the video is still settling after a command, joining, or the click that started it.
  const settleUntil = useRef(0)

  useEffect(() => {
    latest.current = { playback, clockOffsetMs }
  })

  const setBlockedBoth = useCallback((value: boolean) => {
    blockedRef.current = value
    setBlocked(value)
  }, [])

  const look = useCallback(
    (fresh: boolean) => {
      const api = apiRef.current
      const { playback: state, clockOffsetMs: offset } = latest.current
      if (!api || !state) return
      const stalled = api.stalled()
      if (!stalled) stalledSince.current = null
      else stalledSince.current ??= Date.now()
      const action = decideSync({
        status: state.status,
        paused: api.paused(),
        currentMs: api.currentMs(),
        expectedMs: expectedPositionMs(state, Date.now(), offset),
        fresh: fresh || Date.now() < settleUntil.current,
        stalled,
        stalledForMs: stalledSince.current === null ? 0 : Date.now() - stalledSince.current,
        ready: api.ready(),
      })
      // Diagnostics, off unless asked for: how far this video is from the room, to tune the thresholds with real numbers. Turn it on in
      // the browser console with  localStorage.setItem('debug-room-sync', '1')  and reload; off again with  localStorage.removeItem('debug-room-sync').
      if (import.meta.env.DEV && debugOn()) {
        const expectedMs = expectedPositionMs(state, Date.now(), offset)
        const driftMs = Math.round(api.currentMs() - expectedMs)
        if (fresh || action.seekToMs !== undefined || action.play || action.pause || Math.abs(driftMs) > 400) {
          console.info('[room-sync] ' + JSON.stringify({ fresh, status: state.status, v: state.version, driftMs, paused: api.paused(), stalled: api.stalled(), ready: api.ready(), blocked: blockedRef.current, action }))
        }
      }
      // While the browser waits for a click nothing plays, so there is nothing to keep in step: the click moves the video once.
      if (action.seekToMs !== undefined && !blockedRef.current) {
        api.seekMs(action.seekToMs)
        // Whatever the video does after a move is a new wait: it gets its own time before it is moved again.
        stalledSince.current = null
      }
      if (action.pause) api.pause()
      // While blocked the browser would refuse again each second: wait for the click.
      if (action.play && !blockedRef.current) {
        // With sound first; if the browser refuses, without sound (always allowed); only if that fails too, ask for a click.
        api
          .play()
          .catch(() => api.playMuted().then(() => setAutoMuted(true)))
          .catch(() => setBlockedBoth(true))
      }
      setAutoMuted(api.autoMuted())
    },
    [apiRef, setBlockedBoth],
  )

  // A new version is a command somebody just made.
  const version = playback?.version ?? null
  useEffect(() => {
    if (version === null) return
    const isNew = seenVersion.current !== version
    if (isNew) settleUntil.current = Date.now() + SETTLE_MS
    look(isNew)
    seenVersion.current = version
  }, [version, look])

  useEffect(() => {
    const timer = window.setInterval(() => look(false), LOOK_EVERY_MS)
    return () => window.clearInterval(timer)
  }, [look])

  // The click the browser asked for: go to where the room is now, then play.
  const resume = useCallback(() => {
    const api = apiRef.current
    const { playback: state, clockOffsetMs: offset } = latest.current
    if (!api || !state) return
    if (state.status !== 'PLAYING') {
      // The room was paused meanwhile: nothing to play, and the click is not needed any more.
      setBlockedBoth(false)
      return
    }
    settleUntil.current = Date.now() + SETTLE_MS
    api.seekMs(expectedPositionMs(state, Date.now(), offset))
    api.play().then(() => setBlockedBoth(false)).catch(() => {})
  }, [apiRef, setBlockedBoth])

  // The click that gives the sound back.
  const unmute = useCallback(() => {
    apiRef.current?.unmute()
    setAutoMuted(false)
  }, [apiRef])

  // A video that plays by itself again (the click was not needed after all) clears the notice.
  useEffect(() => {
    if (!blocked) return
    const timer = window.setInterval(() => {
      if (apiRef.current && !apiRef.current.paused()) setBlockedBoth(false)
    }, LOOK_EVERY_MS)
    return () => window.clearInterval(timer)
  }, [blocked, apiRef, setBlockedBoth])

  return { blocked, resume, autoMuted, unmute }
}
