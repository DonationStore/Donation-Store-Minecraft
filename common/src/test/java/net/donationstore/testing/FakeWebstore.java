package net.donationstore.testing;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.donationstore.config.PluginConfig;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A webstore API on a local port. It records each request as "METHOD path body", and answers with the response that was
 * set for that path. Plain HTTP is allowed until it is closed. Also used by the tests of the platform modules.
 */
public class FakeWebstore implements AutoCloseable {

    public static final String SECRET_KEY = "top-secret-key";

    /** Command 1 in {@link #QUEUE} once its placeholders are replaced. */
    public static final String PURCHASED_COMMAND =
            "all Buyer 28408e37-5b7d-4c6d-b723-b7a845418dcd tx-7 lobby 2 3 9.99 VIP red";

    /** Command 1 can always run, command 2 needs its player online, and command 3 does not exist on the server. */
    public static final String QUEUE = readResource("/queue.json");

    public final List<String> requests = new CopyOnWriteArrayList<>();

    private final Map<String, Object[]> responses = new ConcurrentHashMap<>();
    private final HttpServer server;

    public FakeWebstore() throws IOException {
        System.setProperty(PluginConfig.ALLOW_HTTP_PROPERTY, "true");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        respond("information", 200, "{\"webstore\": {\"name\": \"Example Store\"}, \"server\": {\"name\": \"lobby\"}}");
        respond("queue", 200, QUEUE);
        respond("commands/execute", 200, "{\"message\": \"ok\"}");
        respond("currency/balances", 200, "{\"balances\": {\"EUR\": \"1.00\"}}");
        respond("currency/code/generate", 200, "{\"code\": \"D3CRWAZ47A\"}");
        respond("currency/give", 200, "{\"message\": \"10 EUR given to Buyer\"}");
    }

    public void respond(String path, int status, String body) {
        responses.put(path, new Object[]{status, body});
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/api";
    }

    @Override
    public void close() {
        server.stop(0);
        System.clearProperty(PluginConfig.ALLOW_HTTP_PROPERTY);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath().replaceFirst("^/api/", "");
        String body = new String(readAll(exchange.getRequestBody()), StandardCharsets.UTF_8);
        requests.add(String.format("%s %s %s", exchange.getRequestMethod(), path, body).trim());

        Object[] response = responses.getOrDefault(path, new Object[]{404, ""});
        if (!SECRET_KEY.equals(exchange.getRequestHeaders().getFirst("Secret-Key"))) {
            response = new Object[]{401, "{\"error\": {\"message\": \"Invalid secret key\"}}"};
        }
        byte[] payload = ((String) response[1]).getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders((int) response[0], payload.length == 0 ? -1 : payload.length);
        exchange.getResponseBody().write(payload);
        exchange.close();
    }

    private static String readResource(String name) {
        try (InputStream stream = FakeWebstore.class.getResourceAsStream(name)) {
            return new String(readAll(stream), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static byte[] readAll(InputStream stream) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int length = stream.read(buffer); length != -1; length = stream.read(buffer)) {
            bytes.write(buffer, 0, length);
        }
        return bytes.toByteArray();
    }
}
