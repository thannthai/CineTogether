import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import { commandErrorMessage } from '../lib/roomErrors'
import type { ChatLine, RoomMember } from '../lib/roomModel'
import type { PeerMedia } from '../hooks/useRoomMedia'
import { Avatar, MemberTile } from './MemberTile'

export type SideTab = 'chat' | 'people'

const MAX_LENGTH = 1000

type Props = {
  tab: SideTab
  onTab: (tab: SideTab) => void
  members: RoomMember[]
  // What each person is doing in the call, by user id.
  peers: ReadonlyMap<string, PeerMedia>
  messages: ChatLine[]
  isHost: boolean
  capacity: number
  // Sending is possible only while connected.
  canSend: boolean
  onSend: (text: string) => Promise<void>
  onKick: (membershipId: string) => void
  onTransfer: (membershipId: string) => void
  // On small screens the panel is a bottom sheet.
  sheetOpen: boolean
  onCloseSheet: () => void
}

// Like the side panel of Google Meet: tabs for the chat and the people, the chat with the sender and time above the
// text and a rounded input at the bottom.
export function RoomSidebar(props: Props) {
  const { tab, onTab, members, peers, messages, isHost, capacity, canSend, onSend, onKick, onTransfer, sheetOpen, onCloseSheet } = props
  const [draft, setDraft] = useState('')
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const list = useRef<HTMLDivElement>(null)

  useEffect(() => {
    list.current?.scrollTo({ top: list.current.scrollHeight })
  }, [messages, tab])

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    const text = draft.trim()
    if (!text || sending) return
    setSending(true)
    setError(null)
    try {
      await onSend(text)
      setDraft('')
    } catch (failure) {
      // The text stays in the box. It is not sent again by itself: the server may have taken it, and a second copy would show twice.
      setError(commandErrorMessage(failure))
    } finally {
      setSending(false)
    }
  }

  return (
    <aside className={`room-side ${sheetOpen ? 'open' : ''}`} aria-label="Trò chuyện và mọi người">
      <button className="side-grab" onClick={onCloseSheet} aria-label="Đóng bảng bên">
        <span />
      </button>

      <div className="side-tiles">
        {members.map((member) => (
          <MemberTile key={member.membershipId} member={member} media={peers.get(member.userId)} />
        ))}
      </div>

      <div className="side-tabs" role="tablist">
        <button role="tab" aria-selected={tab === 'chat'} className={tab === 'chat' ? 'active' : ''} onClick={() => onTab('chat')}>
          Trò chuyện
        </button>
        <button role="tab" aria-selected={tab === 'people'} className={tab === 'people' ? 'active' : ''} onClick={() => onTab('people')}>
          Mọi người <span className="side-count">{members.length}</span>
        </button>
      </div>

      {tab === 'chat' ? (
        <>
          <div className="chat-list" ref={list}>
            {messages.length === 0 ? (
              <div className="chat-empty">
                <span aria-hidden="true">✨</span>
                <p>
                  Chưa có tin nhắn nào.
                  <br />
                  Hãy bắt đầu cuộc trò chuyện ✨
                </p>
              </div>
            ) : (
              messages.map((message) => (
                <div key={message.id} className={`chat-msg ${message.me ? 'mine' : ''}`}>
                  <div className="chat-meta">
                    {!message.me && <strong>{message.name}</strong>}
                    <time>{message.time}</time>
                  </div>
                  <p>{message.text}</p>
                </div>
              ))
            )}
          </div>
          {error && (
            <p className="chat-error" role="alert">
              {error}
            </p>
          )}
          <form className="chat-form" onSubmit={(event) => void submit(event)}>
            <button type="button" className="icon-btn" aria-label="Chọn emoji" onClick={() => setDraft((text) => `${text}😊`)}>
              <Icon name="smile" size={20} />
            </button>
            <input
              value={draft}
              onChange={(event) => setDraft(event.target.value)}
              placeholder={canSend ? 'Nhắn gì đó…' : 'Đang mất kết nối…'}
              maxLength={MAX_LENGTH}
              disabled={!canSend}
              aria-label="Tin nhắn"
            />
            <button type="submit" className="icon-btn send" aria-label="Gửi" disabled={!canSend || sending || !draft.trim()}>
              <Icon name="send" size={18} />
            </button>
          </form>
        </>
      ) : (
        <div className="people-list">
          <p className="people-note">
            {members.length}/{capacity} người trong phòng
          </p>
          {members.map((member) => (
            <div key={member.membershipId} className="person">
              <Avatar name={member.name} tone={member.tone} size={36} />
              <div className="person-info">
                <strong>
                  {member.name}
                  {member.me && <span className="person-you"> (Bạn)</span>}
                </strong>
                <span>{member.host ? 'Host' : member.online ? 'Thành viên' : 'Đang kết nối lại…'}</span>
              </div>
              {isHost && !member.me && (
                <span className="person-actions">
                  <button className="chip-btn" disabled={!member.online} title={member.online ? undefined : 'Chỉ chuyển Host cho người đang kết nối'} onClick={() => onTransfer(member.membershipId)}>
                    Chuyển Host
                  </button>
                  <button className="chip-btn danger" onClick={() => onKick(member.membershipId)}>
                    Mời ra
                  </button>
                </span>
              )}
            </div>
          ))}
        </div>
      )}
    </aside>
  )
}
