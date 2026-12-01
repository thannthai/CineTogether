import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import type { ChatMessage, RoomMember } from '../lib/mockRoom'
import type { RoomRole } from '../lib/roomView'
import { Avatar, MemberTile } from './MemberTile'

export type SideTab = 'chat' | 'people'

type Props = {
  tab: SideTab
  onTab: (tab: SideTab) => void
  members: RoomMember[]
  messages: ChatMessage[]
  role: RoomRole
  capacity: number
  onSend: (text: string) => void
  onKick: (id: string) => void
  onTransfer: (id: string) => void
  // On small screens the panel is a bottom sheet.
  sheetOpen: boolean
  onCloseSheet: () => void
}

// Like the side panel of Google Meet: tabs for the chat and the people, the chat with the sender and time above the
// text and a rounded input at the bottom.
export function RoomSidebar(props: Props) {
  const { tab, onTab, members, messages, role, capacity, onSend, onKick, onTransfer, sheetOpen, onCloseSheet } = props
  const [draft, setDraft] = useState('')
  const list = useRef<HTMLDivElement>(null)

  useEffect(() => {
    list.current?.scrollTo({ top: list.current.scrollHeight })
  }, [messages, tab])

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const text = draft.trim()
    if (!text) return
    onSend(text)
    setDraft('')
  }

  return (
    <aside className={`room-side ${sheetOpen ? 'open' : ''}`} aria-label="Trò chuyện và mọi người">
      <button className="side-grab" onClick={onCloseSheet} aria-label="Đóng bảng bên">
        <span />
      </button>

      <div className="side-tiles">
        {members.map((member) => (
          <MemberTile key={member.id} member={member} />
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
                    <strong>{message.me ? 'Bạn' : message.name}</strong>
                    <time>{message.time}</time>
                  </div>
                  <p>{message.text}</p>
                </div>
              ))
            )}
          </div>
          <form className="chat-form" onSubmit={submit}>
            <button type="button" className="icon-btn" aria-label="Chọn emoji" onClick={() => setDraft((text) => `${text}😊`)}>
              <Icon name="smile" size={20} />
            </button>
            <input value={draft} onChange={(event) => setDraft(event.target.value)} placeholder="Nhắn gì đó…" maxLength={500} aria-label="Tin nhắn" />
            <button type="submit" className="icon-btn send" aria-label="Gửi" disabled={!draft.trim()}>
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
            <div key={member.id} className="person">
              <Avatar name={member.name} tone={member.tone} size={36} />
              <div className="person-info">
                <strong>
                  {member.name}
                  {member.me && <span className="person-you"> (Bạn)</span>}
                </strong>
                <span>{member.host ? 'Host' : member.online ? 'Thành viên' : 'Đang kết nối lại…'}</span>
              </div>
              <span className={`person-mic ${member.micOn ? '' : 'muted'}`} aria-label={member.micOn ? 'Micro bật' : 'Micro tắt'}>
                <Icon name={member.micOn ? 'mic' : 'micOff'} size={15} />
              </span>
              {role === 'host' && !member.me && (
                <span className="person-actions">
                  <button className="chip-btn" onClick={() => onTransfer(member.id)}>
                    Chuyển Host
                  </button>
                  <button className="chip-btn danger" onClick={() => onKick(member.id)}>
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
