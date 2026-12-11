// The room socket lives at the origin of the API ({origin}/ws/rooms/{roomId}), with ws or wss to match http or https.
export function roomSocketUrl(apiBaseUrl: string, roomId: string): string {
  const url = new URL(apiBaseUrl)
  const scheme = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${scheme}//${url.host}/ws/rooms/${encodeURIComponent(roomId)}`
}
