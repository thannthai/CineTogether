import { describe, expect, it } from 'vitest'
import { roomSocketUrl } from './roomSocketUrl'

describe('roomSocketUrl', () => {
  it('uses wss for an https API and drops the API path', () => {
    expect(roomSocketUrl('https://api.example.com/api/v1', 'abc')).toBe('wss://api.example.com/ws/rooms/abc')
  })
  it('uses ws for a local http API and keeps the port', () => {
    expect(roomSocketUrl('http://localhost:8080/api/v1', 'abc')).toBe('ws://localhost:8080/ws/rooms/abc')
  })
  it('encodes the room id', () => {
    expect(roomSocketUrl('http://localhost:8080/api/v1', 'a/b')).toBe('ws://localhost:8080/ws/rooms/a%2Fb')
  })
})
