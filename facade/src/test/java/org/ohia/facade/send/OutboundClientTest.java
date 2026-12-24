package org.ohia.facade.send;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.ohia.facade.common.BadDataException;

/** A target that starts an answer and does not finish it. */
class OutboundClientTest {

    private static OutboundClient.Delivery send(boolean staysOpen) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Thread target = new Thread(() -> {
                try (Socket s = server.accept()) {
                    s.getInputStream().read(new byte[4096]);
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n{\"half\":".getBytes(StandardCharsets.US_ASCII));
                    s.getOutputStream().flush();
                    if (staysOpen) {
                        Thread.sleep(20_000);
                    }
                } catch (Exception e) {
                    // the test has ended
                }
            });
            target.setDaemon(true);
            target.start();
            URI uri = URI.create("http://127.0.0.1:" + server.getLocalPort() + "/x");
            return assertTimeoutPreemptively(Duration.ofSeconds(10), () -> new OutboundClient(Duration.ofSeconds(1)).post(uri, "{}", null));
        }
    }

    @Test
    void aSilentTargetIsGivenUpAndItsStatusIsKept() throws Exception {
        OutboundClient.Delivery d = send(true);
        assertEquals(200, d.status());
        assertNotNull(d.error());
    }

    @Test
    void anAnswerThatBreaksOffKeepsItsStatus() throws Exception {
        OutboundClient.Delivery d = send(false);
        assertEquals(200, d.status());
        assertNotNull(d.error());
    }

    @Test
    void aTokenThatNoHeaderCanCarryIsNotInTheError() {
        BadDataException e = assertThrows(BadDataException.class, () -> new OutboundClient().post(URI.create("http://127.0.0.1:1/x"), "{}", "SECRET\nX"));
        assertFalse(e.getMessage().contains("SECRET"));
    }
}
