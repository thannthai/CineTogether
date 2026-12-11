// The room ends at `expiresAt` (FR-ROOM-11). The warning starts this long before.
export const WARN_BEFORE_MS = 15 * 60 * 1000

// Milliseconds left on the server's clock; never negative.
export function timeLeftMs(expiresAt: string, nowMs: number, offsetMs: number): number {
  return Math.max(0, Date.parse(expiresAt) - (nowMs + offsetMs))
}

export const shouldWarn = (leftMs: number): boolean => leftMs <= WARN_BEFORE_MS

// "12 phút" / "1 phút" / "dưới 1 phút": rounded up, so the text never says 0 while there is still time.
export function formatLeft(leftMs: number): string {
  const minutes = Math.ceil(leftMs / 60000)
  return minutes <= 0 ? 'dưới 1 phút' : `${minutes} phút`
}
