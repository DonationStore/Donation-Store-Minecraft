package net.donationstore.http;

import com.sun.net.httpserver.HttpServer;
import net.donationstore.enums.HttpMethod;
import net.donationstore.exception.WebstoreRequestException;
import net.donationstore.exception.WebstoreRequestException.Type;
import net.donationstore.models.request.GatewayRequest;
import net.donationstore.models.response.GiveCurrencyResponse;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static net.donationstore.enums.HttpMethod.GET;
import static net.donationstore.enums.HttpMethod.POST;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Sends requests to a real server on this machine.
 */
public class WebstoreRequestTest {

    private static final String OK = "{\"message\": \"ok\"}";

    private static class RecordingHttpService extends HttpService {

        private final List<Long> pauses = new ArrayList<>();

        private RecordingHttpService() {
            super(Duration.ofSeconds(1));
        }

        @Override
        boolean pause(long millis) throws InterruptedException {
            pauses.add(millis);
            return super.pause(0);
        }
    }

    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private final CountDownLatch requestReceived = new CountDownLatch(1);
    private final CountDownLatch mayAnswer = new CountDownLatch(1);
    private final ExecutorService threads = Executors.newCachedThreadPool();

    private RecordingHttpService httpService;
    private WebstoreHTTPClient client;
    private HttpServer server;

    @Before
    public void setup() throws Exception {
        httpService = new RecordingHttpService();
        client = new WebstoreHTTPClient(httpService).setSecretKey("top-secret");

        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(threads);
        server.start();
        client.setWebstoreAPILocation("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @After
    public void tearDown() {
        mayAnswer.countDown();
        server.stop(0);
        threads.shutdownNow();
        httpService.close();
    }

    private void answer(String path, int status, String body, String... headers) {
        server.createContext("/" + path, exchange -> {
            requests.add(exchange.getRequestMethod() + " " + path);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < headers.length; i += 2) {
                exchange.getResponseHeaders().set(headers[i], headers[i + 1]);
            }
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }

    /** Answers only after the test allows it. */
    private void answerLater(String path) {
        server.createContext("/" + path, exchange -> {
            requests.add(exchange.getRequestMethod() + " " + path);
            requestReceived.countDown();
            try {
                mayAnswer.await();
            } catch (InterruptedException exception) {
                return;
            }
            exchange.sendResponseHeaders(200, OK.length());
            exchange.getResponseBody().write(OK.getBytes());
            exchange.close();
        });
    }

    private GatewayRequest request(String path, HttpMethod method, boolean retryable) {
        GatewayRequest request = client.buildDefaultRequest(path, method, "body");
        request.setRetryable(retryable);
        return request;
    }

    private GiveCurrencyResponse send(GatewayRequest request) {
        return client.sendRequest(request, GiveCurrencyResponse.class).getBody();
    }

    private WebstoreRequestException failure(GatewayRequest request) {
        try {
            send(request);
        } catch (WebstoreRequestException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                assertFalse(cause.toString(), cause.toString().contains("top-secret"));
            }
            return exception;
        }
        throw new AssertionError("Expected a WebstoreRequestException");
    }

    private void assertFailure(Type type, String message, int status, String body) {
        String path = "error-" + status + "-" + requests.size();
        answer(path, status, body);
        WebstoreRequestException exception = failure(request(path, GET, false));
        assertEquals(type, exception.getType());
        assertEquals(message, exception.getMessage());
    }

    private ConnectionPool connectionPool() {
        return ((OkHttpClient) ReflectionTestUtils.getField(httpService, "client")).connectionPool();
    }

    @Test
    public void everySuccessStatusIsAcceptedTest() {
        answer("ok", 200, OK);
        answer("created", 201, OK);

        assertEquals("ok", send(request("ok", GET, false)).getMessage());
        assertEquals("ok", send(request("created", POST, false)).getMessage());
    }

    @Test
    public void emptyResponseTest() {
        answer("empty", 204, "");
        GatewayRequest request = request("empty", POST, false);

        assertEquals(Type.PARSE, failure(request).getType());

        request.setEmptyResponseAllowed(true);
        assertNull(send(request));
    }

    @Test
    public void errorFromTheWebstoreTest() {
        assertFailure(Type.AUTHENTICATION, "Invalid secret key", 401, "{\"error\": {\"message\": \"Invalid secret key\", \"type\": \"auth\"}}");
        assertFailure(Type.VALIDATION, "Unknown currency", 422, "{\"error\": {\"message\": \"Unknown currency\"}}");
        assertFailure(Type.SERVER, "Maintenance", 503, "{\"error\": {\"message\": \"Maintenance\"}}");
        assertFailure(Type.AUTHENTICATION, "Key [secret key] is unknown", 403, "{\"error\": {\"message\": \"Key top-secret\\nis unknown\"}}");
    }

    @Test
    public void errorThatIsNotFromTheWebstoreTest() {
        assertFailure(Type.AUTHENTICATION, "The webstore API returned HTTP status 401. Check the secret key.", 401, "");
        assertFailure(Type.AUTHENTICATION, "The webstore API returned HTTP status 403. Check the secret key.", 403, "<html>Forbidden</html>");
        assertFailure(Type.VALIDATION, "The webstore API returned HTTP status 404", 404, "{\"message\": \"Not found\"}");
        assertFailure(Type.RATE_LIMIT, "The webstore API returned HTTP status 429", 429, "slow down");
        assertFailure(Type.SERVER, "The webstore API returned HTTP status 500", 500, "null");
        assertFailure(Type.SERVER, "The webstore API returned HTTP status 502", 502, "<html>Bad Gateway</html>");
    }

    @Test
    public void unreadableSuccessResponseTest() {
        answer("html", 200, "<html>private page</html>");
        answer("wrong-type", 200, "{\"message\": {\"private\": 1}}");
        answer("huge", 200, "{\"message\": \"" + new String(new char[8 * 1024 * 1024]).replace('\0', 'x') + "\"}");

        for (String path : Arrays.asList("html", "wrong-type", "huge")) {
            WebstoreRequestException exception = failure(request(path, GET, true));
            assertEquals(Type.PARSE, exception.getType());
            assertNull(exception.getCause());
            assertFalse(exception.getMessage().contains("private"));
        }
        assertEquals("failures that will not pass are not retried", 3, requests.size());
    }

    @Test
    public void hugeErrorMessageIsShortenedTest() {
        String message = new String(new char[1000]).replace('\0', 'x');
        answer("long", 400, "{\"error\": {\"message\": \"" + message + "\"}}");

        assertEquals(203, failure(request("long", GET, false)).getMessage().length());
    }

    @Test
    public void invalidSettingsTest() {
        client.setSecretKey("top-secreté");
        assertEquals(Type.VALIDATION, failure(request("ok", GET, false)).getType());

        for (String location : Arrays.asList("example.com", "ftp://example.com", "")) {
            client.setWebstoreAPILocation(location);
            try {
                client.buildDefaultRequest("ok", GET, null);
                throw new AssertionError("Expected a WebstoreRequestException for " + location);
            } catch (WebstoreRequestException exception) {
                assertEquals(Type.VALIDATION, exception.getType());
            }
        }
    }

    @Test
    public void timeoutTest() {
        answerLater("slow");

        assertEquals(Type.TIMEOUT, failure(request("slow", POST, false)).getType());
    }

    @Test
    public void noServerTest() {
        server.stop(0);

        assertEquals(Type.TRANSPORT, failure(request("ok", GET, true)).getType());
        assertEquals(2, httpService.pauses.size());
    }

    @Test
    public void temporaryFailuresOfRetryableRequestsAreRetriedTest() {
        answer("down", 502, "");
        answer("limited", 429, "", "Retry-After", "30");
        answer("blocked", 429, "", "Retry-After", "3600");
        answer("dated", 503, "", "Retry-After",
                DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(40)));

        failure(request("down", GET, true));
        assertEquals(3, requests.size());
        assertBetween(1000, 2000, httpService.pauses.get(0));
        assertBetween(2000, 4000, httpService.pauses.get(1));

        failure(request("limited", GET, true));
        assertEquals(6, requests.size());
        assertBetween(30000, 31000, httpService.pauses.get(2));

        failure(request("blocked", GET, true));
        assertEquals("a wait that is too long is left to the next poll", 7, requests.size());

        failure(request("dated", GET, true));
        assertBetween(35000, 42000, httpService.pauses.get(4));
    }

    private static void assertBetween(long min, long max, long value) {
        assertTrue(value + " is not between " + min + " and " + max, value >= min && value <= max);
    }

    @Test
    public void otherRequestsAreNotRetriedTest() {
        answer("down", 503, "", "Retry-After", "0");

        failure(request("down", POST, false));

        assertEquals(Collections.singletonList("POST down"), requests);
        assertTrue(httpService.pauses.isEmpty());
    }

    @Test
    public void connectionClosedByTheWebstoreTest() throws Exception {
        // Like an HTTP/1.0 server, or one which closes idle connections after a few seconds
        try (ServerSocket socket = new ServerSocket(0, 10, InetAddress.getLoopbackAddress())) {
            threads.submit(() -> {
                while (true) {
                    try (Socket connection = socket.accept()) {
                        readRequest(connection);
                        connection.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + OK.length() + "\r\n\r\n" + OK).getBytes());
                    }
                }
            });
            client.setWebstoreAPILocation("http://127.0.0.1:" + socket.getLocalPort());

            for (boolean retryable : new boolean[]{false, false, true, true}) {
                assertEquals("ok", send(request("give", POST, retryable)).getMessage());
            }

            assertEquals(4, requests.size());
            assertTrue(httpService.pauses.isEmpty());
        }
    }

    private void readRequest(Socket connection) throws IOException {
        StringBuilder request = new StringBuilder();
        while (!request.toString().endsWith("\r\n\r\n\"body\"")) {
            int next = connection.getInputStream().read();
            if (next == -1) {
                throw new IOException("Closed");
            }
            request.append((char) next);
        }
        requests.add("POST");
    }

    @Test
    public void redirectedPostTest() {
        answer("moved", 308, "", "Location", "/ok");
        answer("loop", 307, "", "Location", "/loop");
        answer("ok", 200, OK);

        assertEquals("ok", send(request("moved", POST, false)).getMessage());
        assertEquals(Arrays.asList("POST moved", "POST ok"), requests);

        assertEquals("The webstore API returned HTTP status 307", failure(request("loop", POST, false)).getMessage());
    }

    @Test
    public void redirectToAnotherSchemeIsNotFollowedTest() {
        // The other way around, from HTTPS to HTTP, would send the secret key without encryption
        answer("moved", 308, "", "Location", "https://127.0.0.1/ok");

        assertEquals("The webstore API returned HTTP status 308", failure(request("moved", POST, false)).getMessage());
        assertEquals("The webstore API returned HTTP status 308", failure(request("moved", GET, false)).getMessage());
    }

    @Test
    public void interruptIsKeptTest() {
        answer("ok", 200, OK);

        Thread.currentThread().interrupt();
        Type whileSending = failure(request("ok", POST, false)).getType();
        boolean interrupted = Thread.interrupted();

        assertEquals(Type.CANCELLED, whileSending);
        assertTrue(interrupted);
    }

    @Test
    public void interruptWhileWaitingForARetryTest() {
        answer("down", 502, "");
        HttpService interruptedWhileWaiting = new HttpService() {
            @Override
            boolean pause(long millis) throws InterruptedException {
                Thread.currentThread().interrupt();
                return super.pause(millis);
            }
        };
        String location = client.getWebstoreAPILocation();
        client = new WebstoreHTTPClient(interruptedWhileWaiting).setSecretKey("top-secret").setWebstoreAPILocation(location);

        Type type = failure(request("down", GET, true)).getType();
        boolean interrupted = Thread.interrupted();

        assertEquals(Type.CANCELLED, type);
        assertTrue(interrupted);
        assertEquals(1, requests.size());
    }

    @Test
    public void connectionIsReusedAndReleasedTest() {
        answer("ok", 200, OK);
        answer("down", 500, "<html>broken</html>");
        WebstoreHTTPClient otherClient = new WebstoreHTTPClient(httpService).setSecretKey("top-secret")
                .setWebstoreAPILocation(client.getWebstoreAPILocation());

        send(request("ok", GET, false));
        failure(request("down", GET, true));
        otherClient.sendRequest(request("ok", GET, false), GiveCurrencyResponse.class);

        assertEquals(1, connectionPool().connectionCount());
        assertEquals(1, connectionPool().idleConnectionCount());

        httpService.close();
        assertEquals(0, connectionPool().connectionCount());
    }

    @Test
    public void closeCancelsReadsTest() throws Exception {
        answerLater("slow");
        Future<WebstoreRequestException> running = threads.submit(() -> failure(request("slow", GET, true)));
        assertTrue(requestReceived.await(5, TimeUnit.SECONDS));

        httpService.close();

        assertEquals(Type.CANCELLED, running.get(5, TimeUnit.SECONDS).getType());
        assertEquals(Type.CANCELLED, failure(request("slow", GET, true)).getType());
        assertEquals("nothing is sent after close()", 1, requests.size());
    }

    @Test
    public void closeLetsAcknowledgementsFinishTest() throws Exception {
        answerLater("acknowledge");
        Future<GiveCurrencyResponse> running = threads.submit(() -> send(request("acknowledge", POST, false)));
        assertTrue(requestReceived.await(5, TimeUnit.SECONDS));

        httpService.close();
        mayAnswer.countDown();

        assertEquals("ok", running.get(5, TimeUnit.SECONDS).getMessage());
        assertEquals(0, connectionPool().connectionCount());
    }
}
