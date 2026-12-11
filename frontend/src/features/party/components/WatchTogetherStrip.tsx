import { useState } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import { useRequireSignIn } from '../hooks/useRequireSignIn'
import { CreateRoomModal } from './CreateRoomModal'
import { JoinByLinkModal } from './JoinByLinkModal'
import '../party.css'

// Home banner: start a room, or join one with a link.
export function WatchTogetherStrip() {
  const requireSignIn = useRequireSignIn()
  const [creating, setCreating] = useState(false)
  const [joining, setJoining] = useState(false)
  return (
    <section className="party-strip page-width" aria-label="Xem chung">
      <div className="party-strip-copy">
        <span className="party-strip-eyebrow">Kết nối qua từng thước phim</span>
        <h2>Xem phim cùng bạn bè</h2>
        <p>Cùng xem, cùng cảm xúc trong phòng chiếu của riêng bạn.</p>
      </div>
      <div className="party-strip-actions">
        <button className="party-action" onClick={() => requireSignIn(() => setCreating(true))}>
          <span className="party-action-icon">
            <Icon name="plus" size={18} />
          </span>
          <span>
            <strong>Tạo phòng</strong>
            <small>Tạo phòng riêng và mời bạn bè.</small>
          </span>
          <Icon name="arrow" size={16} />
        </button>
        <button className="party-action" onClick={() => setJoining(true)}>
          <span className="party-action-icon">
            <Icon name="link" size={18} />
          </span>
          <span>
            <strong>Tham gia phòng</strong>
            <small>Bạn có lời mời? Dán link mời vào đây.</small>
          </span>
          <Icon name="arrow" size={16} />
        </button>
      </div>
      {creating && <CreateRoomModal onClose={() => setCreating(false)} />}
      {joining && <JoinByLinkModal onClose={() => setJoining(false)} />}
    </section>
  )
}
