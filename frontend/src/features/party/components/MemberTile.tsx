import { Icon } from '../../../shared/ui/Icon'
import type { RoomMember, Tone } from '../lib/mockRoom'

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

// A camera tile. With the camera off, or while the member is offline, the avatar takes its place.
export function MemberTile({ member }: { member: RoomMember }) {
  const showVideo = member.camOn && member.online
  return (
    <div className={`tile ${member.online ? '' : 'offline'}`}>
      {showVideo ? (
        <div className={`tile-video party-tone-${member.tone}`} aria-hidden="true">
          <Avatar name={member.name} tone={member.tone} size={44} />
        </div>
      ) : (
        <div className="tile-off">
          <Avatar name={member.name} tone={member.tone} size={52} />
        </div>
      )}
      <div className="tile-label">
        <span className="tile-name">{member.me ? 'Bạn' : member.name}</span>
        {member.host && <Icon name="crown" size={13} />}
      </div>
      <span className={`tile-mic ${member.micOn ? '' : 'muted'}`} title={member.micOn ? 'Micro bật' : 'Micro tắt'}>
        <Icon name={member.micOn ? 'mic' : 'micOff'} size={13} />
      </span>
      {!member.online && <span className="tile-status">Đang kết nối lại…</span>}
    </div>
  )
}
