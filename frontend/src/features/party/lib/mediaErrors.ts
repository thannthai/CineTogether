import { ApiError, errorMessage } from '../../../shared/lib/apiError'

export type MediaKind = 'mic' | 'camera'

const WHAT: Record<MediaKind, string> = { mic: 'micro', camera: 'camera' }

// What to tell somebody whose camera or microphone could not be turned on. The browser says why with the name of its error; the server
// says it with a code. The raw error is never shown.
export function mediaErrorMessage(error: unknown, kind: MediaKind): string {
  const what = WHAT[kind]
  if (error instanceof ApiError) {
    if (error.code === 'MEDIA_UNAVAILABLE') return 'Camera và micro chưa sẵn sàng trên máy chủ. Hãy thử lại sau.'
    return errorMessage(error)
  }
  const name = typeof error === 'object' && error !== null && 'name' in error ? String((error as { name: unknown }).name) : ''
  switch (name) {
    case 'NotAllowedError':
    case 'PermissionDeniedError':
    case 'SecurityError':
      return `Trình duyệt đang chặn ${what}. Hãy cho phép quyền ${what} cho trang này rồi thử lại.`
    case 'NotFoundError':
    case 'OverconstrainedError':
      return `Không tìm thấy ${what} trên thiết bị này.`
    case 'NotReadableError':
    case 'AbortError':
      return `Không mở được ${what}. Có thể ứng dụng khác đang dùng nó.`
    default:
      return `Không bật được ${what}. Vui lòng thử lại.`
  }
}
