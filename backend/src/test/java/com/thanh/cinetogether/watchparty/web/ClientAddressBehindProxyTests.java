package com.thanh.cinetogether.watchparty.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.thanh.cinetogether.TestcontainersConfiguration;

/**
 * Behind the hosting platform's proxy every request arrives from the proxy's address; the client is named in X-Forwarded-For. The limit of
 * the public rooms must count each real client on its own, and must not let a client choose its own name. These tests use a real server
 * and real HTTP, because the forwarded address is handled by the web server itself, before any Spring MVC test could see it. The proxy is
 * the test machine here (a loopback address, which the web server trusts as an internal proxy, as it does the private network of the platform).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.rate-limit.public-rooms.max-requests=3")
class ClientAddressBehindProxyTests {

    @LocalServerPort
    private int port;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private final HttpClient http = HttpClient.newHttpClient();

    // forwardedFor may be null: a request with no header at all.
    private int listPublicRooms(String forwardedFor) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/public-rooms"));
        if (forwardedFor != null) {
            request.header("X-Forwarded-For", forwardedFor);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void clientsBehindTheProxyEachHaveTheirOwnLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(listPublicRooms("203.0.113.1")).isEqualTo(200);
        }
        assertThat(listPublicRooms("203.0.113.1")).isEqualTo(429);

        assertThat(listPublicRooms("203.0.113.2")).isEqualTo(200);
    }

    // The proxy appends the address it saw to the header, so the last entry is the one to trust; what a client wrote before it is its own
    // claim, and changing it must not give the client a new limit.
    @Test
    void aClientCannotChooseItsOwnNameToGetAroundTheLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(listPublicRooms("1.1.1." + i + ", 203.0.113.50")).isEqualTo(200);
        }

        assertThat(listPublicRooms("1.1.1.99, 203.0.113.50")).isEqualTo(429);
    }

    @Test
    void aRequestWithoutTheHeaderIsCountedByItsOwnAddress() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(listPublicRooms(null)).isEqualTo(200);
        }

        assertThat(listPublicRooms(null)).isEqualTo(429);
    }

}
