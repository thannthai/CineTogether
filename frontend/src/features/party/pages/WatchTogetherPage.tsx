import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { errorMessage } from '../../../shared/lib/apiError'
import { Icon } from '../../../shared/ui/Icon'
import { CreateRoomModal } from '../components/CreateRoomModal'
import { JoinByLinkModal } from '../components/JoinByLinkModal'
import { PublicRoomCard } from '../components/PublicRoomCard'
import { PublicRoomPreview } from '../components/PublicRoomPreview'
import { useRequireSignIn } from '../hooks/useRequireSignIn'
import { usePublicRooms } from '../hooks/usePublicRooms'
import { parseNewRoom } from '../lib/movieChoice'
import '../party.css'

// The public rooms (api.md §2.4), and the way into the others: create a room, or join with a link.
export function WatchTogetherPage() {
  const rooms = usePublicRooms()
  const requireSignIn = useRequireSignIn()
  const [params, setParams] = useSearchParams()
  // A movie page sends people here with ?newRoom=provider~movie to start a room for that movie.
  const wanted = parseNewRoom(params.get('newRoom'))
  const [creating, setCreating] = useState(wanted !== null)
  const [joining, setJoining] = useState(false)
  const [previewId, setPreviewId] = useState<string | null>(null)

  const closeCreate = () => {
    setCreating(false)
    if (params.has('newRoom')) {
      const next = new URLSearchParams(params)
      next.delete('newRoom')
      setParams(next, { replace: true })
    }
  }

  return (
    <section className="together page-width">
      <header className="together-head">
        <div>
          <h1 className="together-title">Khám phá phòng công khai</h1>
          <p className="together-lead">Tham gia những buổi xem phim cùng cộng đồng CineTogether.</p>
        </div>
        <div className="together-actions">
          <button className="btn primary" onClick={() => requireSignIn(() => setCreating(true))}>
            <Icon name="plus" size={16} /> Tạo phòng
          </button>
          <button className="btn secondary" onClick={() => setJoining(true)}>
            <Icon name="link" size={16} /> Tham gia bằng link
          </button>
        </div>
      </header>

      {rooms.status === 'error' && (
        <div className="load-error" role="alert">
          <Icon name="alert" size={18} />
          <p>{errorMessage(rooms.error)}</p>
          <button onClick={rooms.reload}>
            Thử lại <Icon name="refresh" size={14} />
          </button>
        </div>
      )}
      {rooms.status === 'loading' && (
        <div className="room-grid" aria-hidden="true">
          {Array.from({ length: 6 }, (_, i) => (
            <span key={i} className="skeleton room-skeleton" />
          ))}
        </div>
      )}
      {rooms.status === 'ready' && (
        <>
          {rooms.items.length > 0 && <p className="room-count">{rooms.items.length} phòng đang mở</p>}
          {rooms.items.length === 0 ? (
            <p className="room-empty">Chưa có phòng công khai nào đang mở. Hãy là người tạo phòng đầu tiên!</p>
          ) : (
            <div className="room-grid">
              {rooms.items.map((room) => (
                <PublicRoomCard key={room.roomId} room={room} onOpen={() => setPreviewId(room.roomId)} />
              ))}
            </div>
          )}
          {rooms.hasNext && (
            <div className="room-more">
              <button className="btn secondary" disabled={rooms.loadingMore} onClick={rooms.loadMore}>
                {rooms.loadingMore ? 'Đang tải…' : 'Xem thêm phòng'}
              </button>
            </div>
          )}
        </>
      )}

      {creating && <CreateRoomModal onClose={closeCreate} initialMovie={wanted} />}
      {joining && <JoinByLinkModal onClose={() => setJoining(false)} />}
      {previewId && <PublicRoomPreview roomId={previewId} onClose={() => setPreviewId(null)} />}
    </section>
  )
}
