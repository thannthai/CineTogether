// Shapes of the room API of docs/design/api.md §2.3, §2.4 and §3.
export type Visibility = 'PRIVATE' | 'PUBLIC'
export type MembershipStatus = 'CONNECTED' | 'DISCONNECTED' | 'LEFT' | 'REMOVED' | 'EXPIRED'
export type PlaybackStatus = 'PLAYING' | 'PAUSED'

export type Selection = { providerKey: string; movieId: string; episodeId?: string | null }

export type Playback = {
  selection: Selection | null
  status: PlaybackStatus
  positionMs: number
  referenceAt: string
  version: number
}

export type RoomMemberDto = {
  membershipId: string
  userId: string
  displayName: string | null
  status: MembershipStatus
  joinedAt: string
}

export type RoomSnapshot = {
  room: {
    id: string
    status: 'ACTIVE' | 'ENDED'
    visibility: Visibility
    hostUserId: string | null
    inviteCode: string
    expiresAt: string
    capacity: number
    occupiedSlots: number
    connectedCount: number
  }
  members: RoomMemberDto[]
  me: { membershipId: string; status: MembershipStatus; reconnectDeadlineAt: string | null }
  playback: Playback
  serverTime: string
}

export type ChatMessage = { id: number; senderUserId: string; senderDisplayName: string | null; content: string; createdAt: string }

export type CreatedRoom = { roomId: string; visibility: Visibility; inviteCode: string; expiresAt: string }
export type JoinedRoom = { roomId: string; membershipId: string; status: MembershipStatus; reconnectDeadlineAt: string | null }
export type LeaveResult = { outcome: 'LEFT' | 'HOST_TRANSFERRED' | 'ROOM_ENDED'; newHostUserId: string | null }

export type PublicRoom = {
  roomId: string
  hostDisplayName: string | null
  selection: Selection | null
  participantCount: number
  capacity: number
  available: boolean
  createdAt: string
}
export type PublicRoomPage = { items: PublicRoom[]; page: number; size: number; hasNext: boolean }

export type EndReason = 'HOST_ENDED' | 'MAX_LIFETIME' | 'EMPTY_TIMEOUT' | 'LAST_MEMBER_LEFT'
