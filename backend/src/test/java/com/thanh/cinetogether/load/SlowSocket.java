package com.thanh.cinetogether.load;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

/**
 * A member whose connection is open and authenticated but who never reads what the server sends, like a phone that went into a tunnel with
 * the socket still open. It speaks the WebSocket protocol by hand (the JDK client always reads) and has a tiny receive buffer, so the
 * server's own buffers fill up as fast as possible.
 */
final class SlowSocket implements AutoCloseable {

    private final Socket socket = new Socket();

    SlowSocket(int port, UUID roomId, UUID userId) throws IOException {
        socket.setReceiveBufferSize(1024);
        socket.connect(new InetSocketAddress("localhost", port), 5_000);
        byte[] key = new byte[16];
        new SecureRandom().nextBytes(key);
        String handshake = "GET /ws/rooms/" + roomId + " HTTP/1.1\r\nHost: localhost:" + port + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + Base64.getEncoder().encodeToString(key) + "\r\nSec-WebSocket-Version: 13\r\n\r\n";
        OutputStream out = socket.getOutputStream();
        out.write(handshake.getBytes(StandardCharsets.US_ASCII));
        out.flush();
        String answer = readHeaders(socket.getInputStream());
        if (!answer.startsWith("HTTP/1.1 101")) {
            throw new IOException("The handshake was refused: " + answer.lines().findFirst().orElse(""));
        }
        sendText("{\"type\":\"AUTH\",\"requestId\":\"auth\",\"payload\":{\"accessToken\":\"" + LoadServerConfig.tokenFor(userId) + "\"}}");
    }

    // Byte by byte, so nothing after the headers (the snapshot) is read: this client reads nothing else, ever.
    private static String readHeaders(InputStream in) throws IOException {
        StringBuilder headers = new StringBuilder();
        while (!headers.toString().endsWith("\r\n\r\n")) {
            int next = in.read();
            if (next < 0) {
                throw new IOException("The connection closed during the handshake");
            }
            headers.append((char) next);
        }
        return headers.toString();
    }

    // A client frame must be masked (RFC 6455 §5.3).
    private void sendText(String text) throws IOException {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        byte[] mask = new byte[4];
        new SecureRandom().nextBytes(mask);
        OutputStream out = socket.getOutputStream();
        out.write(0x81);
        if (payload.length < 126) {
            out.write(0x80 | payload.length);
        } else {
            out.write(0x80 | 126);
            out.write(payload.length >> 8);
            out.write(payload.length & 0xFF);
        }
        out.write(mask);
        byte[] masked = new byte[payload.length];
        for (int i = 0; i < payload.length; i++) {
            masked[i] = (byte) (payload[i] ^ mask[i % 4]);
        }
        out.write(masked);
        out.flush();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }

}
