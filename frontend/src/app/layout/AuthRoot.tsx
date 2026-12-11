import { Outlet } from 'react-router-dom'
import { AuthProvider } from '../../features/auth'

// The account is shared by every screen, the full-window room included, so it sits above both layouts.
export function AuthRoot() {
  return (
    <AuthProvider>
      <Outlet />
    </AuthProvider>
  )
}
