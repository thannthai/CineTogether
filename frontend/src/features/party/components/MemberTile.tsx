import { Icon } from '../../../shared/ui/Icon'
import type { RoomMember, Tone } from '../lib/roomModel'

export function Avatar({ name, tone, size = 40 }: { name: string; tone: Tone; size?: number }) {
  return (
    <span
      className="party-avatar"
      style={{ width: size, height: size, fontSize: size * 0.42, background: `var(--accent-${tone})` }}
      aria-hidden="true"
    >
      {name.charAt(0).toUpperCase()}
    </span>
  )
}

// A member in the strip of people. Camera and microphone are not built yet (they come with the last phase), so a tile is the avatar and
// the name; a member who lost the connection is dimmed and says so.
export function MemberTile({ member }: { member: RoomMember }) {
  return (
    <div className={`tile ${member.online ? '' : 'offline'}`}>
      <div className="tile-off">
        <Avatar name={member.name} tone={member.tone} size={52} />
      </div>
      <div className="tile-label">
        <span className="tile-name">{member.me ? 'Bạn' : member.name}</span>
        {member.host && <Icon name="crown" size={13} />}
      </div>
      {!member.online && <span className="tile-status">Đang kết nối lại…</span>}
    </div>
  )
}
