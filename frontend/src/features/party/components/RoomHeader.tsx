import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { Icon } from '../../../shared/ui/Icon'
import { ROOM } from '../lib/mockRoom'

type Props = { online: number; onLeave: () => void }

export function RoomHeader({ online, onLeave }: Props) {
  const [inviteOpen, setInviteOpen] = useState(false)
  const [copied, setCopied] = useState(false)
  const box = useRef<HTMLDivElement>(null)
  const link = `${window.location.origin}/join/${ROOM.inviteCode}`
  const isPrivate = ROOM.visibility === 'PRIVATE'

  useEffect(() => {
    if (!inviteOpen) return
    const close = (event: PointerEvent) => {
      if (!box.current?.contains(event.target as Node)) setInviteOpen(false)
    }
    document.addEventListener('pointerdown', close)
    return () => document.removeEventListener('pointerdown', close)
  }, [inviteOpen])

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(link)
    } catch {
      // The sample still shows the success state when the browser refuses clipboard access.
    }
    setCopied(true)
    window.setTimeout(() => setCopied(false), 2000)
  }

  return (
    <header className="room-header">
      <Link to="/together" className="room-brand" aria-label="Về trang Xem chung">
        CineTogether
      </Link>
      <div className="room-title">
        <h1>{ROOM.name}</h1>
        <p>
          <span className={`room-visibility ${isPrivate ? 'private' : ''}`}>{isPrivate ? 'Riêng tư' : 'Công khai'}</span>
          <span className="party-room-count">
            <Icon name="people" size={13} /> {online} người đang xem
          </span>
        </p>
      </div>
      <div className="room-header-actions" ref={box}>
        <button className="btn secondary" onClick={() => setInviteOpen((open) => !open)} aria-expanded={inviteOpen}>
          <Icon name="plus" size={16} /> <span className="hide-sm">Mời bạn</span>
        </button>
        {inviteOpen && (
          <div className="invite-pop" role="dialog" aria-label="Mời bạn vào phòng">
            <strong>{ROOM.name}</strong>
            <span className="room-visibility">{isPrivate ? 'Riêng tư: chỉ ai có link mới vào được' : 'Công khai'}</span>
            <input readOnly value={link} aria-label="Link mời" onFocus={(event) => event.currentTarget.select()} />
            <button className="btn primary full" onClick={copy}>
              {copied ? (
                <>
                  <Icon name="check" size={16} /> Đã sao chép!
                </>
              ) : (
                <>
                  <Icon name="link" size={16} /> Sao chép link
                </>
              )}
            </button>
          </div>
        )}
        <button className="btn leave" onClick={onLeave}>
          <Icon name="logout" size={16} /> <span className="hide-sm">Rời phòng</span>
        </button>
      </div>
    </header>
  )
}
