import type { ChatMessage, RoomMemberDto, RoomSnapshot } from '../api/types'

export type Tone = 'pink' | 'lavender' | 'sky' | 'peach' | 'butter'
const TONES: Tone[] = ['pink', 'lavender', 'sky', 'peach', 'butter']

// A colour for a person that stays the same wherever they are shown: from their id, so it needs nothing stored.
export function toneFor(userId: string): Tone {
  let hash = 0
  for (let i = 0; i < userId.length; i++) hash = (hash * 31 + userId.charCodeAt(i)) >>> 0
  return TONES[hash % TONES.length]
}

export type RoomMember = {
  membershipId: string
  userId: string
  name: string
  host: boolean
  me: boolean
  // Connected now; a member who is only reserved is "reconnecting".
  online: boolean
  tone: Tone
}

const nameOf = (member: RoomMemberDto) => member.displayName?.trim() || 'Người xem'

// The user id of the one looking: the snapshot knows them by their membership.
export function myUserId(snapshot: RoomSnapshot): string | null {
  return snapshot.members.find((member) => member.membershipId === snapshot.me.membershipId)?.userId ?? null
}

// The Host acts only while connected, like the backend decides it (watch-party.md §2.3): a Host who is reconnecting cannot command.
export function amHost(snapshot: RoomSnapshot): boolean {
  const me = myUserId(snapshot)
  return me !== null && snapshot.room.hostUserId === me && snapshot.me.status === 'CONNECTED'
}

// Everyone who holds a seat, the Host first, then by the time they joined.
export function buildMembers(snapshot: RoomSnapshot): RoomMember[] {
  const me = myUserId(snapshot)
  return snapshot.members
    .map((member) => ({
      membershipId: member.membershipId,
      userId: member.userId,
      name: nameOf(member),
      host: member.userId === snapshot.room.hostUserId,
      me: member.userId === me,
      online: member.status === 'CONNECTED',
      tone: toneFor(member.userId),
    }))
    .sort((a, b) => Number(b.host) - Number(a.host) || snapshot.members.findIndex((m) => m.userId === a.userId) - snapshot.members.findIndex((m) => m.userId === b.userId))
}

export type ChatLine = { id: number; name: string; me: boolean; text: string; time: string }

// "20:41", in the viewer's own time.
export function clockLabel(iso: string): string {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

export function chatLines(messages: ChatMessage[], meUserId: string | null): ChatLine[] {
  return messages.map((message) => ({
    id: message.id,
    name: message.senderDisplayName?.trim() || 'Người xem',
    me: message.senderUserId === meUserId,
    text: message.content,
    time: clockLabel(message.createdAt),
  }))
}
