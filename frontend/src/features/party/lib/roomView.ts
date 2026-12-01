// Which sample state the room mock shows. It is read from the address (?role=viewer&state=full&chat=empty) so every
// state of the design can be looked at without a backend.
export type RoomRole = 'host' | 'viewer'
export type RoomState = 'normal' | 'loading' | 'reconnecting' | 'syncing' | 'full' | 'ended'

export const ROOM_STATES: { key: RoomState; label: string }[] = [
  { key: 'normal', label: 'Bình thường' },
  { key: 'loading', label: 'Đang tải phim' },
  { key: 'syncing', label: 'Đang đồng bộ' },
  { key: 'reconnecting', label: 'Mất kết nối' },
  { key: 'full', label: 'Phòng đầy' },
  { key: 'ended', label: 'Đã kết thúc' },
]

export type RoomView = { role: RoomRole; state: RoomState; emptyChat: boolean }

export function parseRoomView(params: URLSearchParams): RoomView {
  const state = ROOM_STATES.find((item) => item.key === params.get('state'))?.key ?? 'normal'
  return {
    role: params.get('role') === 'viewer' ? 'viewer' : 'host',
    state,
    emptyChat: params.get('chat') === 'empty',
  }
}

// 10140 -> "2 giờ 49 phút"
export function formatDuration(totalSeconds: number): string {
  const minutes = Math.round(Math.max(0, totalSeconds) / 60)
  const h = Math.floor(minutes / 60)
  const m = minutes % 60
  if (h === 0) return `${m} phút`
  return m === 0 ? `${h} giờ` : `${h} giờ ${m} phút`
}

// 75 -> "1:15", 3725 -> "1:02:05"
export function formatClock(totalSeconds: number): string {
  const seconds = Math.max(0, Math.floor(totalSeconds))
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  const s = String(seconds % 60).padStart(2, '0')
  return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${s}` : `${m}:${s}`
}
