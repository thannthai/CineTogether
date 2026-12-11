// What a person pastes to join a room: the whole link (…/join/CODE), or just the code. Null when there is nothing usable.
export function inviteCodeFrom(input: string): string | null {
  const trimmed = input.trim()
  if (!trimmed) return null
  const match = /\/join\/([^/?#\s]+)/.exec(trimmed)
  const code = match ? match[1] : trimmed
  // A code is a single token (the backend makes 22 URL-safe characters); anything with spaces or slashes is not one.
  if (!/^[A-Za-z0-9_-]+$/.test(code)) return null
  return code
}
