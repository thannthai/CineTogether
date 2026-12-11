import { useEffect, useRef, useState } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import type { Visibility } from '../api/types'

type Props = {
  title: string
  visibility: Visibility
  inviteCode: string
  online: number
  onLeave: () => void
  // The chat tool: which tab of the side panel is showing (null while it is hidden), and the messages not read yet.
  panel: 'chat' | 'people' | null
  unread: number
  onTool: (tab: 'chat') => void
}

export function RoomHeader({ title, visibility, inviteCode, online, onLeave, panel, unread, onTool }: Props) {
  const [inviteOpen, setInviteOpen] = useState(false)
  const [copied, setCopied] = useState(false)
  const [copyFailed, setCopyFailed] = useState(false)
  const box = useRef<HTMLDivElement>(null)
  const link = `${window.location.origin}/join/${inviteCode}`
  const isPrivate = visibility === 'PRIVATE'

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
      setCopyFailed(false)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 2000)
    } catch {
      // The browser refused clipboard access: the link is in the box above, to copy by hand.
      setCopyFailed(true)
    }
  }

  return (
    <header className="room-header">
      <div className="room-title">
        <h1>{title}</h1>
        <p>
          <span className="room-visibility">
            <Icon name={isPrivate ? 'lock' : 'globe'} size={13} /> {isPrivate ? 'Riêng tư' : 'Công khai'}
          </span>
          <span className="party-room-count">
            <Icon name="people" size={13} /> {online} người đang xem
          </span>
        </p>
      </div>
      <div className="room-tools">
        <button className={`room-tool ${panel === 'chat' ? 'on' : ''}`} aria-pressed={panel === 'chat'} onClick={() => onTool('chat')}>
          <Icon name="chat" size={19} />
          <span className="visually-hidden">Trò chuyện</span>
          {panel !== 'chat' && unread > 0 && <span className="room-tool-badge">{unread > 99 ? '99+' : unread}</span>}
        </button>
      </div>
      <div className="room-header-actions" ref={box}>
        <button className="btn secondary" onClick={() => setInviteOpen((open) => !open)} aria-expanded={inviteOpen}>
          <Icon name="plus" size={16} /> <span className="hide-sm">Mời bạn</span>
        </button>
        {inviteOpen && (
          <div className="invite-pop" role="dialog" aria-label="Mời bạn vào phòng">
            <input readOnly value={link} aria-label="Link mời" onFocus={(event) => event.currentTarget.select()} />
            <button className="btn primary full" onClick={() => void copy()}>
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
            {copyFailed && <span className="invite-note">Không sao chép được tự động. Hãy chọn link ở trên và sao chép bằng tay.</span>}
          </div>
        )}
        <button className="btn leave" onClick={onLeave}>
          <Icon name="logout" size={16} /> <span className="hide-sm">Rời phòng</span>
        </button>
      </div>
    </header>
  )
}
