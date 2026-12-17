package net.donationstore.velocity.queue;

import com.sun.net.httpserver.HttpServer;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.http.HttpService;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class QueueTaskTest {

    private interface Poll {
        void run() throws Exception;
    }

    private static final UUID BUYER = UUID.fromString("28408e37-5b7d-4c6d-b723-b7a845418dcd");

    private final ProxyServer server = mock(ProxyServer.class, RETURNS_DEEP_STUBS);
    private final List<String> requests = new CopyOnWriteArrayList<>();

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private HttpServer webstore;
    private String webstoreType = "ON";
    private boolean requireOnline;
    private Poll poll;

    @Before
    public void setup() throws IOException {
        webstore = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        webstore.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestURI().getPath() + body);
            byte[] response = (exchange.getRequestURI().getPath().equals("/queue") ? queue() : "{}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        webstore.start();

        QueueRunner queueRunner = new QueueTask(this, server, folder.getRoot().toPath()).createRunner((level, message) -> { });
        CommandManager commandManager = new CommandManager("secret", "http://127.0.0.1:" + webstore.getAddress().getPort(), new HttpService());
        poll = () -> queueRunner.run(commandManager);

        when(server.getPlayer(any(UUID.class))).thenReturn(Optional.empty());
        when(server.getPlayer(anyString())).thenReturn(Optional.empty());
        commandCompletesWith(CompletableFuture.completedFuture(true));
    }

    @After
    public void stopWebstore() {
        webstore.stop(0);
    }

    @Test
    public void executedCommandIsAcknowledgedTest() throws Exception {
        poll.run();

        assertAcknowledged(true);
    }

    @Test
    public void unknownCommandIsNotAcknowledgedTest() throws Exception {
        commandCompletesWith(CompletableFuture.completedFuture(false));

        poll.run();

        assertAcknowledged(false);
    }

    @Test
    public void commandRejectedByAStoppingProxyIsNotAcknowledgedTest() throws Exception {
        commandCompletesWith(CompletableFuture.failedFuture(new RejectedExecutionException()));

        poll.run();

        assertAcknowledged(false);
    }

    @Test
    public void commandWhichStartedAndFailedIsNotRunAgainTest() throws Exception {
        commandCompletesWith(CompletableFuture.failedFuture(new IllegalStateException()));

        poll.run();
        poll.run();

        verify(server.getCommandManager()).executeAsync(any(), anyString());
        assertAcknowledged(false);
    }

    @Test
    public void commandForAnOfflinePlayerWaitsTest() throws Exception {
        requireOnline = true;

        poll.run();

        verify(server.getCommandManager(), never()).executeAsync(any(), anyString());
        assertAcknowledged(false);
    }

    @Test
    public void playerIsFoundByUuidTest() throws Exception {
        requireOnline = true;
        when(server.getPlayer(BUYER)).thenReturn(Optional.of(mock(Player.class)));

        poll.run();

        assertAcknowledged(true);
    }

    @Test
    public void playerIsFoundByNameInOfflineModeTest() throws Exception {
        requireOnline = true;
        webstoreType = "OFF";
        when(server.getPlayer("Buyer")).thenReturn(Optional.of(mock(Player.class)));

        poll.run();

        assertAcknowledged(true);
    }

    private void commandCompletesWith(CompletableFuture<Boolean> result) {
        when(server.getCommandManager().executeAsync(any(), anyString())).thenReturn(result);
    }

    private void assertAcknowledged(boolean acknowledged) {
        assertFalse(requests.isEmpty());
        assertEquals(acknowledged, requests.stream().anyMatch(request -> request.startsWith("/commands/execute") && request.contains("[7]")));
    }

    private String queue() {
        return "{\"webstore\":{\"type\":\"" + webstoreType + "\"},\"payments\":[{\"meta\":{\"transaction_id\":\"tx\"},\"variables\":[],"
                + "\"commands\":[{\"id\":7,\"command\":\"give {username}\",\"uuid\":\"" + BUYER + "\",\"username\":\"Buyer\","
                + "\"require_online\":" + requireOnline + ",\"server\":\"s\",\"amount\":\"1\","
                + "\"package\":{\"id\":1,\"price\":\"1.00\",\"name\":\"Rank\"}}]}]}";
    }
}
