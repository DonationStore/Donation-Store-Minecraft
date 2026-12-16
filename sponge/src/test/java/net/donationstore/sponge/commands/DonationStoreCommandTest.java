package net.donationstore.sponge.commands;

import com.sun.net.httpserver.HttpServer;
import net.donationstore.sponge.config.FileConfiguration;
import net.donationstore.sponge.config.FileConfiguration.Connection;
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
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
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

    private final Queue<Runnable> asyncTasks = new ArrayDeque<>();
    private final Queue<Runnable> serverTasks = new ArrayDeque<>();
    private final AtomicInteger requests = new AtomicInteger();

    private HttpServer webstore;
    private String url;
    private MockedStatic<CommandResult> commandResult;
    private FileConfiguration configuration;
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
        configuration = new FileConfiguration(folder.getRoot().toPath());
        command = new DonationStoreCommand(configuration, "1.0", asyncTasks::add, serverTasks::add);
    }

    @After
    public void teardown() {
        commandResult.close();
        webstore.stop(0);
    }

    @Test
    public void connectIsRefusedForCommandBlocksTest() {
        CommandCause commandBlock = console();
        when(commandBlock.location()).thenReturn(Optional.of(mock(ServerLocation.class)));

        run(commandBlock, "connect key " + url);

        assertTrue(asyncTasks.isEmpty());
        assertEquals(Optional.empty(), configuration.getConnection());
    }

    @Test
    public void consoleCanReplaceTheConnectionTest() {
        run(console(), "connect first " + url);
        runAll(asyncTasks);
        runAll(serverTasks);
        run(console(), "connect wrong " + url);
        runAll(asyncTasks);
        runAll(serverTasks);
        assertEquals(Optional.of(new Connection("first", url)), saved());

        run(console(), "connect second " + url);
        runAll(asyncTasks);
        assertEquals(Optional.of(new Connection("second", url)), saved());
        assertEquals(configuration.getConnection(), saved());
    }

    @Test
    public void webstoreIsContactedOffTheServerThreadTest() {
        configuration.saveConnection("first", url);
        ServerPlayer player = mock(ServerPlayer.class);

        run(playerCause(player, true), "balance");
        assertEquals(0, requests.get());

        runAll(asyncTasks);
        assertEquals(1, requests.get());
        verify(player, never()).sendMessage(any(Component.class));

        runAll(serverTasks);
        verify(player).sendMessage(argThat((Component message) -> message.toString().contains("coins: 5")));
    }

    @Test
    public void playerWithoutPermissionDoesNotReachTheWebstoreTest() {
        configuration.saveConnection("first", url);
        ServerPlayer player = mock(ServerPlayer.class);

        run(playerCause(player, false), "balance");

        assertTrue(asyncTasks.isEmpty());
        verify(player).sendMessage(any(Component.class));
    }

    @Test
    public void senderHasToWaitForThePreviousCommandTest() {
        configuration.saveConnection("first", url);
        ServerPlayer player = mock(ServerPlayer.class);
        CommandCause cause = playerCause(player, true);

        run(cause, "balance");
        run(cause, "balance");
        assertEquals(1, asyncTasks.size());

        runAll(asyncTasks);
        runAll(serverTasks);
        run(cause, "balance");
        assertEquals(1, asyncTasks.size());
    }

    private Optional<Connection> saved() {
        return new FileConfiguration(folder.getRoot().toPath()).getConnection();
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

    private static void runAll(Queue<Runnable> tasks) {
        while (!tasks.isEmpty()) {
            tasks.remove().run();
        }
    }
}
