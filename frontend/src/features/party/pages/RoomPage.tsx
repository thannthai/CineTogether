import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { errorMessage } from '../../../shared/lib/apiError'
import { useAsync } from '../../../shared/lib/useAsync'
import { useMediaQuery } from '../../../shared/lib/useMediaQuery'
import { useNow } from '../../../shared/lib/useNow'
import { Icon } from '../../../shared/ui/Icon'
import { useAuth, useAuthDialog } from '../../auth'
import { getMovieCached } from '../../catalog'
import { endRoom, joinByInvite, joinPublic, kickMember, leaveRoom, transferHost } from '../api/roomsApi'
import { ChangeMovieModal } from '../components/ChangeMovieModal'
import { HostLeaveModal } from '../components/HostLeaveModal'
import { MemberTile } from '../components/MemberTile'
import { NowPlayingBar } from '../components/NowPlayingBar'
import { RoomHeader } from '../components/RoomHeader'
import { RoomNotice } from '../components/RoomNotice'
import { RoomPlayer } from '../components/RoomPlayer'
import { RoomSidebar, type SideTab } from '../components/RoomSidebar'
import { useRoomMedia } from '../hooks/useRoomMedia'
import { useRoomSession } from '../hooks/useRoomSession'
import { formatLeft, shouldWarn, timeLeftMs } from '../lib/expiry'
import { recallInvite } from '../lib/inviteMemory'
import { amHost, buildMembers, chatLines, clockLabel, myUserId } from '../lib/roomModel'
import { noticeKindOf, parsePreview } from '../lib/roomNotice'
import { commandErrorMessage } from '../lib/roomErrors'
import { roomTitle } from '../lib/roomText'
import type { RoomCommand } from '../../watch'
import '../party.css'

// The room: the shared player, the people, the chat. Everything comes from the server through the room session; this screen only shows
// it and passes on what the user does.
export function RoomPage() {
  const { roomId = '' } = useParams()
  const navigate = useNavigate()
  const auth = useAuth()
  const { openLogin } = useAuthDialog()
  const [params] = useSearchParams()
  const session = useRoomSession(roomId, auth.status === 'signedIn')
  const { state, sendPlayback } = session
  const { snapshot, playback } = state

  const [tab, setTab] = useState<SideTab>('chat')
  const [sheetOpen, setSheetOpen] = useState(false)
  // On a wide screen the side panel can be hidden; the messages that came meanwhile are counted on its button.
  const [sideHidden, setSideHidden] = useState(false)
  const [seenCount, setSeenCount] = useState(0)
  const [changing, setChanging] = useState(false)
  const [leaving, setLeaving] = useState(false)
  const [toast, setToast] = useState<string | null>(null)
  const [rejoinError, setRejoinError] = useState<string | null>(null)
  const now = useNow(30_000)
  const narrow = useMediaQuery('(max-width: 900px)')

  const goBack = useCallback(() => navigate('/together'), [navigate])
  const tell = useCallback((message: string) => {
    setToast(message)
    window.setTimeout(() => setToast((current) => (current === message ? null : current)), 5000)
  }, [])

  const selection = playback?.selection ?? null
  const movie = useAsync(
    () => (selection ? getMovieCached(selection.providerKey, selection.movieId).catch(() => null) : Promise.resolve(null)),
    `room-movie:${selection?.providerKey}/${selection?.movieId}`,
  )
  const detail = movie.status === 'ready' ? movie.data : null

  useEffect(() => {
    document.title = 'Phòng xem chung - CineTogether'
    return () => {
      document.title = 'CineTogether'
    }
  }, [])

  // The Host's controls: each is sent to the room, which answers with the new shared state.
  const onCommand = useCallback(
    (command: RoomCommand) => {
      sendPlayback(command).catch((failure: unknown) => tell(commandErrorMessage(failure)))
    },
    [sendPlayback, tell],
  )

  // The call of the room: joined as soon as the room is known, left when the room is closed to this user (kicked, ended, replaced) or on leaving.
  const media = useRoomMedia(roomId, auth.status === 'signedIn' && snapshot !== null && !state.closed, tell)

  const members = useMemo(() => (snapshot ? buildMembers(snapshot) : []), [snapshot])
  const meUserId = snapshot ? myUserId(snapshot) : null
  const lines = useMemo(() => chatLines(state.messages, meUserId), [state.messages, meUserId])

  // ---- screens that replace the room ----

  const preview = import.meta.env.DEV ? parsePreview(params.get('preview')) : null
  const backButton = (
    <Link to="/together" className="btn primary">
      Về trang Xem chung
    </Link>
  )

  if (preview) {
    return (
      <div className="room">
        <RoomNotice kind={preview}>{backButton}</RoomNotice>
      </div>
    )
  }
  if (auth.status === 'loading') {
    return (
      <div className="room">
        <div className="room-blocked" role="status">
          <span className="party-spinner" aria-hidden="true" />
        </div>
      </div>
    )
  }
  if (auth.status === 'signedOut') {
    return (
      <div className="room">
        <RoomNotice kind="signedOut">
          <button className="btn primary" onClick={openLogin}>
            Đăng nhập
          </button>
        </RoomNotice>
      </div>
    )
  }

  if (state.closed) {
    const closed = state.closed
    const rejoin = async () => {
      setRejoinError(null)
      try {
        // The invitation code kept from when this tab joined; a public room can be joined by its id.
        const code = recallInvite(roomId)
        await (code ? joinByInvite(code) : joinPublic(roomId))
        session.reconnect()
      } catch (failure) {
        setRejoinError(errorMessage(failure))
      }
    }
    return (
      <div className="room">
        <RoomNotice kind={noticeKindOf(closed)} endReason={closed.kind === 'ended' ? closed.reason : undefined}>
          {closed.kind === 'replaced' && (
            <button className="btn primary" onClick={session.reconnect}>
              Dùng ở đây
            </button>
          )}
          {(closed.kind === 'notMember' || closed.kind === 'kicked') && (
            <button className="btn primary" onClick={() => void rejoin()}>
              Vào lại phòng
            </button>
          )}
          {rejoinError && (
            <p className="dialog-error" role="alert">
              <Icon name="alert" size={16} /> {rejoinError}
            </p>
          )}
          {closed.kind === 'authFailed' ? (
            <button className="btn primary" onClick={() => void auth.signOut()}>
              Đăng xuất
            </button>
          ) : (
            <Link to="/together" className={closed.kind === 'replaced' || closed.kind === 'notMember' || closed.kind === 'kicked' ? 'btn secondary' : 'btn primary'}>
              Về trang Xem chung
            </Link>
          )}
        </RoomNotice>
      </div>
    )
  }

  // Not connected to the room for the first time yet: nothing to show but that we are on the way.
  if (!snapshot || !playback) {
    return (
      <div className="room">
        <div className="room-blocked" role="status">
          <div className="blocked-card">
            <span className="party-spinner" aria-hidden="true" />
            <p>{state.connection === 'reconnecting' ? 'Đang thử kết nối lại…' : 'Đang vào phòng…'}</p>
            {backButton}
          </div>
        </div>
      </div>
    )
  }

  // ---- the room ----

  const isHost = amHost(snapshot)
  const open = state.connection === 'open'
  const online = members.filter((member) => member.online).length
  const hostName = members.find((member) => member.host)?.name ?? null
  // The Host lost the connection: the playback was stopped where it had got to, and waits for them (or the next Host).
  const hostAway = members.some((member) => member.host && !member.online)
  const leftMs = timeLeftMs(snapshot.room.expiresAt, now, state.clockOffsetMs)
  const episode = selection?.episodeId ? detail?.episodes.find((e) => e.episodeId === selection.episodeId)?.title : null
  const subtitle = [detail?.releaseYear, detail && detail.episodes.length > 1 ? episode : null].filter(Boolean).join(' · ')

  // The side panel: a column on a wide screen (hidden or shown), a sheet on a small one. The two tools in the header open it on a tab, and
  // close it when pressed again on the tab that is showing.
  const panelVisible = narrow ? sheetOpen : !sideHidden
  const panel = panelVisible ? tab : null
  const pressTool = (next: SideTab) => {
    if (panelVisible && tab === next) {
      if (narrow) setSheetOpen(false)
      else setSideHidden(true)
      return
    }
    setTab(next)
    if (narrow) setSheetOpen(true)
    else setSideHidden(false)
  }
  const unread = panel === 'chat' ? 0 : Math.max(0, state.messages.length - seenCount)
  // What is on screen is read: the count starts again from there.
  const messageCount = state.messages.length
  if (panel === 'chat' && seenCount !== messageCount) setSeenCount(messageCount)
  const pickEpisode = (episodeId: string) => {
    if (!selection) return
    sendPlayback({ action: 'SELECT', selection: { ...selection, episodeId } }).catch((failure: unknown) => tell(commandErrorMessage(failure)))
  }

  const afterHostAction = async (action: () => Promise<unknown>) => {
    try {
      await action()
      session.requestSnapshot()
    } catch (failure) {
      tell(errorMessage(failure))
    }
  }

  const leaveAndGo = async () => {
    await leaveRoom(roomId)
    goBack()
  }

  const leave = () => {
    if (isHost) {
      setLeaving(true)
      return
    }
    leaveRoom(roomId)
      .catch((failure: unknown) => tell(errorMessage(failure)))
      .then(goBack)
  }

  return (
    <div className="room">
      <RoomHeader title={roomTitle(hostName)} visibility={snapshot.room.visibility} inviteCode={snapshot.room.inviteCode} online={online} onLeave={leave} panel={panel} unread={unread} onTool={pressTool} />

      {!open && (
        <div className="room-banner warn" role="status">
          <Icon name="refresh" size={16} /> Mất kết nối. Đang thử kết nối lại…
        </div>
      )}
      {open && !isHost && hostAway && (
        <div className="room-banner warn" role="status">
          <Icon name="refresh" size={16} /> Host đang kết nối lại. Phòng tạm dừng cho tới khi Host bấm phát.
        </div>
      )}
      {open && shouldWarn(leftMs) && (
        <div className="room-banner warn" role="status">
          <Icon name="alert" size={16} /> Phòng sẽ đóng sau {formatLeft(leftMs)} (lúc {clockLabel(snapshot.room.expiresAt)}).
        </div>
      )}
      {media.status === 'failed' && (
        <div className="room-banner warn" role="status">
          <Icon name="alert" size={16} /> Chưa vào được cuộc gọi camera và micro. Xem phim vẫn bình thường.
          <button className="chip-btn" onClick={media.retry}>
            Thử lại
          </button>
        </div>
      )}
      {media.audioBlocked && (
        <div className="room-banner warn" role="status">
          <Icon name="alert" size={16} /> Trình duyệt đang chặn tiếng của cuộc gọi.
          <button className="chip-btn" onClick={media.enableAudio}>
            Bật tiếng
          </button>
        </div>
      )}
      {toast && (
        <div className="room-banner warn" role="alert">
          <Icon name="alert" size={16} /> {toast}
        </div>
      )}

      <div className={`party-room-body ${sideHidden ? 'side-hidden' : ''}`}>
        <section className="room-stage">
          <RoomPlayer
            playback={playback}
            clockOffsetMs={state.clockOffsetMs}
            canControl={isHost && open}
            posterUrl={detail?.backdropUrl ?? detail?.posterUrl ?? null}
            onCommand={onCommand}
            onPickMovie={() => setChanging(true)}
          />
          <NowPlayingBar
            title={detail?.title ?? (selection ? 'Đang tải…' : 'Chưa chọn phim')}
            subtitle={subtitle}
            posterUrl={detail?.posterUrl ?? null}
            canChange={isHost && open}
            onChange={() => setChanging(true)}
            episodes={detail ? { list: detail.episodes, currentId: selection?.episodeId ?? null, onPick: pickEpisode } : null}
            media={media}
          />
          <div className="room-strip" aria-label="Mọi người trong phòng">
            {members.map((member) => (
              <MemberTile key={member.membershipId} member={member} media={media.peers.get(member.userId)} />
            ))}
          </div>
        </section>

        <RoomSidebar
          tab={tab}
          onTab={setTab}
          members={members}
          peers={media.peers}
          messages={lines}
          isHost={isHost}
          capacity={snapshot.room.capacity}
          canSend={open}
          onSend={session.sendChat}
          onKick={(membershipId) => void afterHostAction(() => kickMember(roomId, membershipId))}
          onTransfer={(membershipId) => void afterHostAction(() => transferHost(roomId, membershipId))}
          sheetOpen={sheetOpen}
          onCloseSheet={() => setSheetOpen(false)}
        />
      </div>

      {changing && (
        <ChangeMovieModal
          current={selection}
          onClose={() => setChanging(false)}
          onConfirm={async (picked) => {
            try {
              await session.sendPlayback({ action: 'SELECT', selection: picked.selection })
              setChanging(false)
            } catch (failure) {
              throw new Error(commandErrorMessage(failure))
            }
          }}
        />
      )}

      {leaving && (
        <HostLeaveModal
          candidates={members.filter((member) => member.online && !member.me)}
          othersCount={members.filter((member) => !member.me).length}
          onClose={() => setLeaving(false)}
          onLeave={leaveAndGo}
          onTransferAndLeave={async (membershipId) => {
            await transferHost(roomId, membershipId)
            await leaveAndGo()
          }}
          onEndRoom={async () => {
            await endRoom(roomId)
            goBack()
          }}
        />
      )}
    </div>
  )
}
