import { useEffect, useRef, useState } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import { formatClock, type RoomRole, type RoomState } from '../lib/roomView'
import { ROOM, type SampleMovie } from '../lib/mockRoom'

type Props = {
  movie: SampleMovie
  episode: number | null
  role: RoomRole
  state: RoomState
}

// A picture of the player, not the real one: there is no stream. Only the Host can play, pause or seek, as in the
// protocol (PLAYBACK_COMMAND is Host-only); everyone can change their own volume and go full screen.
export function RoomPlayer({ movie, episode, role, state }: Props) {
  const box = useRef<HTMLDivElement>(null)
  const [playing, setPlaying] = useState(true)
  const [seconds, setSeconds] = useState(1260)
  const [muted, setMuted] = useState(false)
  const isHost = role === 'host'
  const loading = state === 'loading'

  useEffect(() => {
    if (!playing || loading) return
    const timer = window.setInterval(() => setSeconds((s) => Math.min(ROOM.durationSeconds, s + 1)), 1000)
    return () => window.clearInterval(timer)
  }, [playing, loading])

  const fullscreen = () => {
    try {
      if (document.fullscreenElement) void document.exitFullscreen()
      else void box.current?.requestFullscreen()
    } catch {
      // Full screen can be refused; nothing to show for a sample.
    }
  }

  return (
    <div ref={box} className={`room-screen party-tone-${movie.tone}`}>
      <div className="screen-art" aria-hidden="true">
        <strong>{movie.title}</strong>
        {episode && <span>Tập {episode}</span>}
      </div>

      {loading ? (
        <div className="screen-overlay">
          <span className="party-spinner" aria-hidden="true" />
          <p>Đang tải phim…</p>
        </div>
      ) : state === 'syncing' ? (
        <span className="sync-pill syncing" role="status">
          <span className="sync-dot" aria-hidden="true" /> Đang đồng bộ với phòng…
        </span>
      ) : null}

      <div className="screen-controls">
        <div className="screen-seek" aria-label="Tiến trình phim">
          <span style={{ width: `${(seconds / ROOM.durationSeconds) * 100}%` }} />
        </div>
        <div className="screen-row">
          {isHost ? (
            <>
              <button className="icon-btn on-dark" aria-label={playing ? 'Tạm dừng' : 'Phát'} onClick={() => setPlaying((p) => !p)}>
                <Icon name={playing ? 'pause' : 'play'} size={20} />
              </button>
              <button className="icon-btn on-dark" aria-label="Lùi 10 giây" onClick={() => setSeconds((s) => Math.max(0, s - 10))}>
                <Icon name="rewind" size={20} />
              </button>
              <button
                className="icon-btn on-dark"
                aria-label="Tiến 10 giây"
                onClick={() => setSeconds((s) => Math.min(ROOM.durationSeconds, s + 10))}
              >
                <Icon name="forward" size={20} />
              </button>
            </>
          ) : (
            <span className="screen-lock" title="Chỉ Host điều khiển phát phim">
              Host đang điều khiển
            </span>
          )}
          <button className="icon-btn on-dark" aria-label={muted ? 'Bật tiếng phim' : 'Tắt tiếng phim'} onClick={() => setMuted((m) => !m)}>
            <Icon name={muted ? 'mute' : 'volume'} size={20} />
          </button>
          <span className="screen-time">
            {formatClock(seconds)} / {formatClock(ROOM.durationSeconds)}
          </span>
          <button className="icon-btn on-dark push" aria-label="Toàn màn hình" onClick={fullscreen}>
            <Icon name="expand" size={20} />
          </button>
        </div>
      </div>
    </div>
  )
}
