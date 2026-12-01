import { useMemo, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { Icon } from '../../../shared/ui/Icon'
import { Modal } from '../../../shared/ui/Modal'
import { ChangeMovieModal } from '../components/ChangeMovieModal'
import { MediaBar } from '../components/MediaBar'
import { NowPlayingBar } from '../components/NowPlayingBar'
import { MemberTile } from '../components/MemberTile'
import { RoomHeader } from '../components/RoomHeader'
import { RoomPlayer } from '../components/RoomPlayer'
import { RoomSidebar, type SideTab } from '../components/RoomSidebar'
import { clockNow, ROOM, SAMPLE_CHAT, SAMPLE_MOVIES, sampleMembers, type ChatMessage, type RoomMember, type SampleMovie } from '../lib/mockRoom'
import { parseRoomView, ROOM_STATES } from '../lib/roomView'
import '../party.css'

// The room screen with sample data and no backend: nothing is sent anywhere. Camera and microphone are drawn from a
// design that is outside the MVP. ?role=viewer, ?state=... and ?chat=empty show the other states.
export function RoomPage() {
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const view = useMemo(() => parseRoomView(params), [params])
  const { role, state } = view

  const [members, setMembers] = useState<RoomMember[]>(() => sampleMembers(role))
  const [messages, setMessages] = useState<ChatMessage[]>(view.emptyChat ? [] : SAMPLE_CHAT)
  const [movie, setMovie] = useState<SampleMovie>(SAMPLE_MOVIES[0])
  const [episode, setEpisode] = useState<number | null>(null)
  const [tab, setTab] = useState<SideTab>('chat')
  const [sheetOpen, setSheetOpen] = useState(false)
  const [changing, setChanging] = useState(false)
  const [leaving, setLeaving] = useState(false)

  // The role, the state and the chat are read from the address; changing them restarts the sample.
  const sampleKey = `${role}-${view.emptyChat}`
  const [lastKey, setLastKey] = useState(sampleKey)
  if (lastKey !== sampleKey) {
    setLastKey(sampleKey)
    setMembers(sampleMembers(role))
    setMessages(view.emptyChat ? [] : SAMPLE_CHAT)
  }

  const me = members.find((member) => member.me)
  const updateMe = (change: Partial<RoomMember>) =>
    setMembers((list) => list.map((member) => (member.me ? { ...member, ...change } : member)))
  const online = members.filter((member) => member.online).length

  const send = (text: string) =>
    setMessages((list) => [...list, { id: Date.now(), name: me?.name ?? 'Bạn', me: true, text, time: clockNow() }])
  const kick = (id: string) => setMembers((list) => list.filter((member) => member.id !== id))
  const transfer = (id: string) =>
    setMembers((list) => list.map((member) => ({ ...member, host: member.id === id })))

  const setState = (key: string, value: string) => {
    const next = new URLSearchParams(params)
    next.set(key, value)
    setParams(next, { replace: true })
  }

  const leave = () => (role === 'host' ? setLeaving(true) : navigate('/together'))
  const openSheet = (next: SideTab) => {
    setTab(next)
    setSheetOpen(true)
  }

  const blocked = state === 'full' || state === 'ended'

  return (
    <div className="room">
      <RoomHeader online={online} onLeave={leave} />

      {state === 'reconnecting' && (
        <div className="room-banner warn" role="status">
          <Icon name="refresh" size={16} /> Mất kết nối. Đang thử kết nối lại…
        </div>
      )}

      {blocked ? (
        <div className="room-blocked">
          <div className="blocked-card">
            <span className="blocked-art" aria-hidden="true">
              {state === 'full' ? '🎟️' : '🌙'}
            </span>
            <h2>{state === 'full' ? 'Phòng đã đầy' : 'Phòng đã kết thúc'}</h2>
            <p>
              {state === 'full'
                ? `Phòng này đang có ${ROOM.capacity}/${ROOM.capacity} người. Hãy thử lại sau ít phút hoặc nhờ bạn bè nhường chỗ nhé.`
                : 'Buổi xem phim này đã kết thúc. Bạn có thể tạo một phòng mới để xem tiếp cùng bạn bè.'}
            </p>
            <Link to="/together" className="btn primary">
              Về trang Xem chung
            </Link>
          </div>
        </div>
      ) : (
        <div className="party-room-body">
          <section className="room-stage">
            <RoomPlayer movie={movie} episode={episode} role={role} state={state} />
            <NowPlayingBar movie={movie} episode={episode} canChange={role === 'host'} onChange={() => setChanging(true)}>
              <MediaBar
                micOn={me?.micOn ?? false}
                camOn={me?.camOn ?? false}
                chatBadge={sheetOpen ? 0 : messages.length}
                onMic={() => updateMe({ micOn: !me?.micOn })}
                onCam={() => updateMe({ camOn: !me?.camOn })}
                onChat={() => openSheet('chat')}
                onPeople={() => openSheet('people')}
              />
            </NowPlayingBar>
            <div className="room-strip" aria-label="Mọi người trong phòng">
              {members.map((member) => (
                <MemberTile key={member.id} member={member} />
              ))}
            </div>
          </section>

          <RoomSidebar
            tab={tab}
            onTab={setTab}
            members={members}
            messages={messages}
            role={role}
            capacity={ROOM.capacity}
            onSend={send}
            onKick={kick}
            onTransfer={transfer}
            sheetOpen={sheetOpen}
            onCloseSheet={() => setSheetOpen(false)}
          />
        </div>
      )}

      {changing && (
        <ChangeMovieModal
          currentId={movie.id}
          onClose={() => setChanging(false)}
          onConfirm={(next, nextEpisode) => {
            setMovie(next)
            setEpisode(nextEpisode)
            setChanging(false)
          }}
        />
      )}

      {leaving && (
        <Modal onClose={() => setLeaving(false)} labelledBy="leave-title">
          <h2 id="leave-title">Bạn là Host của phòng</h2>
          <p>Bạn muốn làm gì trước khi rời đi?</p>
          <div className="dialog-actions stack">
            <button className="btn secondary" onClick={() => setLeaving(false)}>
              Huỷ
            </button>
            <button className="btn secondary" onClick={() => navigate('/together')}>
              Chuyển quyền Host rồi rời
            </button>
            <button className="btn primary" onClick={() => navigate('/together')}>
              Rời phòng
            </button>
          </div>
        </Modal>
      )}

      {import.meta.env.DEV && (
        <div className="room-preview" aria-label="Chỉ có khi phát triển: chọn trạng thái để xem thử">
          <span>Xem thử:</span>
          <select value={role} onChange={(event) => setState('role', event.target.value)} aria-label="Vai trò">
            <option value="host">Host</option>
            <option value="viewer">Người xem</option>
          </select>
          <select value={state} onChange={(event) => setState('state', event.target.value)} aria-label="Trạng thái">
            {ROOM_STATES.map((item) => (
              <option key={item.key} value={item.key}>
                {item.label}
              </option>
            ))}
          </select>
          <select value={view.emptyChat ? 'empty' : 'full'} onChange={(event) => setState('chat', event.target.value)} aria-label="Chat">
            <option value="full">Chat có tin</option>
            <option value="empty">Chat trống</option>
          </select>
        </div>
      )}
    </div>
  )
}
