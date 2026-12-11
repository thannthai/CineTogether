import type { ReactNode } from 'react'
import { noticeFor, type NoticeKind } from '../lib/roomNotice'

// The whole screen says why the user is not in the room, with what they can do next.
export function RoomNotice({ kind, endReason, children }: { kind: NoticeKind; endReason?: string; children: ReactNode }) {
  const notice = noticeFor(kind, endReason)
  return (
    <div className="room-blocked">
      <div className="blocked-card">
        <span className="blocked-art" aria-hidden="true">
          {notice.icon}
        </span>
        <h2>{notice.title}</h2>
        <p>{notice.text}</p>
        {children}
      </div>
    </div>
  )
}
