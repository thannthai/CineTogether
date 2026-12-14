import { describe, expect, it } from 'vitest'
import { RoomCommandError } from './roomSocketClient'
import { commandErrorMessage } from './roomErrors'

describe('commandErrorMessage', () => {
  it('has a text for the codes a command can fail with', () => {
    expect(commandErrorMessage(new RoomCommandError('HOST_ONLY'))).toContain('Host')
    expect(commandErrorMessage(new RoomCommandError('RATE_LIMITED'))).toContain('quá nhanh')
    expect(commandErrorMessage(new RoomCommandError('NOT_CONNECTED'))).toContain('mất kết nối')
    expect(commandErrorMessage(new RoomCommandError('SERVICE_UNAVAILABLE'))).toContain('bận')
  })
  it('has a general text for anything else', () => {
    expect(commandErrorMessage(new RoomCommandError('SOMETHING_NEW'))).toBe('Đã có lỗi xảy ra. Vui lòng thử lại.')
    expect(commandErrorMessage(new Error('x'))).toBe('Đã có lỗi xảy ra. Vui lòng thử lại.')
    expect(commandErrorMessage(null)).toBe('Đã có lỗi xảy ra. Vui lòng thử lại.')
  })
})
