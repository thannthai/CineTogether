// Sample data for the room screen. Shapes follow docs/design/api.md (members, chat message, selection); the camera and
// microphone flags are NOT part of the API: they belong to a design that is outside the MVP and has no backend.
export type Tone = 'pink' | 'lavender' | 'sky' | 'peach' | 'butter'

export type RoomMember = {
  id: string
  name: string
  host: boolean
  me: boolean
  micOn: boolean
  camOn: boolean
  online: boolean
  tone: Tone
}

export type ChatMessage = { id: number; name: string; me: boolean; text: string; time: string }

export type SampleMovie = {
  id: string
  title: string
  year: number
  genre: string
  type: 'MOVIE' | 'SERIES'
  episodes: number | null
  tone: Tone
}

export const ROOM = {
  name: 'Movie Night with Friends',
  visibility: 'PRIVATE' as 'PRIVATE' | 'PUBLIC',
  inviteCode: 'ABC123',
  capacity: 6,
  durationSeconds: 2 * 3600 + 49 * 60,
}

export const SAMPLE_MOVIES: SampleMovie[] = [
  { id: 'm1', title: 'Interstellar', year: 2014, genre: 'Khoa học viễn tưởng', type: 'MOVIE', episodes: null, tone: 'lavender' },
  { id: 'm2', title: 'Attack on Titan', year: 2013, genre: 'Hoạt hình', type: 'SERIES', episodes: 25, tone: 'peach' },
  { id: 'm3', title: 'La La Land', year: 2016, genre: 'Tình cảm', type: 'MOVIE', episodes: null, tone: 'pink' },
  { id: 'm4', title: 'Reply 1988', year: 2015, genre: 'Gia đình', type: 'SERIES', episodes: 20, tone: 'butter' },
  { id: 'm5', title: 'Spirited Away', year: 2001, genre: 'Hoạt hình', type: 'MOVIE', episodes: null, tone: 'sky' },
  { id: 'm6', title: 'Your Name', year: 2016, genre: 'Tình cảm', type: 'MOVIE', episodes: null, tone: 'pink' },
]

const BASE_MEMBERS: Omit<RoomMember, 'me' | 'host'>[] = [
  { id: 'u1', name: 'Minh', micOn: true, camOn: true, online: true, tone: 'pink' },
  { id: 'u2', name: 'An', micOn: false, camOn: true, online: true, tone: 'sky' },
  { id: 'u3', name: 'Linh', micOn: true, camOn: false, online: true, tone: 'lavender' },
  { id: 'u4', name: 'Nam', micOn: false, camOn: false, online: false, tone: 'peach' },
]

// The Host is always Minh; the viewer preview is An.
export function sampleMembers(role: 'host' | 'viewer'): RoomMember[] {
  const meId = role === 'host' ? 'u1' : 'u2'
  return BASE_MEMBERS.map((member) => ({ ...member, host: member.id === 'u1', me: member.id === meId }))
}

export const SAMPLE_CHAT: ChatMessage[] = [
  { id: 1, name: 'An', me: false, text: 'Phim này hay quá 😭', time: '20:41' },
  { id: 2, name: 'Linh', me: false, text: 'Đợi mình với', time: '20:42' },
  { id: 3, name: 'Minh', me: false, text: 'HAHA đoạn này 😂', time: '20:44' },
  { id: 4, name: 'Nam', me: false, text: 'Có ai muốn đổi phim không?', time: '20:45' },
]

export function clockNow(): string {
  const now = new Date()
  return `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`
}
