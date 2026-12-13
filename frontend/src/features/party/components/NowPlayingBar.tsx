import { Icon } from '../../../shared/ui/Icon'
import type { Episode } from '../../catalog'
import type { RoomMedia } from '../hooks/useRoomMedia'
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
  // My own camera and microphone; absent when the server has no media set up.
  media?: Pick<RoomMedia, 'status' | 'micOn' | 'camOn' | 'busy' | 'toggleMic' | 'toggleCamera'> | null
}

// One bar under the player: what is on, and the Host's "Đổi phim" (or "Chọn phim" while none is chosen).
export function NowPlayingBar({ title, subtitle, posterUrl, canChange, onChange, episodes, media }: Props) {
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
      {media && media.status !== 'unavailable' && (
        <div className="media-buttons" role="group" aria-label="Camera và micro của bạn">
          <button
            className={`media-btn ${media.micOn ? 'on' : ''}`}
            onClick={media.toggleMic}
            disabled={media.busy || media.status === 'connecting'}
            aria-pressed={media.micOn}
            aria-label={media.micOn ? 'Tắt micro' : 'Bật micro'}
            title={media.status === 'failed' ? 'Chưa vào được cuộc gọi. Bấm để thử lại.' : media.micOn ? 'Tắt micro' : 'Bật micro'}
          >
            <Icon name={media.micOn ? 'mic' : 'micOff'} size={18} />
          </button>
          <button
            className={`media-btn ${media.camOn ? 'on' : ''}`}
            onClick={media.toggleCamera}
            disabled={media.busy || media.status === 'connecting'}
            aria-pressed={media.camOn}
            aria-label={media.camOn ? 'Tắt camera' : 'Bật camera'}
            title={media.status === 'failed' ? 'Chưa vào được cuộc gọi. Bấm để thử lại.' : media.camOn ? 'Tắt camera' : 'Bật camera'}
          >
            <Icon name={media.camOn ? 'camera' : 'cameraOff'} size={18} />
          </button>
        </div>
      )}
      {canChange && (
        <button className="btn secondary" onClick={onChange}>
          <Icon name="swap" size={16} /> Đổi phim
        </button>
      )}
    </div>
  )
}
