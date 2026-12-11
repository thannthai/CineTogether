import type { Closed } from './roomState'

// A full-screen message in place of the room: why the user is not in it.
export type NoticeKind = 'full' | 'ended' | 'kicked' | 'replaced' | 'notMember' | 'notFound' | 'authFailed' | 'signedOut'

const ENDED_TEXT: Record<string, string> = {
  HOST_ENDED: 'Host đã kết thúc buổi xem phim này.',
  MAX_LIFETIME: 'Phòng đã đạt thời gian tối đa 4 giờ nên đã đóng.',
  EMPTY_TIMEOUT: 'Phòng đã đóng vì không còn ai trong phòng.',
  LAST_MEMBER_LEFT: 'Mọi người đã rời đi nên phòng đã kết thúc.',
}

export type Notice = { icon: string; title: string; text: string }

export function noticeFor(kind: NoticeKind, endReason?: string): Notice {
  switch (kind) {
    case 'full':
      return { icon: '🎟️', title: 'Phòng đã đầy', text: 'Phòng này đã đủ người. Hãy thử lại sau ít phút hoặc nhờ bạn bè nhường chỗ nhé.' }
    case 'ended':
      return {
        icon: '🌙',
        title: 'Phòng đã kết thúc',
        text: `${(endReason && ENDED_TEXT[endReason]) ?? 'Buổi xem phim này đã kết thúc.'} Bạn có thể tạo một phòng mới để xem tiếp cùng bạn bè.`,
      }
    case 'kicked':
      return { icon: '🚪', title: 'Bạn đã bị mời ra khỏi phòng', text: 'Host đã mời bạn ra khỏi phòng. Bạn có thể vào lại nếu còn chỗ và có link mời.' }
    case 'replaced':
      return {
        icon: '📱',
        title: 'Phòng đang mở ở nơi khác',
        text: 'Tài khoản của bạn vừa vào phòng này trên một thiết bị hoặc tab khác, nên phiên này đã dừng. Muốn xem ở đây thì bấm "Dùng ở đây".',
      }
    case 'notMember':
      return { icon: '🔒', title: 'Bạn không còn chỗ trong phòng', text: 'Chỗ giữ của bạn đã hết hạn hoặc bạn đã rời phòng. Hãy vào lại bằng link mời.' }
    case 'notFound':
      return { icon: '🔍', title: 'Không tìm thấy phòng', text: 'Phòng này không tồn tại hoặc link không đúng.' }
    case 'authFailed':
      return { icon: '🔑', title: 'Không xác thực được', text: 'Phiên đăng nhập của bạn có vấn đề. Hãy đăng xuất, đăng nhập lại rồi vào phòng.' }
    case 'signedOut':
      return { icon: '🍿', title: 'Đăng nhập để vào phòng', text: 'Bạn cần đăng nhập để xem phim cùng bạn bè.' }
  }
}

export function noticeKindOf(closed: Closed): NoticeKind {
  return closed.kind === 'ended' ? 'ended' : closed.kind
}

// Only in development: ?preview=full shows a notice that is hard to provoke.
export function parsePreview(value: string | null): NoticeKind | null {
  const kinds: NoticeKind[] = ['full', 'ended', 'kicked', 'replaced', 'notMember', 'notFound', 'authFailed', 'signedOut']
  return kinds.find((kind) => kind === value) ?? null
}
