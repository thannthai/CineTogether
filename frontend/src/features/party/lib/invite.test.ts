import { describe, expect, it } from 'vitest'
import { inviteCodeFrom } from './invite'

describe('inviteCodeFrom', () => {
  it('takes the code out of a link', () => {
    expect(inviteCodeFrom('https://filmtogether.vercel.app/join/AbC_123-xyz')).toBe('AbC_123-xyz')
    expect(inviteCodeFrom('http://localhost:5173/join/abc?x=1#top')).toBe('abc')
  })
  it('accepts the bare code and trims it', () => {
    expect(inviteCodeFrom('  AbC_123-xyz ')).toBe('AbC_123-xyz')
  })
  it('refuses nothing, spaces inside, and other links', () => {
    expect(inviteCodeFrom('   ')).toBeNull()
    expect(inviteCodeFrom('hello world')).toBeNull()
    expect(inviteCodeFrom('https://example.com/watch')).toBeNull()
  })
})
