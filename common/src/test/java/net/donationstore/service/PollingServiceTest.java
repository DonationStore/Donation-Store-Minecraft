package net.donationstore.service;

import com.sun.net.httpserver.HttpServer;
import net.donationstore.commands.CommandService;
import net.donationstore.commands.CommandSource;
import net.donationstore.commands.QueueRunner;
import net.donationstore.config.ConfigFile;
import net.donationstore.config.ConfigFileTest;
import net.donationstore.config.PluginConfig;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PollingServiceTest {

    private static class ScheduledPoll {
        private Runnable task;
        private int delay;
        private boolean cancelled;
        private boolean started;

        private void run() {
            started = true;
            task.run();
        }
    }

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path file;
    private HttpServer webstore;
    private String location;
    private List<ScheduledPoll> scheduled;
    private List<String> logs;
    private List<String> requests;
    private List<String> executed;
    private final BlockingQueue<Runnable> answers = new LinkedBlockingQueue<>();
    private PollingService service;
    private CommandService commands;

    // What the webstore does
    private volatile String acceptedKey = "good-key";
    private volatile boolean acknowledges = true;
    private volatile CountDownLatch queueRequested = new CountDownLatch(1);
    private volatile CountDownLatch answerQueue = new CountDownLatch(0);
    private final CountDownLatch confirmationReceived = new CountDownLatch(1);
    private volatile CountDownLatch answerConfirmation = new CountDownLatch(0);

    @Before
    public void setup() throws Exception {
        System.setProperty(PluginConfig.ALLOW_HTTP_PROPERTY, "true");
        logs = new CopyOnWriteArrayList<>();
        requests = new CopyOnWriteArrayList<>();
        executed = new CopyOnWriteArrayList<>();
        scheduled = new CopyOnWriteArrayList<>();

        webstore = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        webstore.createContext("/", exchange -> {
            String key = exchange.getRequestHeaders().getFirst("Secret-Key");
            String path = exchange.getRequestURI().getPath();
            requests.add(key + " " + path);
            int status = 200;
            String body = "{}";
            if (!key.equals(acceptedKey)) {
                status = 401;
                body = "{\"error\": {\"message\": \"Invalid secret key " + key + "\"}}";
            } else if (path.equals("/api/information")) {
                body = "{\"webstore\": {\"name\": \"Example Store\"}}";
            } else if (path.equals("/api/queue")) {
                queueRequested.countDown();
                await(answerQueue);
                body = "{\"webstore\": {\"type\": \"ON\"}, \"payments\": [{\"commands\": [{\"id\": 7, \"command\": \"give\"}]}]}";
            } else if (path.equals("/api/commands/execute")) {
                confirmationReceived.countDown();
                await(answerConfirmation);
                // Not an error which the client tries again after a while
                status = acknowledges ? 200 : 400;
            }
            exchange.sendResponseHeaders(status, body.length());
            exchange.getResponseBody().write(body.getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });
        webstore.setExecutor(Executors.newCachedThreadPool());
        webstore.start();
        location = "http://127.0.0.1:" + webstore.getAddress().getPort() + "/api";

        file = folder.getRoot().toPath().resolve("config.yml");
        ConfigFile configFile = new ConfigFile(file, ConfigFile.Format.YAML, text -> ConfigFileTest.parse(text, ": "), logs::add);
        service = new PollingService(configFile, this::schedule, log -> new QueueRunner(Runnable::run,
                (command, offlineMode) -> true, command -> executed.add(command.id), folder.getRoot().toPath(), log),
                (level, message) -> logs.add(message));
        commands = service.createCommandService(answers::add);
    }

    @After
    public void cleanup() {
        answerQueue.countDown();
        answerConfirmation.countDown();
        service.close(0);
        commands.close();
        webstore.stop(0);
        ((ExecutorService) webstore.getExecutor()).shutdownNow();
        System.clearProperty(PluginConfig.ALLOW_HTTP_PROPERTY);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private Runnable schedule(Runnable task, int delay) {
        ScheduledPoll poll = new ScheduledPoll();
        poll.task = task;
        poll.delay = delay;
        scheduled.add(poll);
        return () -> {
            assertFalse("A running poll must not be cancelled", poll.started);
            poll.cancelled = true;
        };
    }

    private ScheduledPoll onlyWaitingPoll() {
        ScheduledPoll waiting = null;
        for (ScheduledPoll poll : scheduled) {
            if (!poll.cancelled && !poll.started) {
                assertEquals("More than one poll is waiting", null, waiting);
                waiting = poll;
            }
        }
        return waiting;
    }

    private static class Sender implements CommandSource {
        private final boolean console;
        private final boolean admin;
        private final List<String> messages = new ArrayList<>();

        private Sender(boolean console, boolean admin) {
            this.console = console;
            this.admin = admin;
        }

        @Override
        public String getName() {
            return "Sender";
        }

        @Override
        public UUID getPlayerId() {
            return null;
        }

        @Override
        public boolean isConsole() {
            return console;
        }

        @Override
        public boolean hasPermission(String permission) {
            return admin;
        }

        @Override
        public void sendMessage(String message) {
            messages.add(message);
        }
    }

    private List<String> run(Sender sender, String... args) throws Exception {
        commands.execute(sender, args);
        if (sender.messages.isEmpty()) {
            Runnable answer = answers.poll(10, TimeUnit.SECONDS);
            assertNotNull("no answer", answer);
            answer.run();
        }
        return sender.messages;
    }

    private List<String> console(String... args) throws Exception {
        return run(new Sender(true, true), args);
    }

    private void assertFails(String... args) throws Exception {
        assertEquals(Arrays.asList("That did not work. The server log has the details."), console(args));
    }

    private String lastLog() {
        return logs.get(logs.size() - 1);
    }

    private String status() throws Exception {
        String status = String.join("\n", console("status"));
        assertFalse(status, status.contains("-key"));
        return status;
    }

    private String savedFile() throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private void connect() throws Exception {
        service.start();
        console("connect", "good-key", location);
    }

    @Test
    public void unconnectedPluginRemindsOnceAndDoesNotPollTest() throws Exception {
        service.start();

        assertTrue(scheduled.isEmpty());
        assertEquals(2, logs.size());
        assertTrue(status().contains("not connected"));
        assertFalse(service.getConfig().isConnected());
    }

    @Test
    public void connectValidatesSavesAndPollsTest() throws Exception {
        service.start();

        assertEquals("Connected to webstore Example Store", console("connect", "good-key", location + "/").get(0));
        assertTrue(savedFile().contains("secret_key: \"good-key\""));
        assertTrue(savedFile().contains("webstore_api_location: \"" + location + "\""));
        assertTrue(status().contains("Last poll: none yet"));
        assertEquals(1, onlyWaitingPoll().delay);

        onlyWaitingPoll().run();

        assertEquals(Arrays.asList("7"), executed);
        assertEquals(180, onlyWaitingPoll().delay);
        assertTrue(status(), status().contains("127.0.0.1 (not encrypted)"));
        assertTrue(status(), status().contains("succeeded"));
        assertTrue(status(), status().matches("(?s).*Next poll: in 1(79|80) seconds.*"));
        assertTrue(status(), status().contains("API protocol version: 2.5 and 2.6"));
    }

    @Test
    public void savedConnectionIsUsedAfterARestartTest() throws Exception {
        connect();
        scheduled.clear();

        service.start();

        assertEquals(20, onlyWaitingPoll().delay);
        onlyWaitingPoll().run();
        assertEquals(Arrays.asList("7"), executed);
    }

    @Test
    public void keyIsRotatedWithoutRunningCommandsAgainTest() throws Exception {
        connect();
        acknowledges = false;
        onlyWaitingPoll().run();
        assertTrue(status(), status().contains("not yet confirmed to the webstore: 1"));

        acceptedKey = "new-key";
        acknowledges = true;
        console("connect", "new-key", location);
        onlyWaitingPoll().run();

        assertEquals(Arrays.asList("7"), executed);
        assertEquals("new-key /api/commands/execute", requests.get(requests.size() - 1));
        assertTrue(status(), status().contains("not yet confirmed to the webstore: 0"));
    }

    @Test
    public void resetAndReconnectDoesNotRunCommandsAgainTest() throws Exception {
        connect();
        acknowledges = false;
        onlyWaitingPoll().run();

        console("reset");
        assertEquals(null, onlyWaitingPoll());
        assertFalse(savedFile().contains("good-key"));
        assertTrue(status().contains("not connected"));
        console("connect", "good-key", location);
        onlyWaitingPoll().run();

        assertEquals(Arrays.asList("7"), executed);
    }

    @Test
    public void refusedCredentialsKeepTheOldOnesTest() throws Exception {
        connect();
        String before = savedFile();

        assertFails("connect", "bad-key", location);
        assertTrue(lastLog(), lastLog().endsWith("Invalid secret key [secret key]"));
        assertFails("connect", "good-key", location + "/wrong");
        assertTrue(lastLog(), lastLog().endsWith("did not answer like a Donation Store webstore."));
        assertTrue(console("connect", "good-key", "ftp://example.com").get(0).contains("not valid"));

        assertEquals(before, savedFile());
        assertEquals("good-key", service.getConfig().getSecretKey());
        onlyWaitingPoll().run();
        assertEquals(Arrays.asList("7"), executed);
    }

    @Test
    public void failedSaveKeepsTheOldCredentialsTest() throws Exception {
        connect();
        acceptedKey = "new-key";
        Assume.assumeFalse("root".equals(System.getProperty("user.name")));
        assertTrue(folder.getRoot().setWritable(false));
        try {
            assertFails("connect", "new-key", location);
        } finally {
            assertTrue(folder.getRoot().setWritable(true));
        }

        assertEquals("good-key", service.getConfig().getSecretKey());
        assertTrue(savedFile().contains("good-key"));
    }

    @Test
    public void httpIsRefusedBeforeTheKeyIsSentTest() throws Exception {
        System.clearProperty(PluginConfig.ALLOW_HTTP_PROPERTY);
        service.start();

        assertTrue(console("connect", "good-key", location).get(0).contains("must start with https://"));

        Files.write(file, ("secret_key: \"good-key\"\nwebstore_api_location: \"" + location + "\"\n").getBytes(StandardCharsets.UTF_8));
        service.start();

        assertTrue(status(), status().contains("must start with https://"));
        assertTrue(scheduled.isEmpty());
        assertTrue(requests.isEmpty());
    }

    @Test
    public void failedPollsBackOffAndRecoverTest() throws Exception {
        connect();
        acceptedKey = "other-key";

        onlyWaitingPoll().run();
        assertEquals(360, onlyWaitingPoll().delay);
        onlyWaitingPoll().run();
        assertEquals(720, onlyWaitingPoll().delay);
        onlyWaitingPoll().run();
        assertEquals(900, onlyWaitingPoll().delay);
        assertTrue(status(), status().contains("Invalid secret key [secret key] (failed polls in a row: 3)"));
        console("reload");
        assertFalse(status(), status().contains("succeeded"));
        assertFalse(String.join("\n", logs).contains("good-key"));

        acceptedKey = "good-key";
        onlyWaitingPoll().run();
        assertEquals(180, onlyWaitingPoll().delay);
        assertFalse(status().contains("Problem"));
    }

    @Test
    public void backoffNeverShortensTheDelayTest() {
        assertEquals(5, PollingService.nextDelay(5, 0));
        assertEquals(900, PollingService.nextDelay(5, 1000));
        assertEquals(86400, PollingService.nextDelay(86400, 1000));
    }

    @Test
    public void reloadReplacesTheWaitingPollTest() throws Exception {
        connect();
        Files.write(file, savedFile().replace("queue_delay: 180", "queue_delay: 60").getBytes(StandardCharsets.UTF_8));

        console("reload");
        console("reload");
        onlyWaitingPoll().run();

        assertEquals(60, onlyWaitingPoll().delay);
    }

    @Test
    public void invalidReloadKeepsTheSettingsTest() throws Exception {
        connect();
        ScheduledPoll waiting = onlyWaitingPoll();
        String valid = savedFile();
        for (String invalid : new String[]{valid.replace("queue_delay: 180", "queue_delay: -1"), valid.replace("good-key", "")}) {
            Files.write(file, invalid.getBytes(StandardCharsets.UTF_8));
            assertFails("reload");
        }

        assertEquals(waiting, onlyWaitingPoll());
        assertEquals(180, service.getConfig().getQueueDelay());
    }

    @Test
    public void reloadDuringAPollDoesNotCreateASecondPollerTest() throws Exception {
        connect();
        answerQueue = new CountDownLatch(1);
        Thread running = new Thread(onlyWaitingPoll()::run);
        running.start();
        await(queueRequested);
        assertTrue(status(), status().contains("one is running now"));

        console("reload");
        ScheduledPoll next = onlyWaitingPoll();
        Thread waiting = new Thread(next::run);
        waiting.start();
        waiting.join(200);
        assertTrue("Polls must not overlap", waiting.isAlive());
        assertEquals(1, requests.stream().filter(request -> request.endsWith("/queue")).count());

        answerQueue.countDown();
        running.join(10000);
        waiting.join(10000);

        assertEquals(180, onlyWaitingPoll().delay);
    }

    @Test
    public void cancelledPollDoesNothingWhenItStillStartsTest() throws Exception {
        connect();
        ScheduledPoll old = onlyWaitingPoll();
        console("reload");
        requests.clear();

        old.task.run();

        assertTrue(requests.isEmpty());
    }

    @Test
    public void closeLetsTheRunningPollConfirmItsCommandsTest() throws Exception {
        connect();
        answerConfirmation = new CountDownLatch(1);
        Thread running = new Thread(onlyWaitingPoll()::run);
        running.start();
        await(confirmationReceived);
        new Thread(() -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            answerConfirmation.countDown();
        }).start();

        service.close(10);

        assertEquals(0, answerConfirmation.getCount());
        assertTrue(logs.toString(), lastLog().contains("The webstore confirmed purchased commands [7]"));
        assertEquals(null, onlyWaitingPoll());
        console("reload");
        assertEquals(null, onlyWaitingPoll());
    }

    @Test
    public void playersCanNotChangeTheConnectionTest() throws Exception {
        service.start();

        for (String[] command : new String[][]{{"connect", "good-key", location}, {"reset"}}) {
            assertTrue(run(new Sender(false, true), command).get(0).contains("only be executed from the console"));
        }
        for (String name : new String[]{"status", "reload"}) {
            assertFalse(run(new Sender(false, true), name).get(0).contains("permission"));
            assertTrue(run(new Sender(false, false), name).get(0).contains("You don't have permission"));
        }
        assertTrue(requests.isEmpty());
    }
}
