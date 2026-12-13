package com.thanh.cinetogether.watchparty.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.json.JsonParserFactory;

import com.sun.net.httpserver.HttpServer;
import com.thanh.cinetogether.watchparty.application.MediaAccess;

// The LiveKit adapter: the token it makes (read back and checked, signature included), and the calls it makes to remove people, against a local
// server that stands in for LiveKit. No real media server is contacted.
class LiveKitMediaProviderTests {

    private static final String KEY = "api-key-1";
    private static final String SECRET = "a-secret-that-is-long-enough-for-hs256-signing";

    private record Seen(String path, String authorization) {
    }

    private final List<Seen> seen = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private LiveKitMediaProvider provider(String url) {
        return new LiveKitMediaProvider(url, KEY, SECRET, Duration.ofMinutes(2));
    }

    private static Map<String, Object> payload(String jwt) {
        return JsonParserFactory.getJsonParser().parseMap(new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> video(String jwt) {
        return (Map<String, Object>) payload(jwt).get("video");
    }

    @Test
    void aTokenNamesTheUserAndTheRoomAndAllowsOnlyCameraAndMicrophone() {
        UUID room = UUID.randomUUID();
        UUID user = UUID.randomUUID();

        MediaAccess access = provider("wss://media.example").accessFor(room, user, "Minh");

        assertThat(access.url()).isEqualTo("wss://media.example");
        assertThat(payload(access.token())).containsEntry("sub", user.toString()).containsEntry("name", "Minh").containsEntry("iss", KEY);
        Map<String, Object> grant = video(access.token());
        assertThat(grant).containsEntry("room", room.toString()).containsEntry("roomJoin", true)
                .containsEntry("canPublish", true).containsEntry("canSubscribe", true).containsEntry("canPublishData", false);
        assertThat(grant.get("canPublishSources")).isEqualTo(List.of("camera", "microphone"));
        // The token gives no administration of the room (removing people is done by the server, not by a member).
        assertThat(grant).doesNotContainKeys("roomAdmin", "roomCreate", "roomList", "recorder", "hidden");
    }

    @Test
    void aTokenIsSignedWithTheSecretAndLivesTwoMinutes() throws Exception {
        MediaAccess access = provider("wss://media.example").accessFor(UUID.randomUUID(), UUID.randomUUID(), "Minh");

        String[] parts = access.token().split("\\.");
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String expected = Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8)));
        assertThat(parts[2]).isEqualTo(expected);
        Map<String, Object> claims = payload(access.token());
        long secondsLeft = ((Number) claims.get("exp")).longValue() - java.time.Instant.now().getEpochSecond();
        assertThat(secondsLeft).isBetween(115L, 120L);
    }

    @Test
    void itIsNotSetUpUnlessTheAddressAndBothKeysAreGiven() {
        assertThat(provider("wss://media.example").configured()).isTrue();
        assertThat(provider("").configured()).isFalse();
        assertThat(new LiveKitMediaProvider("wss://media.example", "", SECRET, Duration.ofMinutes(2)).configured()).isFalse();
        assertThat(new LiveKitMediaProvider("wss://media.example", KEY, " ", Duration.ofMinutes(2)).configured()).isFalse();
    }

    private String localServer(int status) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            seen.add(new Seen(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization")));
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        return "ws://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void removingAPersonAsksTheServerWithAnAdministrationToken() throws Exception {
        LiveKitMediaProvider provider = provider(localServer(200));
        UUID room = UUID.randomUUID();
        UUID user = UUID.randomUUID();

        provider.removeParticipant(room, user);

        assertThat(seen).hasSize(1);
        assertThat(seen.get(0).path()).isEqualTo("/twirp/livekit.RoomService/RemoveParticipant");
        String jwt = seen.get(0).authorization().replaceFirst("^Bearer ", "");
        assertThat(video(jwt)).containsEntry("roomAdmin", true).containsEntry("room", room.toString());
    }

    @Test
    void closingARoomAsksTheServer() throws Exception {
        LiveKitMediaProvider provider = provider(localServer(200));

        provider.closeRoom(UUID.randomUUID());

        assertThat(seen).extracting(Seen::path).containsExactly("/twirp/livekit.RoomService/DeleteRoom");
    }

    @Test
    void aPersonWhoIsNotThereOrAServerThatFailsIsNotAnError() throws Exception {
        assertThatCode(() -> provider(localServer(404)).removeParticipant(UUID.randomUUID(), UUID.randomUUID())).doesNotThrowAnyException();
        server.stop(0);
        assertThatCode(() -> provider(localServer(500)).closeRoom(UUID.randomUUID())).doesNotThrowAnyException();
        server.stop(0);
        // Nobody listens at this address any more.
        assertThatCode(() -> provider("ws://127.0.0.1:1").closeRoom(UUID.randomUUID())).doesNotThrowAnyException();
    }

    @Test
    void withNoServerSetUpNothingIsCalled() throws Exception {
        assertThatCode(() -> provider("").removeParticipant(UUID.randomUUID(), UUID.randomUUID())).doesNotThrowAnyException();
        assertThat(seen).isEmpty();
    }

}
