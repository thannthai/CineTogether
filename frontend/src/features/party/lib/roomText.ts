import type { PublicRoom } from '../api/types'

// 10140 -> "2 giờ 49 phút"
export function formatDuration(totalSeconds: number): string {
  const minutes = Math.round(Math.max(0, totalSeconds) / 60)
  const h = Math.floor(minutes / 60)
  const m = minutes % 60
  if (h === 0) return `${m} phút`
  return m === 0 ? `${h} giờ` : `${h} giờ ${m} phút`
}

// What the foot of a public room card says about joining.
export function joinNote(room: Pick<PublicRoom, 'available'>): string {
  return room.available ? 'Còn chỗ tham gia' : 'Phòng đã đầy'
}

// "Phòng của Minh", or a general name while the room awaits a Host.
export function roomTitle(hostName: string | null | undefined): string {
  const name = hostName?.trim()
  return name ? `Phòng của ${name}` : 'Phòng xem chung'
}
