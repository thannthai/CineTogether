import { useState } from 'react'
import { errorMessage } from '../../../shared/lib/apiError'
import { Icon } from '../../../shared/ui/Icon'
import { Modal } from '../../../shared/ui/Modal'
import type { RoomMember } from '../lib/roomModel'
import { Avatar } from './MemberTile'

type Props = {
  // The members the Host can hand the room to: the ones who are connected now.
  candidates: RoomMember[]
  // Anybody else who holds a seat, connected or only reserved. Without them the room ends when the Host leaves (watch-party.md §5.2, case C).
  othersCount: number
  onClose: () => void
  onLeave: () => Promise<void>
  onTransferAndLeave: (membershipId: string) => Promise<void>
  onEndRoom: () => Promise<void>
}

type Step = 'choose' | 'pick'

// FR-ROOM-07: a Host who leaves decides what happens to the room: hand it over, simply go (the room picks the next Host), or end it.
export function HostLeaveModal({ candidates, othersCount, onClose, onLeave, onTransferAndLeave, onEndRoom }: Props) {
  const [step, setStep] = useState<Step>('choose')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const run = async (action: () => Promise<void>) => {
    setBusy(true)
    setError(null)
    try {
      await action()
    } catch (failure) {
      setError(errorMessage(failure))
      setBusy(false)
    }
  }

  return (
    <Modal onClose={onClose} labelledBy="leave-title">
      <h2 id="leave-title">Bạn là Host của phòng</h2>
      {othersCount === 0 ? (
        <>
          <p>Bạn là người duy nhất trong phòng nên rời đi là phòng đóng.</p>
          <div className="dialog-actions">
            <button className="btn secondary" disabled={busy} onClick={onClose}>
              Huỷ
            </button>
            <button className="btn primary" disabled={busy} onClick={() => void run(onEndRoom)}>
              Kết thúc phòng
            </button>
          </div>
        </>
      ) : step === 'choose' ? (
        <>
          <p>{candidates.length > 0 ? 'Rời phòng thì người vào sớm nhất sẽ làm Host mới.' : 'Rời phòng thì phòng chờ Host mới, ai kết nối lại trước sẽ làm Host.'}</p>
          <div className="dialog-actions stack">
            <button className="btn secondary" disabled={busy} onClick={onClose}>
              Huỷ
            </button>
            <button className="btn secondary" disabled={busy || candidates.length === 0} title={candidates.length === 0 ? 'Chưa có ai khác đang kết nối' : undefined} onClick={() => setStep('pick')}>
              Chuyển quyền
            </button>
            <button className="btn secondary" disabled={busy} onClick={() => void run(onLeave)}>
              Rời phòng
            </button>
            <button className="btn primary" disabled={busy} onClick={() => void run(onEndRoom)}>
              Kết thúc phòng
            </button>
          </div>
        </>
      ) : (
        <>
          <p>Chọn người sẽ làm Host:</p>
          <ul className="host-pick">
            {candidates.map((member) => (
              <li key={member.membershipId}>
                <Avatar name={member.name} tone={member.tone} size={36} />
                <span className="host-pick-name">{member.name}</span>
                <button className="btn secondary" disabled={busy} onClick={() => void run(() => onTransferAndLeave(member.membershipId))}>
                  Chuyển
                </button>
              </li>
            ))}
          </ul>
        </>
      )}
      {error && (
        <p className="dialog-error" role="alert">
          <Icon name="alert" size={16} /> {error}
        </p>
      )}
    </Modal>
  )
}
