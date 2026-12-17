package net.donationstore.commands;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.donationstore.config.PluginConfig;
import net.donationstore.enums.CommandType;
import net.donationstore.http.HttpService;
import net.donationstore.http.WebstoreConnection;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Runs the commands against a local webstore, the way the platform plugins do.
 */
public class CommandServiceTest {

    private static final String NOT_SETUP = "Cannot run commands as this plugin has not yet been setup.";
    private static final String NO_PERMISSION = "You don't have permission to execute that command.";
    private static final String WAIT = "Please wait for your previous command to finish.";
    private static final String FAILED = "That did not work. The server log has the details.";
    private static final String BUSY = "The webstore is busy. Please try again later.";

    private final ObjectMapper objectMapper = new ObjectMapper();

    // "path secret-key body" of every request
    private final ConcurrentLinkedQueue<String> requests = new ConcurrentLinkedQueue<>();
    private final CountDownLatch requestReceived = new CountDownLatch(1);
    private volatile CountDownLatch webstoreDelay = new CountDownLatch(0);

    private final ConcurrentLinkedQueue<String> log = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<WebstoreConnection> saved = new ConcurrentLinkedQueue<>();
    // Replies that wait for the server thread
    private final BlockingQueue<Runnable> serverThread = new LinkedBlockingQueue<>();
    private volatile Exception saveFailure;
    private volatile WebstoreConnection connection;

    private HttpServer webstore;
    private ExecutorService webstoreThreads;
    private String url;
    private CommandService service;
    private final HttpService httpService = new HttpService();

    @Before
    public void setup() throws Exception {
        System.setProperty(PluginConfig.ALLOW_HTTP_PROPERTY, "true");
        webstoreThreads = Executors.newCachedThreadPool();
        webstore = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        webstore.setExecutor(webstoreThreads);
        webstore.createContext("/api/", this::handle);
        webstore.start();
        url = "http://127.0.0.1:" + webstore.getAddress().getPort() + "/api";
        connection = WebstoreConnection.of("good-key", url);
        service = new CommandService(platform(), httpService);
    }

    @After
    public void tearDown() {
        webstoreDelay.countDown();
        httpService.close();
        service.close();
        webstore.stop(0);
        webstoreThreads.shutdownNow();
        System.clearProperty(PluginConfig.ALLOW_HTTP_PROPERTY);
    }

    private CommandService.Platform platform() {
        return new CommandService.Platform() {
            @Override
            public void run(Runnable task) {
                serverThread.add(task);
            }

            @Override
            public WebstoreConnection getConnection() {
                return connection;
            }

            @Override
            public void saveConnection(WebstoreConnection newConnection) throws Exception {
                if (saveFailure != null) {
                    throw saveFailure;
                }
                saved.add(newConnection);
                connection = newConnection;
            }

            @Override
            public void log(String message) {
                log.add(message);
            }
        };
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath().replace("/api/", "");
        String key = exchange.getRequestHeaders().getFirst("Secret-Key");
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        for (int read = exchange.getRequestBody().read(); read != -1; read = exchange.getRequestBody().read()) {
            body.write(read);
        }
        String text = new String(body.toByteArray(), StandardCharsets.UTF_8);
        requests.add((path + " " + key + " " + text).trim());
        requestReceived.countDown();

        try {
            webstoreDelay.await();
        } catch (InterruptedException exception) {
            return;
        }

        int status = 200;
        String response;
        JsonNode json = text.isEmpty() ? null : objectMapper.readTree(text);
        if (!"good-key".equals(key) && !"new-key".equals(key)) {
            status = 401;
            response = "{\"error\": {\"message\": \"Invalid secret key " + key + "\"}}";
        } else if (path.equals("information")) {
            response = "{\"webstore\": {\"name\": \"Example Store\"}}";
        } else if (path.equals("currency/balances")) {
            response = "{\"balances\": {\"gold\": \"10\"}}";
        } else if (path.equals("currency/code/generate")) {
            response = "{\"code\": \"code-of-" + json.get("uuid").asText() + "\"}";
        } else if (json.get("username").asText().equals("broken")) {
            response = "not json";
        } else {
            response = String.format("{\"message\": \"%s %s given to %s\"}", json.get("amount").asText(),
                    json.get("currency_code").asText(), json.get("username").asText());
        }
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static class Sender implements CommandSource {
        private final UUID playerId;
        private final boolean console;
        private final List<String> permissions;
        private final List<String> messages = new ArrayList<>();

        private Sender(UUID playerId, boolean console, String... permissions) {
            this.playerId = playerId;
            this.console = console;
            this.permissions = Arrays.asList(permissions);
        }

        @Override
        public String getName() {
            return "Sender";
        }

        @Override
        public UUID getPlayerId() {
            return playerId;
        }

        @Override
        public boolean isConsole() {
            return console;
        }

        @Override
        public boolean hasPermission(String permission) {
            return permissions.contains(permission);
        }

        @Override
        public void sendMessage(String message) {
            messages.add(message);
        }
    }

    private static final String[] ALL_PERMISSIONS = {"donationstore.admin", "donationstore.balance", "donationstore.code",
            "donationstore.currency", "donationstore.help"};

    private static Sender console() {
        return new Sender(null, true, ALL_PERMISSIONS);
    }

    private static Sender player(String... permissions) {
        return new Sender(UUID.randomUUID(), false, permissions);
    }

    private static Sender admin() {
        return player(ALL_PERMISSIONS);
    }

    private void execute(Sender sender, String command) {
        service.execute(sender, command.split(" "));
    }

    private void runNextReply() throws InterruptedException {
        Runnable reply = serverThread.poll(10, TimeUnit.SECONDS);
        assertNotNull("no reply", reply);
        reply.run();
    }

    private List<String> executeAndWait(Sender sender, String command) throws InterruptedException {
        execute(sender, command);
        assertEquals("replies only on the server thread", Collections.emptyList(), sender.messages);
        runNextReply();
        return sender.messages;
    }

    /** The command has to be answered at once, without a request or a change. */
    private void assertRefused(Sender sender, String command, String message) {
        execute(sender, command);

        assertEquals(Collections.singletonList(message), sender.messages);
        assertTrue(requests.isEmpty());
        assertTrue(serverThread.isEmpty());
        assertTrue(saved.isEmpty());
    }

    @Test
    public void firstConnectTest() throws Exception {
        connection = null;

        assertRefused(console(), "currency Steve gold 5", NOT_SETUP);
        Sender console = console();
        execute(console, "help");
        assertTrue(console.messages.toString(), console.messages.get(1).startsWith("/ds connect <secret-key> <webstore-api-location>"));

        assertEquals(Arrays.asList("Connected to webstore Example Store", "Donation Store will now start retrieving commands occasionally"),
                executeAndWait(console(), "connect good-key " + url));
        assertEquals("good-key", connection.getSecretKey());
        assertEquals(url, connection.getApiLocation());
        assertEquals(Collections.singletonList(connection), new ArrayList<>(saved));
    }

    @Test
    public void reconnectTest() throws Exception {
        executeAndWait(console(), "connect new-key " + url);
        executeAndWait(console(), "currency Steve gold 5");

        assertEquals("new-key", connection.getSecretKey());
        assertTrue(requests.toString(), requests.stream().allMatch(request -> request.contains(" new-key")));
    }

    @Test
    public void failedConnectKeepsTheConnectionAndHidesTheKeyTest() throws Exception {
        assertEquals(Collections.singletonList(FAILED), executeAndWait(console(), "connect wrong-key " + url));

        assertEquals("good-key", connection.getSecretKey());
        assertTrue(saved.isEmpty());
        assertEquals(Collections.singletonList("'/ds connect' from Sender failed: net.donationstore.exception.WebstoreRequestException: Invalid secret key [secret key]"), new ArrayList<>(log));
    }

    @Test
    public void failedSaveKeepsConnectionTest() throws Exception {
        saveFailure = new IOException("disk full");

        assertEquals(Collections.singletonList(FAILED), executeAndWait(console(), "connect new-key " + url));
        assertEquals("good-key", connection.getSecretKey());
        assertTrue(log.toString().contains("disk full"));
    }

    @Test
    public void helpListsOnlyWhatTheSenderMayRunTest() {
        Sender player = player("donationstore.help", "donationstore.balance", "donationstore.admin");
        execute(player, "help");
        assertEquals(Arrays.asList("Help: ", "/ds balance : Gets your virtual currency balances", "/ds help : Runs the help command"), player.messages);

        Sender console = console();
        execute(console, "help");
        assertEquals(Arrays.asList("Help: ", "/ds connect <secret-key> <webstore-api-location> : Connects the plugin to your webstore",
                "/ds currency <player> <currency-code> <amount> : Gives that player that amount of that currency",
                "/ds help : Runs the help command"), console.messages);
    }

    @Test
    public void balanceCodeAndCurrencyTest() throws Exception {
        Sender player = player("donationstore.balance");
        assertEquals(Collections.singletonList("gold: 10"), executeAndWait(player, "BALANCE"));
        assertEquals("currency/balances good-key {\"uuid\":\"" + player.playerId + "\"}", requests.poll());

        player = player("donationstore.code");
        assertEquals(Collections.singletonList("Currency Code: code-of-" + player.playerId), executeAndWait(player, "code"));
        requests.clear();

        assertEquals(Collections.singletonList("5 gold given to Steve"), executeAndWait(player("donationstore.currency"), "currency Steve gold 5"));
        assertEquals(Collections.singletonList("2.50 gold given to Alex"), executeAndWait(console(), "currency Alex gold 2.50"));
        assertEquals("{\"amount\":\"5\",\"username\":\"Steve\",\"currency_code\":\"gold\"}", requests.poll().split(" ", 3)[2]);
    }

    @Test
    public void invalidUsageTest() {
        assertRefused(admin(), "unknown", "That command doesn't exist.");
        assertRefused(admin(), "balance Steve", "Invalid usage of command. Usage: /ds balance");
        assertRefused(admin(), "currency Steve gold", "Invalid usage of command. Usage: /ds currency <player> <currency-code> <amount>");
        assertRefused(admin(), "currency Steve gold lots", "The amount must be a number.");
        assertRefused(console(), "connect key", "Invalid usage of command. Usage: /ds connect <secret-key> <webstore-api-location>");
        assertRefused(console(), "connect  " + url, "The secret key and the API location may not be empty.");
    }

    @Test
    public void senderAndPermissionPolicyTest() {
        Sender commandBlock = new Sender(null, false, "donationstore.admin", "donationstore.balance");

        assertRefused(admin(), "connect new-key " + url, "For security reasons, that command can only be executed from the console.");
        assertRefused(commandBlock, "connect new-key " + url, "For security reasons, that command can only be executed from the console.");
        assertRefused(console(), "balance", "That command can only be executed by a player.");
        assertRefused(console(), "code", "That command can only be executed by a player.");
        for (String command : Arrays.asList("balance", "code", "currency Steve gold 5", "currency", "help")) {
            assertRefused(player(), command, NO_PERMISSION);
        }
        assertRefused(new Sender(null, true), "currency Steve gold 5", NO_PERMISSION);
    }

    @Test
    public void platformCommandTest() {
        service.close();
        connection = null;
        service = new CommandService(platform(), httpService, new Command("reload", "Reloads", "donationstore.admin", CommandType.ANY) {
            @Override
            public boolean usesWebstore() {
                return false;
            }

            @Override
            public Call prepare(CommandSource source, List<String> arguments) {
                return client -> {
                    if (source.isConsole()) {
                        throw new IOException("broken file");
                    }
                    return Collections.singletonList("Reloaded");
                };
            }
        });

        assertRefused(player(), "reload", NO_PERMISSION);
        assertRefused(admin(), "Reload", "Reloaded");
        assertRefused(console(), "reload", FAILED);
        assertEquals(Collections.singletonList("'/ds reload' from Sender failed: java.io.IOException: broken file"), new ArrayList<>(log));
        assertEquals(Collections.singletonList("reload"), service.complete(admin(), new String[]{"r"}));
    }

    @Test
    public void completionsTest() {
        assertEquals(Arrays.asList("connect", "currency", "help"), service.complete(console(), new String[]{""}));
        assertEquals(Arrays.asList("code", "currency"), service.complete(admin(), new String[]{"C"}));
        assertEquals(Collections.emptyList(), service.complete(player(), new String[]{}));
        assertEquals(Collections.emptyList(), service.complete(admin(), new String[]{"currency", ""}));
    }

    @Test
    public void unexpectedResponseIsNotShownToPlayerTest() throws Exception {
        assertEquals(Collections.singletonList(FAILED), executeAndWait(player("donationstore.currency"), "currency broken gold 5"));
        assertTrue(log.toString(), log.size() == 1 && log.toString().contains("could not be read"));
    }

    @Test
    public void concurrentSendersGetTheirOwnResultTest() throws Exception {
        List<Sender> players = new ArrayList<>();
        ExecutorService callers = Executors.newFixedThreadPool(8);
        for (int i = 0; i < 80; i++) {
            Sender player = player("donationstore.code");
            players.add(player);
            callers.execute(() -> execute(player, "code"));
        }
        for (int i = 0; i < players.size(); i++) {
            runNextReply();
        }
        callers.shutdown();

        for (Sender player : players) {
            assertEquals(Collections.singletonList("Currency Code: code-of-" + player.playerId), player.messages);
        }
    }

    @Test(timeout = 20000)
    public void slowWebstoreDoesNotBlockCallersAndWorkIsBoundedTest() throws Exception {
        webstoreDelay = new CountDownLatch(1);
        List<Sender> refused = new ArrayList<>();

        // 4 threads and 100 waiting commands
        for (int i = 0; i < 110; i++) {
            Sender sender = console();
            execute(sender, "currency Steve gold 5");
            if (!sender.messages.isEmpty()) {
                assertEquals(Collections.singletonList(BUSY), sender.messages);
                refused.add(sender);
            }
        }

        assertEquals(6, refused.size());
        assertTrue(requests.size() <= 4);
    }

    @Test
    public void playerRunsOneCommandAtATimeTest() throws Exception {
        webstoreDelay = new CountDownLatch(1);
        Sender player = admin();

        execute(player, "code");
        execute(player, "code");
        assertEquals(Collections.singletonList(WAIT), player.messages);
        webstoreDelay.countDown();
        runNextReply();
        assertEquals(1, requests.size());

        execute(player, "balance");
        runNextReply();
        assertEquals(Arrays.asList(WAIT, "Currency Code: code-of-" + player.playerId, "gold: 10"), player.messages);
    }

    @Test
    public void closeCancelsRunningCommandsTest() throws Exception {
        webstoreDelay = new CountDownLatch(1);
        Sender running = console();
        Sender late = console();
        execute(running, "connect new-key " + url);
        assertTrue(requestReceived.await(10, TimeUnit.SECONDS));

        httpService.close();
        service.close();
        runNextReply();
        execute(late, "help");

        assertEquals(Collections.emptyList(), running.messages);
        assertEquals(Collections.emptyList(), late.messages);
        assertTrue(saved.isEmpty() && log.isEmpty());
    }

    @Test
    public void replyThatWaitsForTheServerThreadIsDroppedOnCloseTest() throws Exception {
        Sender sender = console();
        execute(sender, "connect new-key " + url);
        Runnable reply = serverThread.poll(10, TimeUnit.SECONDS);

        service.close();
        reply.run();

        assertEquals(Collections.emptyList(), sender.messages);
        assertTrue(saved.isEmpty());
    }
}
