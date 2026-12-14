# Kế hoạch Watch Party (từ đầu đến hết)

## Context

Watch Alone đã xong và đã deploy. Phase tiếp theo trong `docs/development/progress.md` là Watch Party, gồm 4 milestone chưa
làm: Room Management, Public Room Discovery & Preview, WebSocket & Synchronized Playback, Realtime Chat & Connection
Recovery (cộng Integration Testing & Deployment ở cuối).

Hiện trạng đã kiểm tra bằng code:
- Tài liệu đầy đủ: `requirements.md` §3.3–3.8, `watch-party.md` §2–7, `api.md` §2.3, §2.4, §3, `database.md`.
- Database: 4 bảng phòng đã có trong `V1__initial_schema.sql` (có đủ CHECK và index), chưa có entity.
- Backend: chỉ có module `identity` và `catalog`. Chưa có module phòng, chưa có WebSocket.
- Frontend: `features/party` chỉ có `/together` (mẫu) và `/rooms/:roomId` (mock, dữ liệu giả, chưa gọi API).

Nguyên tắc xuyên suốt (từ `CLAUDE.md` và `watch-party.md`):
- **Một engine chung** cho PRIVATE và PUBLIC. Visibility chỉ ảnh hưởng cách vào phòng (mã mời / roomId) và khám phá.
- Mọi thao tác lên phòng đang có: **một transaction ngắn, khoá hàng `watch_rooms` trước** (`SELECT … FOR UPDATE`), rồi
  kiểm hạn, chuẩn hoá hết hạn, kiểm quyền, áp dụng, commit, **sau đó mới broadcast** (§7.4). Create Room là ngoại lệ.
- Gọi provider phim **ngoài transaction**.
- TDD chọn lọc: viết test RED trước cho quy tắc nghiệp vụ và việc rủi ro cao (quyền, đồng thời, rò rỉ phòng riêng tư).
- Mỗi bước nhỏ: dừng sau RED và sau GREEN, giải thích bằng tiếng Việt. Không commit; mình viết sẵn commit message.
- Đổi hợp đồng API hay quy tắc nghiệp vụ thì hỏi trước khi sửa tài liệu. Cuối mỗi giai đoạn cập nhật `progress.md`.

## Quyết định đã chốt (2026-12-01)

Cả sáu quyết định dưới đây đã được bạn đồng ý; D2 là thay đổi phạm vi.

| # | Quyết định | Đã chọn |
|---|---|---|
| D1 | Cấu trúc module | **Một module `watchparty`** (đủ chat bên trong, theo `architecture.md` §4), layout `application/ domain/ persistence/ web/` như `identity`, thêm `ws/`. Chỉ tách `messaging` nếu thấy cần. |
| D2 | Camera/micro | **Đã chốt: làm thật**, thành Giai đoạn 7 (WebRTC, tín hiệu qua WebSocket sẵn có, STUN/TURN). Đây là thay đổi phạm vi: khi tới giai đoạn đó phải sửa `requirements.md` §7, `api.md` §3, `CLAUDE.md` (hỏi bạn trước khi sửa). Không chặn các giai đoạn 1 đến 6. |
| D3 | Rate limit cho `/public-rooms` (429 `RATE_LIMITED`) | Bộ đếm cửa sổ cố định trong bộ nhớ, **không thêm thư viện** (một instance, theo `CLAUDE.md`). |
| D4 | Sweeper (§8 `watch-party.md`) | `@Scheduled` mỗi 5 giây, dùng chung đường chuyển trạng thái có khoá với xử lý lười. |
| D5 | Ngưỡng lệch phát (drift) | Bắt đầu 1,5 giây, chỉnh sau khi thử thật (đã ghi là quyết định mở). |
| D6 | Validate `selection` | `catalog` mở ra một kiểu public ở package gốc (ví dụ kiểm tra movie/episode tồn tại), `watchparty` chỉ dùng kiểu đó. Giữ `ModularityTests` xanh. |

## Checklist theo giai đoạn

### Giai đoạn 0 — Chuẩn bị (nhỏ, 1 phiên)
- [x] Chốt D1–D6 với bạn; ghi vào `progress.md`.
- [ ] Đọc `api.md` §1.2 (danh sách mã lỗi) để dùng đúng `ROOM_NOT_FOUND`, `ROOM_ENDED`, `ROOM_FULL`, `HOST_ONLY`…
- [x] Tạo khung module `watchparty` (package rỗng), `ModularityTests` vẫn xanh. (Đã có `watchparty/domain`; toàn bộ 238 test xanh.)
- [ ] Hằng số cấu hình qua `application.yaml`: sức chứa 6, giữ chỗ 30 giây, phòng rỗng 15 phút, tối đa 4 giờ.

### Giai đoạn 1 — Room Management (REST) [milestone 3]
Mỗi dòng là một bước nhỏ, theo thứ tự.
- [x] 1.1 Quy tắc thuần (unit test, không DB), tách nhỏ:
  - [x] 1.1a Trạng thái hiệu lực của membership và việc chiếm chỗ (`MembershipRules`; DISCONNECTED quá hạn = EXPIRED, đúng
        hạn là hết). Commit `c47057a`.
  - [x] 1.1b Chọn Host kế nhiệm (`HostSuccession`): CONNECTED vào sớm nhất, hoà thì id nhỏ hơn (id so theo byte như PostgreSQL,
        không dùng `UUID.compareTo`). Commit `b8fb49e`.
  - [x] 1.1c Hạn của phòng (`RoomPolicy`, `EndReason`): 4 giờ tối đa, 15 phút phòng rỗng, 30 giây giữ chỗ; "hạn nào tới trước" và lý do
        kết thúc, hoà thì `MAX_LIFETIME`. Commit `feat(backend): decide when a room runs out of time`. Giá trị chưa đọc từ `application.yaml` (mục cấu hình của Giai đoạn 0 vẫn mở).
  - [x] 1.1d Sinh mã mời (`InviteCodes`): 16 byte từ `SecureRandom`, Base64 URL-safe không đệm, 22 ký tự. Commit `feat(backend): generate unguessable invitation codes`.
- [x] 1.2 Entity + repository (Testcontainers `postgres:17`, `ddl-auto: validate` vẫn qua), tách nhỏ:
  - [x] 1.2a `WatchRoom` + `WatchRooms` (entity, repository), `Visibility`, `RoomStatus`; hàm dựng `WatchRoom.create` (ACTIVE,
        `expires_at` theo `RoomPolicy`, `empty_since = created_at`). Commit `feat(backend): map the watch_rooms table`.
  - [x] 1.2b `RoomMembership` + `RoomMemberships`; hàm dựng `RoomMembership.reserve` (DISCONNECTED, giữ chỗ 30 giây theo `RoomPolicy`);
        test chứng minh `UNIQUE (room_id, user_id)` chặn thành viên trùng. Commit `feat(backend): map the room_memberships table`.
  - [x] 1.2c `RoomPlaybackState` + `RoomPlaybackStates`, `PlaybackStatus`, `MovieSelection`; hàm dựng `initial` (PAUSED, vị trí 0,
        version 0, kèm phim nếu có). Commit `feat(backend): map the room_playback_states table`.
  - [x] 1.2d (dọn dẹp, trước 1.3) Gom `domain` của `watchparty` theo khái niệm: `room`, `membership`, `playback`. Chỉ đổi package,
        không đổi hành vi (269 test vẫn xanh). Commit `refactor(backend): group the watchparty domain by concept`.
- [x] 1.3 `POST /rooms`: tạo phòng + membership giữ chỗ của người tạo + playback state, **một transaction**; `visibility` mặc định
      PRIVATE; `selection` tuỳ chọn, validate qua provider **trước** transaction. Tách nhỏ:
  - [x] 1.3a `catalog` mở một kiểu public ở package gốc (`MovieSelectionCheck`) để kiểm tra lựa chọn phim (phim và tập có tồn tại
        không); `watchparty` chỉ dùng kiểu đó (D6). Lỗi provider được ném tiếp, ra 503 `PROVIDER_UNAVAILABLE` qua handler sẵn có.
        Tập chỉ kiểm khi có gửi (có bắt buộc tập cho phim bộ hay không: quyết định ở Giai đoạn 3). Commit `feat(backend): let other modules check a chosen movie`.
  - [x] 1.3b Tầng `application`: `Rooms.create(...)` kiểm tra phim ngoài transaction, rồi ghi ba dòng trong một transaction
        (`TransactionTemplate`); test rollback toàn bộ khi một lần ghi lỗi (`InvalidSelectionException`, `CreatedRoom`,
        `WatchPartyConfig`). Commit `feat(backend): create a room with its seat and first playback state`.
  - [x] 1.3c Tầng `web`: `POST /api/v1/rooms` trả `201` (`roomId`, `visibility`, `inviteCode`, `expiresAt`); lỗi `VALIDATION_ERROR`,
        `INVALID_SELECTION`, `401`, `503`; người trong token là Host và có membership giữ chỗ (`RoomsController`,
        `CreateRoomRequest`, `WatchPartyExceptionHandler`). Đã ghi `INVALID_SELECTION` (400) vào `api.md` §2.3 A. Commit `feat(backend): add POST /rooms to create a room`.
- [x] 1.4 Khung thao tác có khoá (`RoomOperations`): một transaction ngắn, khoá hàng phòng → kiểm hạn (ghi ENDED, commit, rồi mới
      trả `ROOM_ENDED`/410) → chuẩn hoá hết hạn → chạy thao tác → cập nhật `empty_since` → commit. Tách nhỏ:
  - [x] 1.4a Khoá hàng phòng (`WatchRooms.findByIdForUpdate`, `PESSIMISTIC_WRITE`). Test đồng thời: giao dịch thứ hai phải chờ đến khi
        giao dịch đầu commit; khoá phòng này không chặn phòng khác. Commit `feat(backend): lock a room row for the operations on it`.
  - [x] 1.4b Khung `RoomOperations.run(roomId, action)` trả kết quả `Done` / `Ended` / `NotFound` (kiểu sealed): phòng không có thì
        `NotFound`; phòng đã ENDED thì `Ended` và không chạy thao tác; phòng đang ACTIVE thì chạy thao tác, giữ khoá trong lúc chạy
        (`RoomOutcome`, `RoomAction`). Commit `feat(backend): add the frame for operations on a room`.
  - [x] 1.4c Hết hạn lười: phòng quá hạn được ghi ENDED (`MAX_LIFETIME` hoặc `EMPTY_TIMEOUT`, theo `RoomPolicy`), **commit**, rồi mới
        trả `Ended`; việc từ chối không làm rollback ENDED (`WatchRoom.end`). Commit `feat(backend): end a room that is past a deadline when it is touched`.
  - [x] 1.4d Quy tắc thuần chuẩn hoá hết hạn (`RoomNormalization`, `MemberState`): ai hết hạn giữ chỗ (chỉ DISCONNECTED, đúng hạn là hết),
        Host còn đủ tư cách không (CONNECTED hoặc DISCONNECTED còn hạn), người kế nhiệm (`HostSuccession`) hoặc để trống; phòng đang
        chờ Host thì vẫn trống. Commit `feat(backend): work out who ran out of time and who leads the room`.
  - [x] 1.4e Nối chuẩn hoá vào `RoomOperations`: sau kiểm hạn phòng và trước `apply`, đọc các thành viên, đổi DISCONNECTED quá hạn
        thành EXPIRED (kèm `status_changed_at`, xoá hạn), cập nhật `host_user_id` (người kế nhiệm hoặc `NULL`); lưu cùng transaction,
        rollback cùng `apply` nếu lỗi (`RoomMemberships.findByRoomId`, `RoomMembership.expire`, `WatchRoom.changeHost`). Commit `feat(backend): bring a room up to date before an operation runs on it`.
  - [x] 1.4f Sau thao tác: `empty_since` được đặt khi không còn ai CONNECTED, xoá khi có, giữ mốc cũ khi phòng vẫn trống
        (`EmptyRoomClock`, `WatchRoom.changeEmptySince`). Commit `feat(backend): keep the empty-room clock after each operation`.
- [x] 1.5 `POST /rooms/join` bằng `inviteCode`: dùng lại membership, không kéo dài giữ chỗ khi gọi lặp, kích hoạt lại
      LEFT/EXPIRED/REMOVED (joined_at mới), kiểm sức chứa. **Test đồng thời**: nhiều người tranh chỗ cuối, chỉ một thắng
      (lặp nhiều vòng như test upsert của `identity`). Chỉ biến thể `inviteCode`; biến thể `roomId` làm ở 2.1. Tách nhỏ:
  - [x] 1.5a Sức chứa ở **một chỗ** (`RoomPolicy.capacity`, 6) và quy tắc thuần "còn chỗ không" (`RoomCapacity`: đếm CONNECTED và
        DISCONNECTED còn hạn). Commit `feat(backend): count how many slots a room has taken`.
  - [x] 1.5b Nền cho Join: `WatchRooms.findByInviteCode` (tra không khoá), `RoomMemberships.findByRoomIdAndUserId`, và hàm kích hoạt lại
        thành viên (`RoomMembership.rejoin`: DISCONNECTED, `joined_at` mới, hạn 30 giây, xoá `connection_id`). Commit `feat(backend): find a room by its invite code and let a member rejoin`.
  - [x] 1.5c `Rooms.join(userId, inviteCode)` (tầng application, `apply` thật đầu tiên): mã sai thì lỗi; người mới thì giữ chỗ; người đã có
        chỗ hợp lệ thì dùng lại và **không kéo dài hạn**; LEFT/EXPIRED/REMOVED thì vào lại trên cùng dòng; hết chỗ thì `ROOM_FULL`; phòng đã
        kết thúc (`InvalidInviteException`, `RoomFullException`, `RoomEndedException`, `JoinedRoom`). Commit `feat(backend): join a room by its invitation code`.
  - [x] 1.5d Test đồng thời: nhiều luồng tranh chỗ cuối cùng, đúng một người vào được; lặp nhiều vòng; cùng một người Join đồng thời chỉ
        còn một dòng. Đã kiểm tra đột biến: bỏ `@Lock` thì cả hai test đỏ (đặt quá chỗ, và trùng khoá `uq_room_memberships_room_user`). Commit `test(backend): show that one of many joins gets the last slot`.
  - [x] 1.5e Tầng web: `POST /api/v1/rooms/join` (`200`; lỗi `INVALID_INVITE` 404, `ROOM_FULL` 409, `ROOM_ENDED` 410, `VALIDATION_ERROR`, `401`);
        người vào là chủ token (`JoinRoomRequest`, `RoomsController.join`, `WatchPartyExceptionHandler`). Ràng buộc trên yêu cầu dùng
        `@Valid` + `@NotBlank` (cả `CreateRoomRequest`), có handler chung `MethodArgumentNotValidException`; quy ước ghi ở
        `docs/architecture/conventions.md`. Commit `feat(backend): add POST /rooms/join and validate requests with Bean Validation`.
- [x] 1.6 `GET /rooms/{roomId}` (snapshot): chỉ thành viên CONNECTED hoặc DISCONNECTED chưa hết hạn; `members` chỉ gồm slot
      hợp lệ; `hostUserId` null khi chờ Host; kèm `serverTime`.
  - [x] 1.6a Tầng application: `Rooms.snapshot(userId, roomId)` chạy trong khung `RoomOperations.run` (khoá, kiểm hạn, chuẩn hoá rồi mới đọc);
        `RoomSnapshot`, `RoomNotFoundException`, `MembershipRequiredException` (người lạ, LEFT, REMOVED, EXPIRED, hết hạn giữ chỗ đều bị từ chối
        như nhau); tên thành viên qua `identity.DisplayNameLookup` (kiểu public ở gốc module, một truy vấn). 12 test, `./gradlew test` 380 xanh.
  - [x] 1.6b Tầng web: `GET /api/v1/rooms/{roomId}` (200; 403 `MEMBERSHIP_REQUIRED`, 404 `ROOM_NOT_FOUND`, 410 `ROOM_ENDED`, 401).
  - [x] 1.6c Cập nhật `progress.md` và `api.md` §2.3 C (ghi 403/404/410). 386 test xanh.
- [x] 1.7 `POST /rooms/{roomId}/leave`: ba trường hợp A/B/C của Host (chuyển Host / chờ Host / kết thúc `LAST_MEMBER_LEFT`)
      và thành viên thường.
  - [x] 1.7a Luật thuần `LeaveRules.decide` và `LeaveDecision` (`MEMBER_LEFT`, `HOST_TRANSFERRED`, `AWAITING_HOST`, `ROOM_ENDED`): chỉ xét những
        người còn lại, người kế nhiệm theo `HostSuccession`, DISCONNECTED hết hạn không tính. 12 test, `./gradlew test` 398 xanh.
  - [x] 1.7b Tầng application: `RoomMembership.leave`, `Rooms.leave`, `LeaveResult` (người không giữ chỗ: `MembershipRequiredException`, 403); A/B/C ghi đúng `host_user_id`, `end_reason`, `empty_since`. 12 test, `./gradlew test` 410 xanh.
  - [x] 1.7c Tầng web: `POST /rooms/{roomId}/leave` trả `outcome` (`LEFT`, `HOST_TRANSFERRED`, `ROOM_ENDED`) và `newHostUserId` (`RoomsController.leave`; 403/404/410/400/401). 8 test.
  - [x] 1.7d Test đồng thời (`RoomsLeaveConcurrencyTests`, 10 vòng mỗi test): Host và người CONNECTED cuối cùng cùng rời thì đúng một người kết thúc phòng; một người rời nhiều lần cùng lúc thì chỉ một lần thành công, còn lại 403. Đã kiểm tra đột biến: bỏ `@Lock` thì cả hai test đỏ. `./gradlew test` 420 xanh.
  - [x] 1.7e Cập nhật `progress.md` và `api.md` §2.3 E (200 cho cả ba kết quả, 403/404/410). 420 test xanh.
- [x] 1.8 `POST .../transfer-host`, `POST .../members/{id}/kick` (Host không tự kick), `POST .../end`; cả ba yêu cầu Host
      **đang CONNECTED**. Test quyền (người không phải Host bị `HOST_ONLY`/403).
  - [x] 1.8a Cổng kiểm quyền thuần `HostAuthority` (`ALLOWED`, `MEMBERSHIP_REQUIRED`, `HOST_ONLY`: Host đang `CONNECTED` mới được) và `Rooms.end`
        (`HostOnlyException`; kiểm quyền chạy dưới khoá phòng qua `requireConnectedHost`, dùng lại cho transfer và kick). 16 test, `./gradlew test` 436 xanh.
  - [x] 1.8b `Rooms.transferHost`, `TransferResult`: đích tìm trong các thành viên của chính phòng này, phải là người khác và đang CONNECTED, không thì `InvalidTargetException` (400 `INVALID_TARGET`); kiểm quyền trước đích. 16 test, `./gradlew test` 452 xanh.
  - [x] 1.8c `RoomMembership.remove` và `Rooms.kick`: Host không tự kick; đích tìm trong chính phòng này và phải giữ chỗ (CONNECTED hoặc DISCONNECTED còn hạn); bị kick thì giải phóng chỗ và vào lại được bằng mã mời. 17 test.
  - [x] 1.8d Tầng web: `POST .../end` (204), `POST .../transfer-host` (200 `{hostUserId}`, `TransferHostRequest` với `@NotNull`), `POST .../members/{id}/kick` (204); `HOST_ONLY` 403, `INVALID_TARGET` 400. 14 test.
  - [x] 1.8e Test đồng thời (`RoomsHostConcurrencyTests`, 10 vòng): hai transfer cùng lúc chỉ một thắng; transfer và kick cùng một người không bao giờ để lại Host bị kick. Đã kiểm tra đột biến: bỏ `@Lock` thì cả hai đỏ.
  - [x] 1.8f `api.md`: mã `INVALID_TARGET`, `HOST_ONLY`, chi tiết 400/403/404/410 của F, G, H.
- [x] 1.9 Bảo mật: mọi `/rooms/**` cần token; `RoomAccessRulesTests` (21 test: không token, token sai, token đúng đi tới phòng, preflight CORS); lỗi trả
      `problem+json`. Đã kiểm tra đột biến: mở `anyRequest().permitAll()` thì 9 test đỏ.
- [x] 1.10 Cập nhật `progress.md`; `setup.md` không đổi (không có lệnh mới); `./gradlew test` 506 xanh. Giai đoạn 1 xong ở phía backend (chưa kiểm tay bằng token Supabase thật; xem `progress.md`).

### Giai đoạn 2 — Public Room Discovery & Preview [milestone 4]
- [x] 2.1 `POST /rooms/join` bằng `roomId`: chỉ PUBLIC; PRIVATE hoặc không tồn tại đều `404 ROOM_NOT_FOUND`
      (không phân biệt được); hết hạn `410`. `Rooms.joinPublic` dùng chung `joinFound`/`joinLocked` với join bằng mã; `JoinRoomRequest` đúng một trong
      `inviteCode`/`roomId` (`@AssertTrue`, chi tiết lỗi `'joinTarget' ...`). 15 test mới, `./gradlew test` 521 xanh; đã kiểm tra đột biến (bỏ lọc PUBLIC, bỏ luật
      "đúng một" thì 5 test đỏ).
- [x] 2.2 `GET /public-rooms/{roomId}` (không cần đăng nhập, không khoá): DTO **whitelist**
      (`roomId, hostDisplayName, selection, participantCount, capacity, available, createdAt`). Quy tắc
      `hostDisplayName`: null khi chờ Host hoặc Host đã quá hạn giữ chỗ, tính theo thời gian hiện tại.
- [x] 2.3 `GET /public-rooms` (phân trang `page/size≤50`, mới nhất trước): chỉ PUBLIC, ACTIVE, còn hạn, `participantCount ≥ 1`.
- [x] 2.4 **Test rò rỉ (rủi ro cao):** không bao giờ lộ phòng PRIVATE, `inviteCode`, userId, membershipId, tên thành viên;
      phòng đã ENDED hoặc quá hạn không xuất hiện dù sweeper chưa chạy; Host hết hạn không lộ tên.
      Chặng B (2.2 đến 2.4) làm cùng nhau: `PublicRooms` (preview, list; chỉ đọc, không khoá, không ghi ENDED), `PublicRoomQueries` (JdbcClient, chỉ chọn các cột của
      `PublicRoomRow`), `PublicRoomSummary` và `PublicRoomPage` (whitelist), `PublicRoomPaging` (page ≥ 0, size 1 đến 50, ngoài khoảng thì 400 `VALIDATION_ERROR` như
      danh sách phim), `PublicRoomsController`, `SecurityConfig` mở đúng hai đường GET. Test: `PublicRoomsTests` (19), `PublicRoomPagingTests`, `PublicRoomsEndpointTests` (12),
      `PublicRoomsLeakTests` (8, tìm các giá trị mồi trong chuỗi JSON thô), `RoomAccessRulesTests` (+6). Đã kiểm tra đột biến 6 lần (bỏ lọc PUBLIC, bỏ luật chỗ của tên Host,
      bỏ lọc hạn, tên của thành viên bất kỳ, `permitAll` quá rộng, bỏ hạn phòng rỗng): đều có test đỏ. `./gradlew test` 572 xanh.
- [x] 2.5 Rate limit `429 RATE_LIMITED` cho hai endpoint công khai (D3). `FixedWindowRateLimiter` (domain, thuần, nhận `now`; cửa sổ cố định mỗi client, từ chối không kéo dài
      cửa sổ, tự quên client đã hết cửa sổ), `PublicRoomsRateLimitInterceptor` (client = địa chỉ kết nối), `RateLimitedException` thành 429 kèm `Retry-After`; mặc định 60 yêu cầu
      mỗi phút, cấu hình `app.rate-limit.public-rooms.*`, chung một hạn mức cho danh sách và xem trước. 12 test; đã kiểm tra đột biến 7 lần (có một đột biến lộ ra một test vô dụng
      và đã sửa). Việc kiểm cách nhận diện client sau proxy của Render để lại ở 6.3.
- [ ] 2.6 Frontend: nối `/together` với API thật (thay `mockRooms`), xem trước phòng, nút "Vào phòng" (đăng nhập rồi quay
      lại đúng phòng). **Đã dời sang Giai đoạn 5 (quyết định 2026-12-10, chọn A):** chưa có WebSocket nên không ai `CONNECTED`, chỗ giữ của người tạo hết sau 30 giây và phòng biến khỏi
      danh sách, nên trang sẽ trống; làm cùng tạo phòng (5.3) và trang phòng (5.4). Khi nối, bỏ tên phòng, tab "Sắp bắt đầu" và ô tìm kiếm khỏi trang mẫu (API không có).
- [x] 2.7 Cập nhật `progress.md`, `setup.md`; bản tổng hợp học `docs/learning/giai-doan-2-phong-cong-khai.md`. Kiểm tay trên server thật (`curl`, PostgreSQL tạm): đúng nội dung,
      PRIVATE giống id bịa, 410 khi hết, không lộ bí mật, 60 yêu cầu qua rồi 429 kèm `Retry-After`. **Chưa tích milestone 4**: còn 2.6 (frontend) chờ bạn quyết (gộp vào Giai đoạn 5
      hay làm ngay) và 6.3a (rate limit sau proxy).

### Giai đoạn 3 — WebSocket & Synchronized Playback [milestone 5]
Đã rà lại và duyệt ngày 2026-12-11; bốn điểm bổ sung (đánh dấu **mới**) so với bản đầu. Làm liền cả giai đoạn theo yêu cầu của bạn.
- [x] 3.1 Cấu hình WebSocket native tại `/ws/rooms/{roomId}`; **giới hạn origin** (đang là blocker trong `progress.md`, dùng chung `app.cors.allowed-origins`),
      kích thước tin nhắn tối đa; mở đường bắt tay trong `SecurityConfig` (xác thực ở tin `AUTH`, không đặt token trên URL).
- [x] 3.2 Sổ kết nối trong bộ nhớ (`connection_id` ↔ session, thêm chỉ mục theo phòng); `AUTH` là tin đầu tiên; sai thì đóng socket, không lộ dữ liệu.
      Dùng lại `JwtDecoder` Supabase đã cấu hình (cùng kiểm issuer/audience). **Mới:** hạn chót cho `AUTH` và trần số socket chưa xác thực;
      **giới hạn tốc độ tin nhắn theo kết nối** (tái dùng `FixedWindowRateLimiter`).
- [x] 3.3 Giao dịch gắn kết nối (attach, dưới khoá phòng): đặt CONNECTED + `connection_id` mới, xoá hạn giữ chỗ và
      `empty_since`, **nếu phòng đang chờ Host thì người này thành Host** (một người thắng). Gửi `ROOM_SNAPSHOT`.
      Test đồng thời: hai người attach cùng lúc, chỉ một làm Host.
- [x] 3.4 Thay thế kết nối (cùng người, thiết bị khác): kết nối cũ nhận `SESSION_REPLACED`; tin ngắt kết nối muộn của
      kết nối cũ **không** đánh dấu kết nối mới là DISCONNECTED (so khớp `connection_id`). Detach khi socket đóng.
- [x] 3.5 `STATE_REQUEST` → `ROOM_SNAPSHOT`.
- [x] 3.6 `PLAYBACK_COMMAND` (`SELECT`, `PLAY`, `PAUSE`, `SEEK`) chỉ cho Host đang CONNECTED với đúng kết nối; kiểm
      `expectedVersion` (`STALE_PLAYBACK_VERSION`); `SELECT` validate provider **trước** transaction rồi kiểm lại dưới khoá;
      version tăng đúng một lần; `SELECT` đặt PAUSED ở 0. Luật thuần `PlaybackRules` (unit test).
- [x] 3.7 Broadcast **sau commit**: `PLAYBACK_UPDATED`, `COMMAND_ACK`, `ERROR`. Nối `ROOM_CHANGED` / `ROOM_ENDED` /
      `MEMBER_KICKED` vào các thao tác ở Giai đoạn 1 (kick đóng socket của người bị mời ra). **Mới:** cách báo tin quyết định sớm: `Rooms`/`RoomOperations`
      phát `RoomEvent` (Spring `ApplicationEventPublisher`) **sau khi** `run` đã commit, lớp `ws` lắng nghe; lớp ứng dụng không biết WebSocket.
- [x] 3.8 Token hết hạn: `AUTH` mới trên cùng socket để gia hạn, không thì đóng; ping/idle phát hiện kết nối chết.
- [x] 3.8b **Mới (kéo từ 4.4):** khôi phục khi khởi động, trước khi nhận WebSocket: CONNECTED → DISCONNECTED (giữ chỗ 30 giây, xoá `connection_id`), đặt `empty_since` khi cần.
- [x] 3.9 Test: Host-only, lệnh quá cũ bị bỏ, người bị kick/thay thế không gửi được lệnh, phòng kết thúc từ chối lệnh.
- [x] 3.10 Cập nhật `progress.md`, `api.md` §3, `setup.md`. **Milestone 5 vẫn để chưa tích** trong `progress.md`: phần backend xong, nhưng chưa kiểm tay `AUTH` bằng token Supabase thật và phần đồng bộ phát ở trình duyệt thuộc Giai đoạn 5.
- Kết quả giai đoạn 3 (2026-12-11): `./gradlew test` 706 xanh. Mới: `PlaybackRules` (17 test); `Rooms.attach/detach/playbackCommand` (`RoomsAttachTests` 17, `RoomsDetachTests` 9,
  `RoomsPlaybackCommandTests` 17, `RoomsRealtimeConcurrencyTests` 4: bỏ `@Lock` thì cả 4 đỏ); sự kiện `RoomEvent` phát sau commit (cả khung `RoomOperations` lẫn `Rooms`); lớp `ws`
  (`RoomSocketHandler`, `RoomConnections`, `SocketMessenger`, `RoomEventBroadcaster`, `ConnectionWatchdog`, `WebSocketConfig`, `WebSocketProperties`); `StartupRecovery`.
  Test: `RoomSocketTests` 36 (client WebSocket thật trên cổng thật), `RoomSocketLimitsTests` 4, `ConnectionWatchdogTests` 11, `StartupRecoveryTests` 7. Đã kiểm tra đột biến 9 điểm (một đột biến
  sống sót đã lộ ra một test còn thiếu và đã thêm). Kiểm tay trên server thật (`curl`, client WebSocket của Node, PostgreSQL tạm): 101 với origin hợp lệ hoặc không có,
  403 với origin lạ, `AUTH` sai thì `AUTH_FAILED` rồi đóng 1008, tin đầu không phải `AUTH` thì đóng, phòng sai id thì đóng 1007. **Chưa kiểm được** phần cần token Supabase thật
  (AUTH thành công, attach, lệnh phát) bằng tay; phần đó chỉ được kiểm bằng test với `JwtDecoder` giả.
  Về TDD: giai đoạn này test được viết cùng lúc với code, **không có lần chạy RED riêng** (kể cả `PlaybackRulesTests`); độ tin cậy đến từ kiểm tra đột biến (bỏ khoá làm 4 test đồng thời đỏ; 9/9 đột
  biến bị bắt sau khi thêm test còn thiếu). Chưa có test riêng cho: nhánh `detach` ngay khi socket đóng giữa lúc `attach`, và việc đăng ký trước `attach` có thể làm sự kiện tới trước snapshot.
  Hạn chế đã biết: tin phát đồng bộ trong luồng gọi, nên một `kick`, `end` hay `leave` qua REST có thể chờ tới 5 giây (giới hạn gửi) cho mỗi socket chậm.
- (Đã giải quyết ở Giai đoạn 4, mục 4.3.) Trước đó: nên **không triển khai Giai đoạn 3 lên môi trường thật trước khi có 4.3**: không có sweeper thì việc chuyển Host sau 30 giây chỉ
  xảy ra khi có ai chạm vào phòng và những người chỉ xem không nhận `HOST_CHANGED`.

### Giai đoạn 4 — Chat & Connection Recovery [milestone 6]
Đã duyệt và làm liền cả giai đoạn ngày 2026-12-11, theo thứ tự sweeper (A) → chat (B, C) → dọn chat (D) → test tranh chấp (E) → tài liệu (F).
- [x] 4.1 `CHAT_SEND` (chặng B): văn bản thuần, không rỗng, ≤1000 ký tự (đếm theo code point), chỉ thành viên CONNECTED qua đúng kết nối hiện tại; lưu rồi
      broadcast `CHAT_MESSAGE` cho cả phòng (kể cả người gửi), người gửi nhận `COMMAND_ACK {messageId}`; không đổi version playback.
  - [x] B1 Luật thuần `ChatContent` (cắt khoảng trắng hai đầu; từ chối rỗng, NUL và ký tự điều khiển trừ `\n`, surrogate lẻ; 21 test).
  - [x] B2 `RoomChatMessage` + `RoomChatMessages` (id IDENTITY, `created_at` từ `Clock`; 5 test).
  - [x] B3 `RoomChat.send` trong khung `RoomOperations.run` (kiểm CONNECTED và `connection_id` dưới khoá; tên người gửi tra sau commit; sự kiện
        `RoomEvent.ChatPosted` phát sau commit; 11 test).
  - [x] B4 WebSocket: `CHAT_SEND` trong `RoomSocketHandler`, `CHAT_MESSAGE` trong `RoomEventBroadcaster`; test `chatIsNotAvailableYet` đổi thành 4 test chat.
- [x] 4.2 `GET /rooms/{roomId}/messages?limit=50` (chặng C): `ChatHistoryLimit` (mặc định và tối đa 50, ngoài 1 đến 50 thì 400), `RoomChat.recent` trong khung
      (người giữ chỗ đọc được, kể cả DISCONNECTED còn hạn; người lạ 403; ENDED hoặc quá hạn chưa sweep 410; thứ tự thời gian; tên hiện tại), `RoomMessagesController`;
      thêm vào `RoomAccessRulesTests`. Đã kiểm tra đột biến: bỏ điều kiện phòng khỏi truy vấn thì test đỏ.
- [x] 4.3 Sweeper (chặng A, làm trước): `RoomSweepQueries` (chỉ đọc, không khoá, ba nhánh UNION chỉ trên phòng ACTIVE), `RoomSweeper` (`sweep(now)`, `process(roomId)` gọi khung
      `RoomOperations.run`, mỗi phòng một transaction, lỗi từng phòng được bắt riêng), `@Scheduled(fixedDelay)` 5 giây, cấu hình `app.watch-party.sweeper.{enabled,interval}`,
      `spring.task.scheduling.pool.size: 2`; tắt trong test (`build.gradle.kts`). Test: truy vấn (7), sweeper (8), cách ly lỗi (1), end to end qua WebSocket thật: người chỉ xem nhận
      `HOST_CHANGED` (1), bộ hẹn cũ không đóng nhầm phòng (trong `RoomSweeperTests`). Đã kiểm tra đột biến: bỏ điều kiện `ACTIVE` thì test phòng ENDED còn thành viên đỏ.
- [x] 4.4 (đã làm ở 3.8b) Khôi phục khi khởi động: `StartupRecovery`.
- [x] 4.5 Dọn chat (chặng D): `ChatCleanup` xoá tin của mọi phòng ENDED mỗi giờ (`app.watch-party.chat-cleanup.{enabled,interval}`), không cần khoá phòng vì sau ENDED không ghi thêm
      tin nào. 3 test; đột biến: bỏ điều kiện `ENDED` thì test đỏ.
- [x] 4.6 Test tranh chấp (chặng E): chat với end và chat với kick (không tin nào được lưu sau lúc đổi, so `created_at` với `ended_at` hoặc `status_changed_at`), sweeper với leave
      (một Host), sweeper với attach của người hết hạn, Host kết nối lại trong lúc sweep, nhiều sweep cùng một phòng chỉ kết thúc và báo một lần. 10 vòng mỗi test. Bỏ `@Lock` thì 4 trong 6
      test đỏ (hai test còn lại kiểm kết quả cuối, đúng cả khi có và không có khoá).
- [x] 4.7 Cập nhật `progress.md`, `api.md` (§2.3 D, §3.3, §3.4), `watch-party.md` (§7.4, §8). **Milestone 6 để chưa tích** (như milestone 5): giao diện chat và phần trình duyệt thuộc Giai đoạn 5.
- Kết quả giai đoạn 4 (2026-12-11): `./gradlew test` 803 xanh (97 test mới). Một test cũ lỗi chập chờn (`aCommandWithAnExpiredTokenIsRefused`: watchdog đóng socket trước khi client gửi)
  đã sửa cho chấp nhận cả hai thứ tự. Chưa kiểm tay bằng token Supabase thật và chưa chạy sweeper trên server thật bằng tay.

### Giai đoạn 5 — Nối frontend vào backend thật
Làm liền cả giai đoạn ngày 2026-12-11, theo hướng đã chốt: giữ mock `/rooms/:roomId` làm tham chiếu hình ảnh, nối API vào, tự làm các màn nhỏ còn thiếu theo cùng phong cách.
- [x] 5.1 Nền chung (chặng A): `apiPostAuth` (và đọc phản hồi 204), thông báo lỗi tiếng Việt cho các mã của phòng, `features/party/api/{types,roomsApi}.ts` (tạo, vào bằng mã mời hoặc `roomId`,
      snapshot, tin nhắn, rời, chuyển Host, mời ra, kết thúc, danh sách và xem trước phòng công khai).
- [x] 5.2 Kết nối thời gian thực (chặng B): `lib/roomProtocol` (đọc và dựng tin), `lib/roomState` (reducer: bản ghi cũ không đè bản mới, tin chat không trùng, độ lệch đồng hồ từ `serverTime`),
      `lib/backoff` (1, 2, 4, 8 rồi 15 giây có nhiễu), `lib/roomSocketClient` (lớp không phụ thuộc React: `AUTH`, gia hạn token mỗi 5 phút trên cùng socket, `requestId` cho lệnh, tự nối lại, dừng
      hẳn khi bị mời ra, bị thay thế, phòng kết thúc, không còn là thành viên; kiểm thử bằng socket giả với đồng hồ giả), hook `useRoomSession` (tải lại lịch sử chat sau mỗi lần nối, hàng đợi lệnh
      Host theo từng phiên bản).
- [x] 5.3 Tạo và vào phòng (chặng C, gồm mục 2.6): `CreateRoomModal` (riêng tư hoặc công khai, có thể chọn phim ngay bằng `MoviePicker` tìm trong catalog), `/join/:inviteCode` (`JoinPage`,
      đăng nhập xong tự vào đúng phòng), `JoinByLinkModal` (dán link hoặc mã), `/together` nối API thật (thẻ phòng, xem thêm, tự làm mới 15 giây, xem trước phòng), dải "Xem chung" ở trang chủ,
      các nút "Xem cùng" của trang chủ, trang phim và hover mở trang tạo phòng với phim đã chọn. Đã bỏ tên phòng, tab "Sắp bắt đầu" và ô tìm kiếm (API không có), và nhãn "Sắp ra mắt".
- [x] 5.4 `RoomPage` bỏ `mockRoom`: người, Host, trạng thái online, hạn phòng lấy từ snapshot. Phát đồng bộ (chặng E): `lib/syncMath` (vị trí kỳ vọng theo giờ server, ngưỡng lệch 1,5 giây, 0,4
      giây ngay sau lệnh mới, không tua khi video đang đệm), `hooks/useRoomSync`, `features/watch` có `Player` và `Playback` nhận `RoomControl` (Host: play, pause, tua áp ngay lên video rồi gửi lệnh,
      tua kéo thanh chỉ gửi lệnh cuối; người xem: khoá play, pause, tua, bỏ nút tập trước và sau), lớp phủ "Bấm để vào buổi xem" khi trình duyệt chặn tự phát.
- [x] 5.5 Chat thật, danh sách người thật, Host: đổi phim (`SELECT`, chọn qua catalog, xác nhận cho cả phòng), chuyển Host, mời ra, dialog Host rời (chuyển Host rồi rời, rời, kết thúc phòng).
- [x] 5.6 Các trạng thái: đang vào phòng, mất kết nối (banner, tự nối lại), phòng kết thúc (nêu lý do), bị mời ra, phiên bị thay thế ("Dùng ở đây"), không còn là thành viên ("Vào lại phòng" bằng mã
      mời đã nhớ trong tab), không tìm thấy phòng, chưa đăng nhập; **cảnh báo sắp hết hạn** 15 phút trước (tính từ `expiresAt`, không viết cứng 4 giờ). `?preview=<loại>` chỉ có khi phát triển.
- [x] 5.7 Camera và micro: đã ẩn khỏi mock (thanh `MediaBar` chỉ còn nút mở chat và người trên màn nhỏ; ô thành viên là avatar và tên) cho tới Giai đoạn 7.
- Kết quả giai đoạn 5 (2026-12-11): `npm run lint` (không cảnh báo), `npm test` 228 test (trước đó 155), `npm run build` đều qua. `AuthProvider` chuyển lên `AuthRoot` ở gốc router để màn phòng dùng được.
  Kiểm tay trên backend thật (PostgreSQL local, backend cổng 18080, Chrome với phiên đã đăng nhập của một tài khoản): tạo phòng công khai kèm phim, vào phòng, kết nối WebSocket và `AUTH` bằng token
  Supabase thật, phát (DB: PLAYING, version 1), tua bằng thanh tiến trình (version 2, đúng vị trí), chat (lưu trong DB), tải lại trang (về đúng vị trí đang chiếu, lịch sử chat còn), phòng hiện trong
  `/together`, xem trước và vào phòng, dialog Host rời và "Kết thúc phòng" (DB: ENDED, `HOST_ENDED`).
  **Chưa kiểm tay được vì chỉ có một tài khoản:** hai người cùng phòng (người xem bị khoá điều khiển, đồng bộ giữa hai trình duyệt, chuyển Host, mời ra, thông báo bị mời ra, phiên bị thay thế), mất mạng
  rồi nối lại, hết hạn phòng, lớp phủ khi trình duyệt chặn tự phát, giao diện điện thoại và máy tính bảng, Safari. Các mục này cần hai tài khoản và hai cửa sổ.

### Giai đoạn 6 — Integration Testing & Deployment [milestone 8]
Chốt ngày 2026-12-13: giữ Render, Vercel và Supabase (không chuyển Cloudflare); **không dùng k6 hay Playwright** (test tải viết bằng Java, dùng lại `WsTestClient`, `JwtDecoder` giả và
Testcontainers; kiểm hình ảnh bằng tay); chỉ làm nhóm "nên làm" của kiểm tải. Thứ tự: 6.0 → 6.1 → 6.2 → kiểm tay hai người ở local (6.2g) → 6.3b → 6.3a (code) → 6.3 deploy và kiểm 6.3a → 6.4 → 6.5.
Video không đi qua backend (trình duyệt tải HLS thẳng từ KKPhim), nên kiểm tải chỉ đo REST và WebSocket; độ trễ cảm nhận được đo bằng hai trình duyệt thật ở 6.4.
- [ ] 6.0 Dọn nền: commit 4 file tài liệu đang treo (khi bạn nói "commit đi"), mốc xanh ban đầu (`./gradlew test`, `npm run lint && npm test && npm run build`).
- [x] 6.1 Test tích hợp nhiều client (Testcontainers + WebSocket thật, `JwtDecoder` giả): một hành trình tạo → vào → đồng bộ → chat → kick → Host rời → kết thúc (3 client), cộng các kịch bản phụ
      (Host mất kết nối giữa lúc phát thì phòng PAUSE; nối lại trong 30 giây giữ chỗ; phiên bị thay thế). Kiểm tra đột biến 2 đến 3 điểm; chạy lặp 10 lần không chập chờn.
      **Xong 2026-12-13:** `WatchPartyJourneyTests` (4 test), 10/10 lần xanh; ba đột biến (bỏ kiểm tra Host của lệnh, bỏ pause khi Host rớt, kick không đóng socket) đều làm test đỏ.
- [x] 6.2 Kiểm tải (Java, tag riêng, task `loadTest`, không chạy trong `./gradlew test`; backend chạy trong Docker với giới hạn tài nguyên giống Render; số đo ghi dạng "ở máy giới hạn như Render, N phòng, p95 X ms").
      "Không sập" nghĩa là: tiến trình sống, bộ nhớ không tăng mãi, lỗi chỉ ở dạng có kiểm soát (409, 429, 503, không 500), health trả lời trong tải và mọi thứ về bình thường sau tải.
  - [x] 6.2a Tranh slot qua HTTP đầy đủ: 50 người vào một phòng còn 1 chỗ (đúng 1 thắng, 49 nhận 409 `ROOM_FULL`, không 500, không dòng trùng), phòng còn 3 chỗ, một người vào lặp cùng lúc,
        vào đua với kick và `end`; quan sát pool Hikari 5 kết nối cạn thì ra lỗi gì (cần là 503 gọn) và có hồi phục không; cân nhắc `lock_timeout`.
        **Kết quả:** 50 người cho 1 chỗ: 1 thắng, 49 nhận 409; 3 chỗ: 3 thắng; một người bấm 30 lần: 1 dòng; vào đua với `end`: chỉ 200, 409, 410; 300 người cho 1 chỗ: 1 thắng, 299 nhận 409, chậm nhất 0,75 s,
        pool không cạn đến mức lỗi. Bỏ `@Lock` thì test đỏ (có 500 và vào quá số chỗ). `JoinContentionLoadTest`.
  - [x] 6.2b Nhiều phòng ổn định: tăng dần 10, 20, 40, 80 phòng × 6 socket, Host gửi lệnh vài giây một lần, có chat; đo độ trễ lệnh→broadcast (p50, p95, p99), tỉ lệ lỗi, CPU, heap, Hikari, số luồng; tìm điểm gãy.
        **Kết quả** (máy local, server 384 MB và 2 bộ xử lý, pool 5; `ManyRoomsLoadTest`): 10, 20, 40, 80 và 160 phòng (960 socket) đều không lỗi, không mất tin, không rớt socket;
        độ trễ lệnh đến người xem p95 từ 10 đến 21 ms, tối đa 80 ms; CPU trung bình 9 đến 14%, heap tối đa 296 MB trên 384 MB ở 160 phòng; pool Hikari kín (5 hoạt động, 34 đang chờ) từ 80 phòng
        mà độ trễ vẫn thấp. **Chưa có điểm gãy**: giới hạn thấy trước là bộ nhớ (heap) và CPU thật của Render (khoảng 0,1 CPU, chưa đo được ở local), nên số này là cận trên.
  - [x] 6.2c Người xem chậm: một socket không đọc tin; đo độ trễ của người khác trong cùng phòng và ở phòng khác (tin phát đồng bộ trong luồng gọi, chờ tới 5 giây).
        **Kết quả** (`SlowConsumerLoadTest`, socket tự viết không đọc, 4 người chat 5 tin/giây): server tự bỏ socket chậm sau 25 s; độ trễ của người khác trong phòng đó tối đa 27 ms, của hai phòng
        khác tối đa 25 ms, không mất tin nào. Giới hạn đã biết "chờ tới 5 giây" không gây ảnh hưởng đo được.
  - [x] 6.2d Bão nối lại: mọi client nối lại cùng lúc (sau restart hoặc rớt mạng); đo thời gian phục hồi và tải lên database lúc `AUTH` + `attach`.
        **Kết quả** (`ReconnectStormLoadTest`: 30 phòng đang phát, server bị kill rồi khởi động lại, client nối lại bằng backoff như frontend): 180 trên 180 socket quay lại trong 3,7 s sau khi
        server khoẻ (p50 2,3 s), không ai mất chỗ, Host giữ nguyên, cả 30 phòng được tự PAUSE bởi `StartupRecovery`. Chỗ giữ 30 giây tính từ lúc recovery khi khởi động nên một lần deploy
        không làm thành viên hết hạn nếu client nối lại trong 15 giây (backoff tối đa) sau khi server lên.
  - [x] 6.2e Provider chậm khi tạo phòng hoặc đổi phim: chứng minh pool database không bị chiếm (provider gọi ngoài transaction). Cộng độ bền khi hỏng hoá: database chết giữa lúc socket đang nối (lệnh trả
        `INTERNAL_ERROR`, server sống, tự dùng lại được) và restart backend khi client đang nối (`StartupRecovery`, client nối lại).
        **Kết quả** (`ResilienceLoadTest`): provider chậm 3 s với 40 phòng cùng tạo: 40 lần 201, một câu hỏi cần database vẫn trả lời chậm nhất 19 ms và pool không bị chiếm (provider gọi ngoài transaction);
        provider quá hạn: 40 lần 503, không 500. Database đóng băng 12 s: `/actuator/health` không trả lời (là cơ chế làm Render restart), các câu hỏi chờ 10 s rồi 200, hồi phục sau 0,2 s. Đóng băng 45 s
        (trước 6.3b): 20 request chờ 30 s rồi **500**, Host nhận `INTERNAL_ERROR`, server không sập. Sau 6.3b: liveness vẫn 200, request thất bại sau 5,1 s. Lỗi hết kết nối từng ra 500; **đã sửa 2026-12-13 (bạn duyệt)**: 503 `SERVICE_UNAVAILABLE` (`DatabaseUnavailable`, `GlobalExceptionHandler`, và `ProfileProvisioningFilter` vì lỗi xảy ra trong filter, trước controller); đo lại: 20 trên 20 request trả 503 sau 5 s.
  - [x] 6.2f Chốt giá trị: `ping-interval`, `idle-timeout`, `sweeper`, `max-messages` (ghi vào `application.yaml` hoặc ghi "giữ nguyên vì đã đo"). Ngưỡng drift chỉ chốt được với hai trình duyệt thật (6.4).
        **Chốt:** giữ nguyên `ping-interval 20s`, `idle-timeout 60s`, `sweeper 5s`, `max-messages 60` (kết quả trên không cho thấy lý do đổi); chỉ 6.3b đổi cấu hình Hikari.
  - Làm nếu còn thời gian (chưa nằm trong phạm vi): danh sách công khai với 5.000 phòng, sweeper với vài trăm phòng, chạy dài 30 đến 60 phút, chat dồn dập.
- [ ] 6.2g Kiểm tay hai người ở local (trước khi deploy, rẻ hơn sửa sau): người xem bị khoá điều khiển, đồng bộ giữa hai trình duyệt (`debug-room-sync`), chuyển Host, kick và thông báo, phiên bị thay thế, tắt rồi
      bật mạng, pause khi Host mất kết nối, lớp phủ autoplay bị chặn, video đứng 4 giây, phòng hết hạn (dùng giá trị cấu hình ngắn tạm thời, không commit). Cần hai tài khoản của bạn; mình không tạo tài khoản hay nhập mật khẩu.
- [x] 6.3b Sửa Render khởi động lại khi database chập chờn (ghi trong `progress.md`, mục Blockers), **làm trước 6.3**: test trước (`HealthEndpointAccessTests`: liveness công khai cho GET và HEAD, vẫn `UP` khi database hỏng,
      actuator khác vẫn cần token), rồi `/actuator/health/liveness`, Hikari `connection-timeout` ngắn, `max-lifetime`, `keepalive-time`; kiểm tay bằng cách dừng PostgreSQL local; đổi đường health check trong cài đặt Render bằng tay.
      UptimeRobot giữ ở `/actuator/health` (giữ Supabase free luôn có hoạt động).
      **Xong phần code 2026-12-13:** `LivenessEndpointTests` (4, RED rồi GREEN), `DatabasePoolSettingsTests` (2): `management.endpoint.health.probes.enabled`, liveness mở cho GET và HEAD trong `SecurityConfig`
      (readiness và đường con khác vẫn cần token), Hikari `connection-timeout` 5000, `max-lifetime` 300000, `keepalive-time` 120000. Đo lại: đóng băng 45 s thì liveness 200 và request lỗi sau 5,1 s thay vì 30 s.
      **Còn lại, bạn làm tay:** đổi health check của Render sang `/actuator/health/liveness` sau khi bản này được deploy.
- [x] 6.3a (code) Rate limit của phòng công khai sau proxy của Render. Phần code (test trước, HTTP thật trên cổng ngẫu nhiên, vì `RemoteIpValve` không chạy trong MockMvc): `server.forward-headers-strategy: native`
      (chỉ tin header khi kết nối đến từ proxy nội bộ; `framework` tin mọi header nên bị giả mạo được); hai `X-Forwarded-For` khác nhau tính hai hạn mức; header giả đứng đầu không đổi được bucket. Phần kiểm trên bản
      deploy (hai mạng khác nhau, một bên 61 lần thì 429, header giả không né được): nếu proxy của Render nằm ngoài các dải nội bộ mặc định thì phải khai báo `server.tomcat.remoteip.internal-proxies`.
      **Xong phần code 2026-12-13:** `server.forward-headers-strategy: native`; `ClientAddressBehindProxyTests` (3, HTTP thật, RED rồi GREEN). Đột biến `framework` làm test "client không tự chọn tên" đỏ.
      **Kiểm trên Render 2026-12-13:** 65 lần gọi liên tiếp đều 200, không có 429. Log tạm cho thấy Render nằm sau **Cloudflare**: `client=` (địa chỉ kết nối) là địa chỉ Cloudflare đổi liên tục
      (104.22.x, 162.158.x, 162.159.x, 172.68.x), còn `X-Forwarded-For` là một địa chỉ thật duy nhất; Tomcat không tin header vì địa chỉ Cloudflare không nằm trong dải riêng. **Sửa:** khai báo dải
      Cloudflare (danh sách công bố, lấy 2026-12-13) cùng dải riêng mặc định trong `server.tomcat.remoteip.internal-proxies`; `ProxyTrustSettingsTests` (3, RED rồi GREEN) và regex được so với
      206.060 địa chỉ, 0 sai lệch. Dòng log tạm đã gỡ. **Còn lại:** kiểm lại trên bản deploy (65 lần gọi phải có 429, 4G vẫn 200, header giả không né được); danh sách Cloudflare đổi hiếm khi, cần soát lại khi có thông báo.
- [ ] 6.3 Deploy (bạn push; mình không tự push): kiểm `CORS_ALLOWED_ORIGINS` có địa chỉ Vercel (cũng là origin của WebSocket) và frontend dựng `wss://` từ `VITE_API_BASE_URL` đúng; đổi health check Render; kiểm `AUTH`
      bằng token Supabase thật (chưa từng kiểm), origin lạ bị từ chối ở `wss`, sweeper chạy vài phút không lỗi; giữ một phòng mở hơn 1 giờ để chắc việc gia hạn token (token sống 3600 giây, `AUTH` mới mỗi 5 phút) chạy với token thật.
      Giới hạn đã biết cần ghi vào tài liệu: khởi động mất khoảng 143 giây trên free plan và trong lúc đó không ai vào được; nhưng chỗ giữ 30 giây tính từ lúc recovery khi khởi động (đã đo ở 6.2d), nên
      thành viên quay lại được nếu client nối lại trong 15 giây sau khi server lên. Cần kiểm lại trên Render thật (client nối lại bằng backoff tối đa 15 giây).
- [ ] 6.4 Đối chiếu từng mục "MVP Acceptance Criteria" (`requirements.md` §6) bằng tay trên bản deploy (mình chạy phần tự động bằng `curl` và Chrome, bạn làm phần cần hai người), cộng điện thoại và máy tính bảng thật,
      Safari, bàn phím ảo; chốt ngưỡng drift bằng hai trình duyệt thật. Ghi từng kết quả vào `progress.md`; chỉ tích milestone khi mục đó đã kiểm thật.
- [ ] 6.5 Cập nhật toàn bộ tài liệu (`api.md`, `watch-party.md` nếu thực tế khác thiết kế), `setup.md`, `progress.md`, tích các mục phase 6 ở file này; tài liệu học `docs/learning/` cho phase 3 và 4 và bộ câu hỏi phỏng vấn thử.

### Giai đoạn 7 — Camera & micro (LiveKit SFU) [thay đổi phạm vi, đã được duyệt 2026-12-13]
Quyết định (2026-12-13): dùng **LiveKit Cloud (SFU)**, không tự làm mesh WebRTC: mesh 6 người bắt mỗi người upload 5 luồng, phải tự lo TURN,
signalling và glare; SFU nhận một luồng rồi phân phối, có TURN sẵn. Backend chỉ phân quyền (cấp token) và đuổi người khỏi cuộc gọi, không
đụng media. Việc bạn đã làm: tạo project LiveKit (vùng EU Frankfurt), API key, ba biến `LIVEKIT_*` trong `backend/.env`.
- [x] 7.0 Chốt phạm vi và sửa tài liệu: `requirements.md` (FR-MEDIA-01 đến 04, §2, §6, §7), `api.md` §2.3 I và mã `MEDIA_UNAVAILABLE`,
      `architecture.md`, `CLAUDE.md`, `setup.md`, `backend/.env.example`. Thêm `livekit-server` (backend) và `livekit-client` (frontend).
- [x] 7.1 Backend: `POST /rooms/{roomId}/media-token` (`RoomMedia`, chạy trong khung khoá phòng như snapshot; thành viên đang CONNECTED của phòng ACTIVE mới được
      token; người chỉ giữ chỗ chưa nối WebSocket nhận 403, sửa 2026-12-14); token do `LiveKitMediaProvider` ký tại chỗ (HS256, sống 2 phút, chỉ vào đúng một phòng, chỉ gửi `camera` và `microphone`, không gửi data).
      Test: `LiveKitMediaProviderTests` (claim, chữ ký, hạn 2 phút, gọi quản trị với máy chủ giả), `RoomMediaTests`, `RoomMediaUnavailableTests`,
      `RoomMediaEndpointTests`, hàng mới trong `RoomAccessRulesTests`. Test bắt được lỗi thật: SDK tính `ttl` bằng mili giây.
- [x] 7.2 Backend: `MediaCleanup` nghe `MemberRemoved` (kick, rời) và `RoomEnded` sau commit, nhờ LiveKit đuổi người hoặc đóng phòng, trên luồng riêng,
      ngoài transaction (`MediaCleanupTests`, `MediaCleanupWiringTests`). Phá thử: bỏ kiểm tra chỗ ngồi, bỏ việc đuổi khi kick, cho phép `screen_share` đều làm test đỏ.
- [x] 7.3 Frontend: `useRoomMedia` (vào cuộc gọi khi phòng mở, không bật gì; tải `livekit-client` khi cần, chunk riêng), `mediaErrors` (6 test), nút micro và camera ở
      `NowPlayingBar`, ô người (`MemberTile`) hiện camera, biểu tượng tắt micro, viền khi đang nói, banner "Bật tiếng" khi trình duyệt chặn âm thanh.
- [ ] 7.4 Kiểm bằng tay (cần bạn): hai đến ba thiết bị, khác mạng (điện thoại dùng 4G), bật tắt micro và camera, bị kick, rời phòng, phòng kết thúc,
      từ chối quyền, mở phòng ở hai tab cùng tài khoản. Đặt ba biến `LIVEKIT_*` trên Render trước khi deploy.
- [ ] 7.5 Giới hạn đã biết: token đã cấp cho người bị kick còn dùng được trong tối đa 2 phút (thành viên hết hạn giữ chỗ đã bị đuổi khỏi cuộc gọi từ 2026-12-14); chưa chọn thiết bị (mic/camera) và chưa có chất lượng thích ứng thủ công.

## Ôn tập và phỏng vấn thử (xuyên suốt)

Mục đích: hiểu sâu dự án để trả lời được câu hỏi phỏng vấn. Mỗi bộ câu hỏi bám vào code thật đã viết, gồm câu cơ bản, câu thiết kế
(vì sao chọn cách này, đánh đổi), câu tình huống và câu gỡ lỗi; Claude đóng vai người phỏng vấn, bạn trả lời, rồi nhận xét.

- [ ] Sau khi xong Giai đoạn 1 (Room Management): bộ câu hỏi về khoá hàng phòng, transaction, hết hạn lười, membership, Host.
- [ ] Sau khi xong Giai đoạn 2 (phòng công khai): bộ câu hỏi về bảo mật không rò rỉ, whitelist DTO, rate limit.
- [ ] Sau khi xong Giai đoạn 3 (WebSocket và đồng bộ): bộ câu hỏi về kết nối, thay thế phiên, phiên bản playback, đồng bộ.
- [ ] Sau khi xong Giai đoạn 4 (chat và khôi phục): bộ câu hỏi về sweeper, khôi phục sau khởi động lại, dọn dẹp.
- [ ] Cuối dự án: bộ câu hỏi tổng hợp về kiến trúc module hoá, các quyết định đánh đổi, kiểm thử, triển khai; kèm file ôn tập
      trong `docs/` (câu hỏi và đáp án tham khảo).

## Bản tổng hợp flow và thiết kế (để học)

Tài liệu cá nhân bằng tiếng Việt trong `docs/learning/` (**git bỏ qua**, không commit). Claude đọc code thật rồi viết: bức tranh tổng thể,
các luồng chính theo từng file và hàm (có sơ đồ), quy tắc nghiệp vụ, các quyết định thiết kế (chọn gì, vì sao, đánh đổi), tình huống
biên và test bảo vệ. Viết dần, đối chiếu lại với code mỗi lần cập nhật.

- [x] Sau Giai đoạn 1 (Room Management): tổng quan module, tạo phòng, khung thao tác có khoá, hết hạn, vào phòng, rời phòng, Host. (`docs/learning/giai-doan-1-room-management.md`, ngày 2026-12-05.)
- [x] Sau Giai đoạn 2: phòng công khai, xem trước, chống rò rỉ. (`docs/learning/giai-doan-2-phong-cong-khai.md`, ngày 2026-12-10.)
- [ ] Sau Giai đoạn 3: WebSocket, kết nối, thay thế phiên, đồng bộ phát.
- [ ] Sau Giai đoạn 4: chat, sweeper, khôi phục sau khởi động lại.
- [ ] Cuối dự án: rà soát toàn bộ, thêm sơ đồ tổng và từ điển thuật ngữ.

## File chính

Backend (mới, package `com.thanh.cinetogether.watchparty`): `domain/` (quy tắc thuần), `application/` (thao tác có khoá),
`persistence/` (entity + repository), `web/` (controller REST + exception handler), `ws/` (handler, sổ kết nối).
Sửa: `config/SecurityConfig.java` (quy tắc `/rooms/**`, `/public-rooms/**`, WebSocket origin),
`config/GlobalExceptionHandler.java` (mã lỗi phòng), `application.yaml` (hằng số).

Dùng lại (đã có): bean `Clock` (`identity`), mẫu `ProfileProvisioner`/upsert đồng thời, `ProblemJsonAuthenticationEntryPoint`,
`FakeProviderServer` (test provider), cấu hình Testcontainers của test persistence, `ModularityTests`,
`CatalogAccessRulesTests` (mẫu cho test quyền).

Frontend: `features/party/{api,hooks,components,pages,lib}`; sửa `features/party/index.ts`, `features/watch/index.ts`
(export Player), `app/router.tsx` (`/join/:inviteCode`), `shared/lib` (POST có token).

## Kiểm chứng

- Mỗi bước: chạy test RED, rồi GREEN, rồi refactor; `./gradlew test` xanh (hiện 231 test) và `npm run lint && npm test && npm run build` (hiện 157 test).
- Từng giai đoạn: chạy backend thật với Supabase token thật và `curl`/IntelliJ HTTP (`backend/http/*.http`) cho REST; hai trình duyệt
  (hoặc hai profile) cho WebSocket, đồng bộ, chat, kick, Host rời, mất kết nối/khôi phục.
- Rủi ro cao cần test tự động riêng: tranh slot cuối, hai người cùng thành Host, rò rỉ phòng riêng tư, lệnh Host từ kết nối
  cũ, bộ hẹn giờ cũ đóng nhầm phòng.
- Cuối cùng: đối chiếu `requirements.md` §6 trên bản deploy.

## Câu hỏi để bạn tự kiểm tra (mỗi giai đoạn sẽ có thêm)

1. Vì sao khoá hàng `watch_rooms` trước, và vì sao broadcast phải sau commit?
2. Vì sao REST Join không bao giờ làm người ta thành Host?
3. Vì sao việc từ chối thao tác trên phòng hết hạn không được ném lỗi trong chính transaction đã ghi ENDED?
