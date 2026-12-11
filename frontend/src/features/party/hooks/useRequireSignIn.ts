import { useCallback } from 'react'
import { useAuth, useAuthDialog } from '../../auth'

// Rooms need an account: runs `action` for a signed-in user, and opens the login dialog for anybody else.
export function useRequireSignIn() {
  const auth = useAuth()
  const { openLogin } = useAuthDialog()
  return useCallback(
    (action: () => void) => {
      if (auth.status === 'signedIn') action()
      else openLogin()
    },
    [auth.status, openLogin],
  )
}
