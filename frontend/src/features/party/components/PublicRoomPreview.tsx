import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { errorMessage, ApiError } from '../../../shared/lib/apiError'
import { useAsync } from '../../../shared/lib/useAsync'
import { Icon } from '../../../shared/ui/Icon'
import { Modal } from '../../../shared/ui/Modal'
import { useAuth, useAuthDialog } from '../../auth'
import { getMovieCached } from '../../catalog'
import { getPublicRoom, joinPublic } from '../api/roomsApi'
import { joinNote, roomTitle } from '../lib/roomText'

// A look at a public room before going in (FR-PUB-04): fresh from the server, so a room that filled or ended shows as it is now.
export function PublicRoomPreview({ roomId, onClose }: { roomId: string; onClose: () => void }) {
  const navigate = useNavigate()
  const auth = useAuth()
  const { openLogin } = useAuthDialog()
  const room = useAsync((signal) => getPublicRoom(roomId, signal), `public-room:${roomId}`)
  const selection = room.status === 'ready' ? room.data.selection : null
  const movie = useAsync(
    () => (selection ? getMovieCached(selection.providerKey, selection.movieId).catch(() => null) : Promise.resolve(null)),
    `public-room-movie:${selection?.providerKey}/${selection?.movieId}`,
  )
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const enter = async () => {
    if (auth.status !== 'signedIn') {
      openLogin()
      return
    }
    setBusy(true)
    setError(null)
    try {
      await joinPublic(roomId)
      navigate(`/rooms/${roomId}`)
    } catch (failure) {
      setError(errorMessage(failure))
      setBusy(false)
    }
  }

  const gone = room.status === 'error' && room.error instanceof ApiError && (room.error.status === 404 || room.error.status === 410)
  const detail = movie.status === 'ready' ? movie.data : null
  const episode = selection?.episodeId ? detail?.episodes.find((e) => e.episodeId === selection.episodeId)?.title : null

  return (
    <Modal onClose={onClose} labelledBy="public-room-title">
      {room.status === 'loading' && <p role="status">Đang tải…</p>}
      {room.status === 'error' && (
        <>
          <h2 id="public-room-title">{gone ? 'Phòng không còn nữa' : 'Không tải được phòng'}</h2>
          <p>{gone ? 'Phòng này đã kết thúc hoặc không còn công khai.' : errorMessage(room.error)}</p>
          <div className="dialog-actions">
            <button className="btn secondary" onClick={onClose}>
              Đóng
            </button>
          </div>
        </>
      )}
      {room.status === 'ready' && (
        <>
          <h2 id="public-room-title">{roomTitle(room.data.hostDisplayName)}</h2>
          <div className="preview-movie">
            {detail?.posterUrl && <img src={detail.posterUrl} alt="" />}
            <div>
              <strong>{detail?.title ?? (selection ? 'Đang chiếu' : 'Chưa chọn phim')}</strong>
              {episode && <span>{episode}</span>}
              <span className="preview-meta">
                <Icon name="people" size={14} /> {room.data.participantCount}/{room.data.capacity} người · {joinNote(room.data)}
              </span>
            </div>
          </div>
          {error && (
            <p className="dialog-error" role="alert">
              <Icon name="alert" size={16} /> {error}
            </p>
          )}
          <div className="dialog-actions">
            <button className="btn secondary" onClick={onClose}>
              Đóng
            </button>
            <button className="btn primary" disabled={busy || !room.data.available} onClick={() => void enter()}>
              {room.data.available ? (busy ? 'Đang vào…' : 'Vào phòng') : 'Phòng đã đầy'}
            </button>
          </div>
        </>
      )}
    </Modal>
  )
}
