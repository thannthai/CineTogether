import { useEffect, useRef, useState, type KeyboardEvent } from 'react'
import { seekTarget } from '../lib/playerTime'
import { loadPrefs } from '../lib/playerPrefs'
import type { RoomControl } from '../lib/roomControl'
import { PlayerControls, type EpisodeNav } from './PlayerControls'
import { SEEK_STEP, usePlayerState } from '../hooks/usePlayerState'
import { useHls } from '../hooks/useHls'
import { useVideoTaps } from '../hooks/useVideoTaps'
import { useSaveProgress, type ProgressTarget } from '../../progress'
import { useViewing, type ViewingTarget } from '../../viewing'

const IDLE_MS = 2500

type Props = {
  url: string
  poster?: string | null
  onFailure: () => void
  // Null for a single movie. `next` also runs when an episode ends.
  episodeNav: EpisodeNav | null
  // Set inside a Watch Party room: the room decides what plays, and only the Host can control it.
  room?: RoomControl
  // Watch Alone: the movie to keep the place of (continue watching), and where to start (seconds). Not used in a room.
  tracking?: { target: ProgressTarget; viewing: ViewingTarget; startAt?: number }
}

export function Player({ url, poster, onFailure, episodeNav, room, tracking }: Props) {
  const [native, setNative] = useState(false)
  const [awake, setAwake] = useState(true)
  const [menuOpen, setMenuOpen] = useState(false)
  const idleTimer = useRef(0)

  const player = usePlayerState(() => (room ? undefined : episodeNav?.next?.()), room !== undefined)
  const { state, container, video } = player
  useHls(video, url, { onFailure, onNative: () => setNative(true) }, tracking?.startAt)
  useSaveProgress(video, room ? undefined : tracking?.target)
  // The same movie, told another way: how long the video really plays (watch time, streaks, the people who have seen the movie).
  useViewing(video, room ? undefined : tracking?.viewing)

  // In a room the Host's controls move the video at once and tell the room; a viewer's play, pause and seek do nothing.
  const seekTimer = useRef(0)
  useEffect(() => () => window.clearTimeout(seekTimer.current), [])
  // A drag on the progress bar makes many seeks: only the last one is told to the room.
  const announceSeek = (seconds: number) => {
    window.clearTimeout(seekTimer.current)
    seekTimer.current = window.setTimeout(() => room?.onCommand({ action: 'SEEK', positionMs: Math.round(seconds * 1000) }), 250)
  }
  const roomTogglePlay = () => {
    const media = video.current
    if (!room?.canControl || !media) return
    const wasPaused = media.paused
    if (wasPaused) void media.play().catch(() => {})
    else media.pause()
    room.onCommand({ action: wasPaused ? 'PLAY' : 'PAUSE', positionMs: Math.round(media.currentTime * 1000) })
  }
  const roomSeekTo = (time: number) => {
    if (!room?.canControl) return
    player.seekTo(time)
    announceSeek(time)
  }
  const roomSeekBy = (delta: number) => {
    const media = video.current
    if (media) roomSeekTo(seekTarget(media.currentTime, delta, media.duration))
  }
  const controls = room
    ? { togglePlay: roomTogglePlay, seekBy: roomSeekBy, seekTo: roomSeekTo }
    : { togglePlay: player.togglePlay, seekBy: player.seekBy, seekTo: player.seekTo }

  // What the room may do to the video.
  const onApi = room?.onApi
  useEffect(() => {
    if (!onApi) return
    onApi({
      currentMs: () => (video.current?.currentTime ?? 0) * 1000,
      paused: () => video.current?.paused ?? true,
      ready: () => (video.current?.readyState ?? 0) >= 1,
      stalled: () => (video.current?.readyState ?? 0) < 3,
      play: () => video.current?.play() ?? Promise.resolve(),
      pause: () => video.current?.pause(),
      playMuted: () => {
        const media = video.current
        if (!media) return Promise.resolve()
        // The mark keeps this forced silence from being saved as the viewer's own choice of volume.
        media.dataset.autoMuted = '1'
        media.muted = true
        return media.play().catch((error: unknown) => {
          delete media.dataset.autoMuted
          media.muted = loadPrefs().muted
          throw error
        })
      },
      autoMuted: () => {
        const media = video.current
        if (!media) return false
        // The viewer turned the sound on themself (the volume button): it is theirs from then on.
        if (media.dataset.autoMuted && !media.muted) delete media.dataset.autoMuted
        return media.dataset.autoMuted === '1'
      },
      unmute: () => {
        const media = video.current
        if (!media) return
        delete media.dataset.autoMuted
        media.muted = loadPrefs().muted
      },
      seekMs: (ms) => {
        if (video.current) video.current.currentTime = ms / 1000
      },
    })
    return () => onApi(null)
  }, [onApi, video])

  const taps = useVideoTaps({
    togglePlay: controls.togglePlay,
    skip: (direction) => controls.seekBy(direction * SEEK_STEP),
    toggleFullscreen: player.toggleFullscreen,
  })

  const wake = () => {
    setAwake(true)
    window.clearTimeout(idleTimer.current)
    idleTimer.current = window.setTimeout(() => setAwake(false), IDLE_MS)
  }
  useEffect(() => {
    container.current?.focus({ preventScroll: true })
    return () => window.clearTimeout(idleTimer.current)
  }, [container])

  // The controls stay while paused or while a menu is open; they hide after a pause in activity.
  const visible = awake || !state.playing || menuOpen

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (event.metaKey || event.ctrlKey || event.altKey) return
    const target = event.target as HTMLElement
    // On the volume slider the arrows change the volume; on a button Space presses the button.
    if (target.matches('input[aria-label="Âm lượng"]')) return
    if (event.key === ' ' && target.closest('button')) return
    const handled = {
      ' ': controls.togglePlay,
      k: controls.togglePlay,
      arrowleft: () => controls.seekBy(-SEEK_STEP),
      arrowright: () => controls.seekBy(SEEK_STEP),
      m: player.toggleMute,
      f: player.toggleFullscreen,
    }[event.key.toLowerCase()]
    if (!handled) return
    event.preventDefault()
    handled()
    wake()
  }

  return (
    <div
      ref={container}
      className={`player-surface ${visible ? '' : 'idle'}`}
      tabIndex={0}
      onKeyDown={onKeyDown}
      onMouseMove={wake}
      onTouchStart={wake}
    >
      <video
        ref={video}
        className="player-video"
        autoPlay={!room}
        playsInline
        controls={native}
        poster={poster ?? undefined}
        onPointerDown={native ? undefined : taps.handlers.onPointerDown}
        onClick={native ? undefined : taps.handlers.onClick}
        onDoubleClick={native ? undefined : taps.handlers.onDoubleClick}
        onError={onFailure}
      />
      {taps.flash && (
        <div key={taps.flash.id} className={`skip-flash ${taps.flash.side}`} aria-hidden="true">
          {taps.flash.side === 'left' ? '−' : '+'}
          {SEEK_STEP} giây
        </div>
      )}
      {!native && (
        <PlayerControls
          state={state}
          onTogglePlay={controls.togglePlay}
          onSeekBy={controls.seekBy}
          onSeekTo={controls.seekTo}
          onVolume={player.setVolume}
          onToggleMute={player.toggleMute}
          onRate={player.setRate}
          onTogglePip={player.togglePip}
          onToggleFullscreen={player.toggleFullscreen}
          episodeNav={room ? null : episodeNav}
          locked={room ? !room.canControl : false}
          inRoom={room !== undefined}
          onMenuChange={setMenuOpen}
        />
      )}
    </div>
  )
}
