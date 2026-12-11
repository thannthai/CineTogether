import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { Modal } from '../../../shared/ui/Modal'
import { inviteCodeFrom } from '../lib/invite'

// "Tham gia bằng link": the whole link (a bare code is accepted too, quietly). It leads to the join page, which does the joining.
export function JoinByLinkModal({ onClose }: { onClose: () => void }) {
  const navigate = useNavigate()
  const [value, setValue] = useState('')
  const [invalid, setInvalid] = useState(false)

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const code = inviteCodeFrom(value)
    if (!code) {
      setInvalid(true)
      return
    }
    navigate(`/join/${code}`)
  }

  return (
    <Modal onClose={onClose} labelledBy="join-link-title">
      <form onSubmit={submit}>
        <h2 id="join-link-title">Tham gia bằng link</h2>
        <input
          className="dialog-input"
          value={value}
          onChange={(event) => {
            setValue(event.target.value)
            setInvalid(false)
          }}
          placeholder="https://…/join/…"
          aria-label="Link mời"
          aria-invalid={invalid}
          autoFocus
        />
        {invalid && (
          <p className="dialog-error" role="alert">
            Link này không đúng. Hãy dán lại link mời.
          </p>
        )}
        <div className="dialog-actions">
          <button type="button" className="btn secondary" onClick={onClose}>
            Huỷ
          </button>
          <button type="submit" className="btn primary" disabled={!value.trim()}>
            Vào phòng
          </button>
        </div>
      </form>
    </Modal>
  )
}
