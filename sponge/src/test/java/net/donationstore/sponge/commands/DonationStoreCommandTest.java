package net.donationstore.sponge.commands;

import com.sun.net.httpserver.HttpServer;
import net.donationstore.commands.CommandService;
import net.donationstore.commands.QueueRunner;
import net.donationstore.config.ConfigFile;
import net.donationstore.config.PluginConfig;
import net.donationstore.service.PollingService;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;
import org.spongepowered.api.command.CommandCause;
import org.spongepowered.api.command.CommandResult;
import org.spongepowered.api.command.parameter.ArgumentReader;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;
import org.spongepowered.api.world.server.ServerLocation;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class DonationStoreCommandTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final BlockingQueue<Runnable> serverTasks = new LinkedBlockingQueue<>();
    private final AtomicInteger requests = new AtomicInteger();

    private HttpServer webstore;
    private String url;
    private MockedStatic<CommandResult> commandResult;
    private PollingService pollingService;
    private CommandService commandService;
    private DonationStoreCommand command;

    @Before
    public void setup() throws Exception {
        webstore = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        webstore.createContext("/", exchange -> {
            requests.incrementAndGet();
            boolean valid = !"wrong".equals(exchange.getRequestHeaders().getFirst("Secret-Key"));
            byte[] body = (valid ? "{\"webstore\":{\"name\":\"Test\"},\"server\":{},\"balances\":{\"coins\":5}}" : "{\"error\":{\"message\":\"Invalid\"}}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(valid ? 200 : 401, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        webstore.start();
        url = "http://" + webstore.getAddress().getAddress().getHostAddress() + ":" + webstore.getAddress().getPort();

        // The real one needs a running server
        commandResult = mockStatic(CommandResult.class);
        System.setProperty(PluginConfig.ALLOW_HTTP_PROPERTY, "true");
        ConfigFile configFile = new ConfigFile(folder.getRoot().toPath().resolve("config.conf"), ConfigFile.Format.HOCON,
                text -> Map.of("config-version", 1), log -> { });
        pollingService = new PollingService(configFile, (task, delay) -> () -> { }, log -> mock(QueueRunner.class), (level, message) -> { });
        commandService = pollingService.createCommandService(serverTasks::add);
        command = new DonationStoreCommand(commandService, "1.0");
    }

    @After
    public void teardown() {
        commandService.close();
        commandResult.close();
        webstore.stop(0);
        System.clearProperty(PluginConfig.ALLOW_HTTP_PROPERTY);
    }

    @Test
    public void connectIsRefusedForCommandBlocksTest() {
        CommandCause commandBlock = console();
        when(commandBlock.location()).thenReturn(Optional.of(mock(ServerLocation.class)));

        run(commandBlock, "connect key " + url);

        assertEquals(0, requests.get());
        assertFalse(pollingService.getConfig().isConnected());
    }

    @Test
    public void consoleCanReplaceTheConnectionTest() throws Exception {
        run(console(), "connect first " + url);
        runServerTask();
        run(console(), "connect wrong " + url);
        runServerTask();
        assertEquals("first", pollingService.getConfig().getSecretKey());

        run(console(), "connect second " + url);
        runServerTask();
        assertEquals("second", pollingService.getConfig().getSecretKey());
    }

    @Test
    public void webstoreIsContactedOffTheServerThreadTest() throws Exception {
        connect();
        ServerPlayer player = mock(ServerPlayer.class);

        run(playerCause(player, true), "balance");
        verify(player, never()).sendMessage(any(Component.class));

        runServerTask();
        assertEquals(1, requests.get());
        verify(player).sendMessage(argThat((Component message) -> message.toString().contains("coins: 5")));
    }

    @Test
    public void playerWithoutPermissionDoesNotReachTheWebstoreTest() throws Exception {
        connect();
        ServerPlayer player = mock(ServerPlayer.class);

        run(playerCause(player, false), "balance");

        assertEquals(0, requests.get());
        verify(player).sendMessage(any(Component.class));
    }

    private void connect() throws InterruptedException {
        run(console(), "connect first " + url);
        runServerTask();
        requests.set(0);
    }

    private CommandCause console() {
        CommandCause cause = mock(CommandCause.class);
        when(cause.first(ServerPlayer.class)).thenReturn(Optional.empty());
        when(cause.location()).thenReturn(Optional.empty());
        when(cause.audience()).thenReturn(mock(Audience.class));
        when(cause.hasPermission(anyString())).thenReturn(true);
        return cause;
    }

    private CommandCause playerCause(ServerPlayer player, boolean permitted) {
        when(player.uniqueId()).thenReturn(UUID.randomUUID());
        CommandCause cause = mock(CommandCause.class);
        when(cause.first(ServerPlayer.class)).thenReturn(Optional.of(player));
        when(cause.hasPermission("donationstore.balance")).thenReturn(permitted);
        return cause;
    }

    private void run(CommandCause cause, String arguments) {
        ArgumentReader.Mutable reader = mock(ArgumentReader.Mutable.class);
        when(reader.remaining()).thenReturn(arguments);
        command.process(cause, reader);
    }

    private void runServerTask() throws InterruptedException {
        Runnable task = serverTasks.poll(10, TimeUnit.SECONDS);
        assertNotNull("no answer from the webstore", task);
        task.run();
    }
}
