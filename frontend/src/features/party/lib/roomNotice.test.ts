import { describe, expect, it } from 'vitest'
import { noticeFor, noticeKindOf, parsePreview } from './roomNotice'

describe('noticeFor', () => {
  it('says why a room ended', () => {
    expect(noticeFor('ended', 'MAX_LIFETIME').text).toContain('4 giờ')
    expect(noticeFor('ended', 'HOST_ENDED').text).toContain('Host đã kết thúc')
  })
  it('has a general text for an ending it does not know', () => {
    expect(noticeFor('ended', 'SOMETHING_NEW').text).toContain('đã kết thúc')
    expect(noticeFor('ended').title).toBe('Phòng đã kết thúc')
  })
})

describe('noticeKindOf', () => {
  it('maps what closed the connection to a notice', () => {
    expect(noticeKindOf({ kind: 'ended', reason: 'HOST_ENDED' })).toBe('ended')
    expect(noticeKindOf({ kind: 'kicked' })).toBe('kicked')
    expect(noticeKindOf({ kind: 'notMember' })).toBe('notMember')
  })
})

describe('parsePreview', () => {
  it('accepts only a known notice', () => {
    expect(parsePreview('full')).toBe('full')
    expect(parsePreview('nope')).toBeNull()
    expect(parsePreview(null)).toBeNull()
  })
})
