package net.donationstore.bukkit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.donationstore.config.PluginConfig;
import org.bukkit.Server;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginLoader;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Answers;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Runs the plugin against a webstore on localhost. The test thread is the server thread. Every call to the server, a
 * sender or the config from another thread is recorded, and fails the test.
 */
public class DonationStorePluginThreadTest {

    private static final String SECRET = "test-secret";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final Thread serverThread = Thread.currentThread();
    private final List<String> offThreadCalls = new CopyOnWriteArrayList<>();
    private final Queue<Runnable> nextTick = new ConcurrentLinkedQueue<>();
    private final ExecutorService asyncThreads = Executors.newCachedThreadPool();

    private final List<String> dispatched = new CopyOnWriteArrayList<>();
    private final List<String> answers = new CopyOnWriteArrayList<>();
    private final List<String> log = new CopyOnWriteArrayList<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();

    private volatile CountDownLatch webstoreGate = new CountDownLatch(0);
    private volatile boolean enabled = true;
    private volatile int status = 200;
    private volatile String queue = "";
    private volatile Runnable poll;

    private HttpServer webstore;
    private String url;
    private Server server;
    private BukkitScheduler scheduler;
    private BukkitTask timer;
    private DonationStorePlugin plugin;

    @Before
    public void setup() throws Exception {
        System.setProperty(PluginConfig.ALLOW_HTTP_PROPERTY, "true");
        webstore = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        webstore.createContext("/", this::serve);
        webstore.setExecutor(asyncThreads);
        webstore.start();
        url = "http://127.0.0.1:" + webstore.getAddress().getPort();

        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                log.add(record.getMessage().replace("[Donation-Store-Bukkit] ", ""));
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });

        timer = mock(BukkitTask.class);
        scheduler = mock(BukkitScheduler.class);
        doAnswer(this::runTask).when(scheduler).runTask(any(), any(Runnable.class));
        doAnswer(invocation -> {
            asyncThreads.execute(invocation.getArgument(1));
            return null;
        }).when(scheduler).runTaskAsynchronously(any(), any(Runnable.class));
        doAnswer(invocation -> {
            poll = invocation.getArgument(1);
            return timer;
        }).when(scheduler).runTaskLaterAsynchronously(any(), any(Runnable.class), anyLong());
        doAnswer(this::callSyncMethod).when(scheduler).callSyncMethod(any(), any());

        server = onServerThreadOnly(Server.class);
        ConsoleCommandSender console = sender(ConsoleCommandSender.class, "CONSOLE");
        doReturn(logger).when(server).getLogger();
        doAnswer(invocation -> scheduler).when(server).getScheduler();
        doAnswer(checked(invocation -> console)).when(server).getConsoleSender();
        doAnswer(checked(this::dispatch)).when(server).dispatchCommand(any(), anyString());

        plugin = mock(DonationStorePlugin.class, Answers.CALLS_REAL_METHODS);
        Method init = JavaPlugin.class.getDeclaredMethod("init", PluginLoader.class, Server.class,
                PluginDescriptionFile.class, File.class, File.class, ClassLoader.class);
        init.setAccessible(true);
        init.invoke(plugin, null, server, new PluginDescriptionFile("Donation-Store-Bukkit", "1.2.3", "main"),
                folder.getRoot(), null, getClass().getClassLoader());
    }

    @After
    public void everythingRanOnTheServerThread() {
        webstoreGate.countDown();
        webstore.stop(0);
        asyncThreads.shutdownNow();
        System.clearProperty(PluginConfig.ALLOW_HTTP_PROPERTY);
        assertEquals("calls from another thread", Collections.emptyList(), offThreadCalls);
    }

    @Test
    public void connectSavesTheConnectionOnceTheWebstoreHasAcceptedItTest() throws Exception {
        plugin.onEnable();
        ConsoleCommandSender console = sender(ConsoleCommandSender.class, "CONSOLE");
        webstoreGate = new CountDownLatch(1);

        ds(console, "connect", SECRET, url);
        // The command returned while the webstore has not answered yet, so the tick was not blocked
        assertFalse(readConfig().contains(SECRET));

        webstoreGate.countDown();
        tickUntil(() -> answers.stream().anyMatch(line -> line.contains("Connected to webstore Test Store")));

        YamlConfiguration saved = YamlConfiguration.loadConfiguration(new File(folder.getRoot(), "config.yml"));
        assertEquals(SECRET, saved.getString("secret_key"));
        assertEquals(url, saved.getString("webstore_api_location"));
        assertEquals(180, saved.getInt("queue_delay"));
        verify(scheduler).runTaskLaterAsynchronously(any(), any(Runnable.class), eq(20L));
    }

    @Test
    public void failedConnectKeepsTheWorkingConnectionAndHidesTheSecretTest() throws Exception {
        enableConnected();
        status = 401;

        ds(sender(ConsoleCommandSender.class, "CONSOLE"), "connect", "secrét", url);
        tickUntil(() -> !answers.isEmpty());
        ds(sender(ConsoleCommandSender.class, "CONSOLE"), "connect", "other", url);
        tickUntil(() -> answers.size() == 2);

        assertTrue(readConfig().contains("secret_key: \"" + SECRET + "\""));
        assertTrue(answers.get(0), answers.get(0).contains("contains characters which are not allowed"));
        assertTrue(answers.get(1), answers.get(1).contains("The server log has the details"));
        assertTrue(log.toString(), log.stream().anyMatch(line -> line.contains("details for the server owner")));
        assertTrue(log.toString(), log.stream().noneMatch(line -> line.contains("secrét")));
    }

    @Test
    public void playerDoesNotSeeWebstoreErrorsTest() throws Exception {
        enableConnected();
        status = 500;

        ds(player(), "balance");
        tickUntil(() -> !answers.isEmpty());

        assertEquals(1, answers.size());
        assertTrue(answers.get(0), answers.get(0).endsWith("That did not work. The server log has the details."));
        assertTrue(log.toString(), log.stream().anyMatch(line ->
                line.startsWith("'/ds balance' from Buyer failed") && line.contains("details for the server owner")));
    }

    @Test
    public void playerCannotConnectOrUseTheWebstoreWithoutPermissionTest() throws Exception {
        plugin.onEnable();
        Player player = player();
        ds(player, "balance");
        ds(player, "connect", SECRET, url);
        assertTrue(answers.get(0), answers.get(0).contains("has not yet been setup"));
        assertTrue(answers.get(1), answers.get(1).contains("only be executed from the console"));

        ds(sender(ConsoleCommandSender.class, "CONSOLE"), "connect", SECRET, url);
        tickUntil(() -> answers.stream().anyMatch(line -> line.contains("Connected to webstore")));
        requests.clear();
        answers.clear();
        doReturn(false).when(player).hasPermission("donationstore.balance");
        ds(player, "balance");
        tickUntil(() -> !answers.isEmpty());

        assertTrue(answers.get(0), answers.get(0).contains("don't have permission"));
        assertTrue(requests.toString(), requests.isEmpty());
    }

    @Test
    public void subcommandsAreSuggestedAndThePluginVersionIsShownTest() {
        plugin.onEnable();
        Player player = player();

        assertEquals(Collections.singletonList("balance"), plugin.onTabComplete(player, null, "ds", new String[]{"b"}));
        // The server suggests the names of online players for null
        assertNull(plugin.onTabComplete(player, null, "ds", new String[]{"give", ""}));
        ds(player);
        assertTrue(answers.toString(), answers.stream().anyMatch(line -> line.contains("Version 1.2.3")));
    }

    @Test
    public void nothingIsPolledBeforeThePluginIsConnectedTest() {
        plugin.onEnable();

        assertNull(poll);
        assertTrue(log.toString(), log.contains("Use /ds connect"));
        assertTrue(requests.toString(), requests.isEmpty());
    }

    @Test
    public void senderWaitsForThePreviousCommandTest() throws Exception {
        enableConnected();
        webstoreGate = new CountDownLatch(1);
        Player player = player();

        ds(player, "code");
        ds(player, "code");
        assertTrue(answers.get(0), answers.get(0).endsWith("Please wait for your previous command to finish."));

        webstoreGate.countDown();
        tickUntil(() -> answers.size() == 2);
        ds(player, "code");
        tickUntil(() -> answers.size() == 3);
        assertEquals(2, requests.stream().filter(path -> path.equals("/currency/code/generate")).count());
    }

    @Test
    public void nobodyIsAnsweredAfterDisableTest() throws Exception {
        enableConnected();
        webstoreGate = new CountDownLatch(1);
        ds(player(), "balance");
        tickUntil(() -> !requests.isEmpty());

        enabled = false;
        plugin.onDisable();
        webstoreGate.countDown();
        asyncThreads.shutdown();
        assertTrue(asyncThreads.awaitTermination(10, TimeUnit.SECONDS));
        tick();

        assertTrue(answers.toString(), answers.isEmpty());
    }

    @Test
    public void purchasedCommandsRunOnTheServerThreadBeforeTheyAreAcknowledgedTest() throws Exception {
        enableConnected();
        Player buyer = player();
        doAnswer(checked(invocation -> buyer)).when(server).getPlayer(new UUID(0, 1));
        queue = command(1, "say hi", false, new UUID(0, 9)) + "," + command(2, "say online", true, new UUID(0, 1)) + ","
                + command(3, "say offline", true, new UUID(0, 2)) + "," + command(4, "missing Buyer", false, new UUID(0, 9)) + ","
                + command(5, "broken Buyer", false, new UUID(0, 9)) + "," + command(6, "say last", false, new UUID(0, 9));

        asyncThreads.execute(poll);
        tickUntil(() -> requests.stream().anyMatch(request -> request.startsWith("/commands/execute")));

        assertEquals(Arrays.asList("say hi", "say online", "missing Buyer", "broken Buyer", "say last"), dispatched);
        assertTrue(requests.toString(), requests.contains("/commands/execute {\"commands\":[1,2,6]}"));
        assertTrue(log.toString(), log.stream().anyMatch(line -> line.contains("Purchased command 4")
                && line.contains("the server did not accept the command 'missing'")));
        // A CommandException without a cause used to throw a NullPointerException here
        assertTrue(log.toString(), log.stream().anyMatch(line -> line.contains("Purchased command 5")
                && line.endsWith("will not be run again: org.bukkit.command.CommandException")));
    }

    @Test
    public void reloadAppliesTheEditedConfigTest() throws Exception {
        enableConnected();
        writeConfig("secret_key: edited\nwebstore_api_location: " + url + "\nqueue_delay: -5\n");

        Player player = player();
        doReturn(false).when(player).hasPermission("donationstore.admin");
        ds(player, "reload");
        tickUntil(() -> answers.size() == 1);
        assertTrue(answers.get(0), answers.get(0).endsWith("You don't have permission to execute that command."));
        verify(timer, never()).cancel();

        ds(sender(ConsoleCommandSender.class, "CONSOLE"), "reload");
        tickUntil(() -> answers.size() == 2);
        assertTrue(answers.get(1), answers.get(1).endsWith("The configuration is reloaded."));
        verify(timer).cancel();

        Runnable reloadedPoll = poll;
        asyncThreads.execute(reloadedPoll);
        tickUntil(() -> poll != reloadedPoll);
        assertTrue(requests.contains("/queue"));
        verify(scheduler).runTaskLaterAsynchronously(any(), any(Runnable.class), eq(180 * 20L));
    }

    @Test
    public void onlyTheConsoleChangesTheConnectionTest() throws Exception {
        enableConnected();

        ds(player(), "reset");
        ds(sender(BlockCommandSender.class, "@"), "connect", "other", url);
        tickUntil(() -> answers.size() == 2);

        assertTrue(answers.toString(), answers.stream().allMatch(line -> line.contains("only be executed from the console")));
        assertTrue(readConfig().contains(SECRET));
        assertTrue(requests.isEmpty());
    }

    private void enableConnected() throws IOException {
        writeConfig("secret_key: " + SECRET + "\nwebstore_api_location: " + url + "\nqueue_delay: 5\n");
        plugin.onEnable();
    }

    private String readConfig() throws IOException {
        return new String(Files.readAllBytes(new File(folder.getRoot(), "config.yml").toPath()), StandardCharsets.UTF_8);
    }

    private void writeConfig(String text) throws IOException {
        Files.write(new File(folder.getRoot(), "config.yml").toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private void ds(CommandSender sender, String... args) {
        plugin.onCommand(sender, null, "ds", args);
    }

    private Player player() {
        Player player = sender(Player.class, "Buyer");
        doAnswer(checked(invocation -> new UUID(0, 1))).when(player).getUniqueId();
        return player;
    }

    private <T extends CommandSender> T sender(Class<T> type, String name) {
        T sender = onServerThreadOnly(type);
        doAnswer(checked(invocation -> name)).when(sender).getName();
        doAnswer(checked(invocation -> true)).when(sender).hasPermission(anyString());
        doAnswer(checked(invocation -> answers.add(invocation.getArgument(0)))).when(sender).sendMessage(anyString());
        return sender;
    }

    private <T> T onServerThreadOnly(Class<T> type) {
        return mock(type, checked(Answers.RETURNS_DEFAULTS));
    }

    private Answer<Object> checked(Answer<?> answer) {
        return invocation -> {
            if (Thread.currentThread() != serverThread) {
                offThreadCalls.add(invocation.getMethod() + " on " + Thread.currentThread().getName());
            }
            return answer.answer(invocation);
        };
    }

    private Object dispatch(InvocationOnMock invocation) {
        String command = invocation.getArgument(1);
        dispatched.add(command);
        if (command.startsWith("broken")) {
            throw new CommandException();
        }
        return !command.startsWith("missing");
    }

    private Object runTask(InvocationOnMock invocation) {
        if (!enabled) {
            throw new IllegalPluginAccessException("Plugin attempted to register task while disabled");
        }
        nextTick.add(invocation.getArgument(1));
        return null;
    }

    private Object callSyncMethod(InvocationOnMock invocation) {
        FutureTask<?> task = new FutureTask<>((Callable<?>) invocation.getArgument(1));
        nextTick.add(task);
        return task;
    }

    private void tick() {
        for (Runnable task = nextTick.poll(); task != null; task = nextTick.poll()) {
            task.run();
        }
    }

    private void tickUntil(BooleanSupplier done) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!done.getAsBoolean()) {
            assertTrue("timed out. Answers: " + answers + " Log: " + log, System.nanoTime() < deadline);
            tick();
            Thread.sleep(5);
        }
    }

    private String command(int id, String command, boolean requireOnline, UUID uuid) {
        return String.format("{\"id\":%d,\"command\":\"%s\",\"require_online\":%b,\"uuid\":\"%s\",\"username\":\"Buyer\"}",
                id, command, requireOnline, uuid);
    }

    private void serve(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        Scanner body = new Scanner(exchange.getRequestBody(), "UTF-8").useDelimiter("\\A");
        requests.add(path.equals("/commands/execute") ? path + " " + body.next() : path);
        try {
            webstoreGate.await();
        } catch (InterruptedException exception) {
            return;
        }

        String response;
        if (status != 200) {
            response = "{\"error\":{\"message\":\"details for the server owner\"}}";
        } else if (path.equals("/information")) {
            response = "{\"webstore\":{\"name\":\"Test Store\"},\"server\":{}}";
        } else if (path.equals("/queue")) {
            response = "{\"webstore\":{\"type\":\"ON\"},\"payments\":[{\"meta\":{},\"variables\":[],\"commands\":[" + queue + "]}]}";
        } else if (path.equals("/currency/code/generate")) {
            response = "{\"code\":\"abc\"}";
        } else {
            response = "{}";
        }
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
