import { Icon } from '../../../shared/ui/Icon'
import type { Episode } from '../../catalog'
import { EpisodePicker } from './EpisodePicker'

type Props = {
  title: string
  subtitle: string
  posterUrl: string | null
  // Only the Host can change the movie.
  canChange: boolean
  onChange: () => void
  // For a series the Host can change the episode here.
  episodes?: { list: Episode[]; currentId: string | null; onPick: (episodeId: string) => void } | null
}

// One bar under the player: what is on, and the Host's "Đổi phim" (or "Chọn phim" while none is chosen).
export function NowPlayingBar({ title, subtitle, posterUrl, canChange, onChange, episodes }: Props) {
  return (
    <div className="now-bar">
      <span className="now-poster" aria-hidden="true">
        {posterUrl ? <img src={posterUrl} alt="" /> : title.charAt(0)}
      </span>
      <div className="now-info">
        <span className="now-eyebrow">Đang chiếu</span>
        <h2>{title}</h2>
        {subtitle && <p>{subtitle}</p>}
      </div>
      {canChange && episodes && episodes.list.length > 1 && <EpisodePicker episodes={episodes.list} currentId={episodes.currentId} onPick={episodes.onPick} />}
      {canChange && (
        <button className="btn secondary" onClick={onChange}>
          <Icon name="swap" size={16} /> Đổi phim
        </button>
      )}
    </div>
  )
}
