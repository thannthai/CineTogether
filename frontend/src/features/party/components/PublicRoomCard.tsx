import { useAsync } from '../../../shared/lib/useAsync'
import { Icon } from '../../../shared/ui/Icon'
import { getMovieCached } from '../../catalog'
import type { PublicRoom } from '../api/types'
import { joinNote, roomTitle } from '../lib/roomText'

// One public room in the list: the movie it plays (from the catalog), the Host and how full it is. The list holds only the movie's ids,
// so the title and the images are asked of the catalog; if that fails the card simply has no picture.
export function PublicRoomCard({ room, onOpen }: { room: PublicRoom; onOpen: () => void }) {
  const selection = room.selection
  const movie = useAsync(
    () => (selection ? getMovieCached(selection.providerKey, selection.movieId).catch(() => null) : Promise.resolve(null)),
    `room-card:${selection?.providerKey}/${selection?.movieId}`,
  )
  const detail = movie.status === 'ready' ? movie.data : null
  const cover = detail?.backdropUrl ?? detail?.posterUrl ?? null
  const episode = selection?.episodeId ? detail?.episodes.find((e) => e.episodeId === selection.episodeId)?.title : null
  const line = [detail?.releaseYear, detail && detail.episodes.length > 1 ? episode : null].filter(Boolean).join(' · ')

  return (
    <button className="room-card live" onClick={onOpen}>
      <span className="room-cover">
        {cover && <img src={cover} alt="" loading="lazy" />}
        <span className="room-state">
          <i aria-hidden="true" />
          Đang mở
        </span>
        <span className="room-movie">
          {detail?.posterUrl && <img className="room-poster" src={detail.posterUrl} alt="" loading="lazy" />}
          <span className="room-movie-text">
            <strong>{detail?.title ?? (selection ? '…' : 'Chưa chọn phim')}</strong>
            {line && <em>{line}</em>}
          </span>
        </span>
      </span>
      <span className="room-body">
        <strong className="room-name">{roomTitle(room.hostDisplayName)}</strong>
        <span className="room-meta">
          <span className="room-host">
            <span className="room-crown">
              <Icon name="crown" size={15} />
            </span>
            <span>
              <b>{room.hostDisplayName ?? 'Đang chờ Host'}</b>
              <small>Chủ phòng</small>
            </span>
          </span>
          <span className="room-people">
            <Icon name="people" size={16} />
            {room.participantCount}/{room.capacity}
          </span>
        </span>
        <span className="room-foot">
          <span className={room.available ? 'open' : ''}>{joinNote(room)}</span>
          <span className="room-go">
            Xem phòng <Icon name="arrow" size={14} />
          </span>
        </span>
      </span>
    </button>
  )
}
