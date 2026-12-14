// What to tell somebody whose command in the room did not go through. `code` is the server's error code, or one of the client's.
const TEXT: Record<string, string> = {
  VALIDATION_ERROR: 'Tin nhắn không hợp lệ. Hãy kiểm tra lại nội dung.',
  RATE_LIMITED: 'Bạn thao tác quá nhanh. Hãy chờ một chút rồi thử lại.',
  HOST_ONLY: 'Chỉ Host mới làm được việc này.',
  INVALID_SELECTION: 'Không tìm thấy phim hoặc tập đã chọn.',
  PROVIDER_UNAVAILABLE: 'Nguồn phim tạm thời không khả dụng. Hãy thử lại sau.',
  STALE_PLAYBACK_VERSION: 'Phòng vừa thay đổi. Hãy thử lại.',
  NOT_CONNECTED: 'Đang mất kết nối. Hãy thử lại khi kết nối trở lại.',
  CONNECTION_LOST: 'Kết nối bị gián đoạn. Hãy thử lại.',
  SERVICE_UNAVAILABLE: 'Phòng đang bận. Hãy thử lại sau một chút.',
  TIMEOUT: 'Máy chủ không phản hồi. Hãy thử lại.',
}

export function commandErrorMessage(error: unknown): string {
  const code = typeof error === 'object' && error !== null && 'code' in error ? String((error as { code: unknown }).code) : ''
  return TEXT[code] ?? 'Đã có lỗi xảy ra. Vui lòng thử lại.'
}
