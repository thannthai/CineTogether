import type { ReactNode } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import { ROOM, type SampleMovie } from '../lib/mockRoom'
import { formatDuration } from '../lib/roomView'

type Props = {
  movie: SampleMovie
  episode: number | null
  // Only the Host can change the movie.
  canChange: boolean
  onChange: () => void
  children: ReactNode
}

// One bar under the player: what is on, the Host's "Đổi phim", and the member's own camera and microphone.
export function NowPlayingBar({ movie, episode, canChange, onChange, children }: Props) {
  const last = episode ? `Tập ${episode}` : formatDuration(ROOM.durationSeconds)
  return (
    <div className="now-bar">
      <span className={`now-poster party-tone-${movie.tone}`} aria-hidden="true">
        {movie.title.charAt(0)}
      </span>
      <div className="now-info">
        <span className="now-eyebrow">Đang chiếu</span>
        <h2>{movie.title}</h2>
        <p>
          {movie.year} · {movie.genre} · {last}
        </p>
      </div>
      {canChange && (
        <button className="btn secondary" onClick={onChange}>
          <Icon name="swap" size={16} /> Đổi phim
        </button>
      )}
      <span className="now-sep" aria-hidden="true" />
      {children}
    </div>
  )
}
