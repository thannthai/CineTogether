import { describe, expect, it } from 'vitest'
import { ApiError } from '../../../shared/lib/apiError'
import { mediaErrorMessage } from './mediaErrors'

const named = (name: string) => Object.assign(new Error('x'), { name })

describe('mediaErrorMessage', () => {
  it('says the browser blocked the device, and which one', () => {
    expect(mediaErrorMessage(named('NotAllowedError'), 'mic')).toContain('chặn micro')
    expect(mediaErrorMessage(named('NotAllowedError'), 'camera')).toContain('chặn camera')
  })

  it('says there is no device', () => {
    expect(mediaErrorMessage(named('NotFoundError'), 'camera')).toBe('Không tìm thấy camera trên thiết bị này.')
  })

  it('says the device is busy', () => {
    expect(mediaErrorMessage(named('NotReadableError'), 'mic')).toContain('ứng dụng khác')
  })

  it('has a plain message for anything else, and never shows the raw error', () => {
    const message = mediaErrorMessage(new Error('secret internal detail'), 'mic')
    expect(message).toBe('Không bật được micro. Vui lòng thử lại.')
    expect(message).not.toContain('secret')
  })

  it('tells when the server has no media set up', () => {
    expect(mediaErrorMessage(new ApiError(503, 'MEDIA_UNAVAILABLE'), 'camera')).toContain('chưa sẵn sàng')
  })

  it('uses the usual message for other server errors', () => {
    expect(mediaErrorMessage(new ApiError(403, 'MEMBERSHIP_REQUIRED'), 'mic')).toBe('Bạn không còn trong phòng này.')
  })
})
