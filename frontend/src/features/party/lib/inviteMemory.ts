// The invitation code of a room is kept for this browser tab, so a member whose seat ran out (a long break in the connection) can join
// again without asking for the link once more. It is a convenience: with no storage, nothing is remembered.
const key = (roomId: string) => `invite:${roomId}`

export function rememberInvite(roomId: string, code: string, storage: Pick<Storage, 'setItem'> | undefined = safeStorage()) {
  try {
    storage?.setItem(key(roomId), code)
  } catch {
    // Storage can be full or blocked.
  }
}

export function recallInvite(roomId: string, storage: Pick<Storage, 'getItem'> | undefined = safeStorage()): string | null {
  try {
    return storage?.getItem(key(roomId)) ?? null
  } catch {
    return null
  }
}

function safeStorage(): Storage | undefined {
  try {
    return typeof sessionStorage === 'undefined' ? undefined : sessionStorage
  } catch {
    return undefined
  }
}
