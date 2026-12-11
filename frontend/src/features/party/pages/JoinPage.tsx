import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { errorMessage } from '../../../shared/lib/apiError'
import { Icon } from '../../../shared/ui/Icon'
import { useAuth, useAuthDialog } from '../../auth'
import { joinByInvite } from '../api/roomsApi'
import { rememberInvite } from '../lib/inviteMemory'
import '../party.css'

// /join/:inviteCode, the link people are sent. A visitor signs in first and stays on this page; then the join happens by itself.
export function JoinPage() {
  const { inviteCode = '' } = useParams()
  const navigate = useNavigate()
  const auth = useAuth()
  const { openLogin, openRegister } = useAuthDialog()
  const [error, setError] = useState<string | null>(null)
  const started = useRef(false)

  useEffect(() => {
    if (auth.status !== 'signedIn' || started.current) return
    started.current = true
    joinByInvite(inviteCode)
      .then((room) => {
        rememberInvite(room.roomId, inviteCode)
        navigate(`/rooms/${room.roomId}`, { replace: true })
      })
      .catch((failure: unknown) => setError(errorMessage(failure)))
  }, [auth.status, inviteCode, navigate])

  if (error) {
    return (
      <section className="status-page page-width" role="alert">
        <Icon name="alert" size={26} />
        <h1>Không vào được phòng</h1>
        <p>{error}</p>
        <Link className="btn primary" to="/together">
          Về trang Xem chung
        </Link>
      </section>
    )
  }
  if (auth.status === 'signedOut') {
    return (
      <section className="status-page page-width">
        <Icon name="people" size={26} />
        <h1>Bạn được mời vào một phòng xem phim</h1>
        <p>Đăng nhập hoặc tạo tài khoản để vào phòng.</p>
        <div className="join-actions">
          <button className="btn primary" onClick={openLogin}>
            Đăng nhập
          </button>
          <button className="btn secondary" onClick={openRegister}>
            Đăng ký
          </button>
        </div>
      </section>
    )
  }
  return (
    <section className="status-page page-width" role="status">
      <span className="spinner" aria-hidden="true" />
      <p>Đang vào phòng…</p>
    </section>
  )
}
