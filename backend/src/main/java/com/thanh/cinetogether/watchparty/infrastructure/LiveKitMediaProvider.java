package com.thanh.cinetogether.watchparty.infrastructure;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.thanh.cinetogether.watchparty.application.MediaAccess;
import com.thanh.cinetogether.watchparty.application.MediaProvider;

import io.livekit.server.AccessToken;
import io.livekit.server.CanPublish;
import io.livekit.server.CanPublishData;
import io.livekit.server.CanPublishSources;
import io.livekit.server.CanSubscribe;
import io.livekit.server.RoomJoin;
import io.livekit.server.RoomName;
import io.livekit.server.RoomServiceClient;
import okhttp3.OkHttpClient;

/** The LiveKit adapter of {@link MediaProvider}. A token is a signed JWT made here with the API secret; only removing people calls the server. */
@Component
class LiveKitMediaProvider implements MediaProvider {

    private static final Logger log = LoggerFactory.getLogger(LiveKitMediaProvider.class);

    // Screen sharing is outside the MVP (requirements.md §7), so the token allows these two sources and no others.
    static final List<String> SOURCES = List.of("camera", "microphone");

    private final String url;
    private final String apiKey;
    private final String apiSecret;
    private final Duration tokenTtl;
    private volatile RoomServiceClient admin;

    LiveKitMediaProvider(@Value("${app.media.livekit.url:}") String url, @Value("${app.media.livekit.api-key:}") String apiKey,
                         @Value("${app.media.livekit.api-secret:}") String apiSecret,
                         @Value("${app.media.livekit.token-ttl:2m}") Duration tokenTtl) {
        this.url = url.strip();
        this.apiKey = apiKey.strip();
        this.apiSecret = apiSecret.strip();
        this.tokenTtl = tokenTtl;
    }

    @Override
    public boolean configured() {
        return !url.isEmpty() && !apiKey.isEmpty() && !apiSecret.isEmpty();
    }

    @Override
    public MediaAccess accessFor(UUID roomId, UUID userId, String displayName) {
        AccessToken token = new AccessToken(apiKey, apiSecret);
        token.setIdentity(userId.toString());
        token.setName(displayName == null ? "" : displayName);
        // Short, because the token is used once, to connect; a removed person's old token must not stay useful for long.
        token.setTtl(tokenTtl.toMillis()); // the SDK counts milliseconds
        token.addGrants(new RoomJoin(true), new RoomName(roomId.toString()), new CanSubscribe(true), new CanPublish(true),
                new CanPublishSources(SOURCES), new CanPublishData(false));
        return new MediaAccess(url, token.toJwt());
    }

    @Override
    public void removeParticipant(UUID roomId, UUID userId) {
        call("remove " + userId + " from the call of " + roomId, () -> client().removeParticipant(roomId.toString(), userId.toString()).execute());
    }

    @Override
    public void closeRoom(UUID roomId) {
        call("close the call of " + roomId, () -> client().deleteRoom(roomId.toString()).execute());
    }

    private interface Request {
        retrofit2.Response<Void> run() throws IOException;
    }

    // A person or a call that is already gone answers 404: that is the wanted result, not a failure.
    private void call(String what, Request request) {
        if (!configured()) {
            return;
        }
        try {
            retrofit2.Response<Void> response = request.run();
            if (!response.isSuccessful() && response.code() != 404) {
                log.warn("Media server refused to {}: HTTP {}", what, response.code());
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not {}", what, e);
        }
    }

    private RoomServiceClient client() {
        RoomServiceClient client = admin;
        if (client == null) {
            // Short timeouts: this runs for a kick or the end of a room, which must not wait long on a slow media server.
            client = RoomServiceClient.createClient(url.replaceFirst("^ws", "http"), apiKey, apiSecret,
                    () -> new OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS)
                            .writeTimeout(3, TimeUnit.SECONDS).build());
            admin = client;
        }
        return client;
    }

}
