import type { MockRoom } from './mockRooms'

// "2024 · Tập 3": the year and, for a series, the episode being watched.
export function movieLine(room: MockRoom): string {
  return [room.movie.releaseYear, room.episode ? `Tập ${room.episode}` : null].filter(Boolean).join(' · ')
}

// What the foot of a room card says about joining.
export function joinNote(room: MockRoom): string {
  if (room.status === 'ended') return 'Phòng đã kết thúc'
  return room.available ? 'Còn chỗ tham gia' : 'Phòng đã đầy'
}

// Where a sample room card leads: the demo room, in the state the card shows. There is no real room to open yet.
export function demoRoomPath(room: MockRoom): string {
  if (room.status === 'ended') return '/rooms/demo?state=ended'
  return room.available ? '/rooms/demo' : '/rooms/demo?state=full'
}
