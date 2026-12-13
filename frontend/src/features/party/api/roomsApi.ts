import { apiGet, apiGetAuth, apiPostAuth } from '../../../shared/lib/api'
import type { ChatMessage, CreatedRoom, JoinedRoom, LeaveResult, PublicRoom, PublicRoomPage, RoomSnapshot, Selection, Visibility } from './types'

const room = (roomId: string) => `/rooms/${encodeURIComponent(roomId)}`

export const createRoom = (visibility: Visibility, selection: Selection | null, signal?: AbortSignal) =>
  apiPostAuth<CreatedRoom>('/rooms', { visibility, ...(selection ? { selection } : {}) }, signal)

export const joinByInvite = (inviteCode: string, signal?: AbortSignal) => apiPostAuth<JoinedRoom>('/rooms/join', { inviteCode }, signal)

export const joinPublic = (roomId: string, signal?: AbortSignal) => apiPostAuth<JoinedRoom>('/rooms/join', { roomId }, signal)

export const getSnapshot = (roomId: string, signal?: AbortSignal) => apiGetAuth<RoomSnapshot>(room(roomId), {}, signal)

export const getMessages = async (roomId: string, signal?: AbortSignal) =>
  (await apiGetAuth<{ items: ChatMessage[] }>(`${room(roomId)}/messages`, { limit: 50 }, signal)).items

// The address of the call of the room and a short-lived token to join it (only a member gets one).
export const getMediaToken = (roomId: string, signal?: AbortSignal) =>
  apiPostAuth<{ url: string; token: string }>(`${room(roomId)}/media-token`, undefined, signal)

export const leaveRoom = (roomId: string, signal?: AbortSignal) => apiPostAuth<LeaveResult>(`${room(roomId)}/leave`, undefined, signal)

export const endRoom = (roomId: string, signal?: AbortSignal) => apiPostAuth<void>(`${room(roomId)}/end`, undefined, signal)

export const transferHost = (roomId: string, targetMembershipId: string, signal?: AbortSignal) =>
  apiPostAuth<{ hostUserId: string }>(`${room(roomId)}/transfer-host`, { targetMembershipId }, signal)

export const kickMember = (roomId: string, membershipId: string, signal?: AbortSignal) =>
  apiPostAuth<void>(`${room(roomId)}/members/${encodeURIComponent(membershipId)}/kick`, undefined, signal)

// The public rooms need no token. `page` starts at 0.
export const listPublicRooms = (page = 0, size = 12, signal?: AbortSignal) => apiGet<PublicRoomPage>('/public-rooms', { page, size }, signal)

export const getPublicRoom = (roomId: string, signal?: AbortSignal) => apiGet<PublicRoom>(`/public-rooms/${encodeURIComponent(roomId)}`, {}, signal)
