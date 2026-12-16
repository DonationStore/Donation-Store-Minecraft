package net.donationstore.velocity.queue;

import com.sun.net.httpserver.HttpServer;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import com.velocitypowered.api.scheduler.Scheduler;
import net.donationstore.commands.CommandService;
import net.donationstore.http.HttpService;
import net.donationstore.http.WebstoreConnection;
import net.donationstore.velocity.config.FileConfiguration;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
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
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class QueueTaskTest {

    private static final UUID BUYER = UUID.fromString("28408e37-5b7d-4c6d-b723-b7a845418dcd");

    private final ProxyServer server = mock(ProxyServer.class, RETURNS_DEEP_STUBS);
    private final ScheduledTask scheduledTask = mock(ScheduledTask.class);
    private final FileConfiguration configuration = mock(FileConfiguration.class);
    private final CommandService.Platform platform = mock(CommandService.Platform.class);
    private final List<String> requests = new CopyOnWriteArrayList<>();

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private QueueTask queueTask;
    private HttpServer webstore;
    private String webstoreType = "ON";
    private boolean requireOnline;
    private Runnable poll;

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

        when(configuration.getInt("queue-delay")).thenReturn(180);
        when(platform.getConnection()).thenReturn(
                WebstoreConnection.of("secret", "http://127.0.0.1:" + webstore.getAddress().getPort()));

        Scheduler.TaskBuilder taskBuilder = mock(Scheduler.TaskBuilder.class, RETURNS_SELF);
        ArgumentCaptor<Runnable> runnable = ArgumentCaptor.forClass(Runnable.class);
        when(server.getScheduler().buildTask(any(), runnable.capture())).thenReturn(taskBuilder);
        doReturn(scheduledTask).when(taskBuilder).schedule();
        queueTask = new QueueTask(server, mock(Logger.class), folder.getRoot().toPath(), new HttpService());
        queueTask.start(configuration, platform, this);
        poll = runnable.getValue();

        when(server.getPlayer(any(UUID.class))).thenReturn(Optional.empty());
        when(server.getPlayer(anyString())).thenReturn(Optional.empty());
        commandCompletesWith(CompletableFuture.completedFuture(true));
    }

    @After
    public void stopWebstore() {
        webstore.stop(0);
    }

    @Test
    public void executedCommandIsAcknowledgedTest() {
        poll.run();

        assertAcknowledged(true);
    }

    @Test
    public void unknownCommandIsNotAcknowledgedTest() {
        commandCompletesWith(CompletableFuture.completedFuture(false));

        poll.run();

        assertAcknowledged(false);
    }

    @Test
    public void commandRejectedByAStoppingProxyIsNotAcknowledgedTest() {
        commandCompletesWith(CompletableFuture.failedFuture(new RejectedExecutionException()));

        poll.run();

        assertAcknowledged(false);
    }

    @Test
    public void commandWhichStartedAndFailedIsNotRunAgainTest() {
        commandCompletesWith(CompletableFuture.failedFuture(new IllegalStateException()));

        poll.run();
        poll.run();

        verify(server.getCommandManager()).executeAsync(any(), anyString());
        assertAcknowledged(false);
    }

    @Test
    public void commandForAnOfflinePlayerWaitsTest() {
        requireOnline = true;

        poll.run();

        verify(server.getCommandManager(), never()).executeAsync(any(), anyString());
        assertAcknowledged(false);
    }

    @Test
    public void playerIsFoundByUuidTest() {
        requireOnline = true;
        when(server.getPlayer(BUYER)).thenReturn(Optional.of(mock(Player.class)));

        poll.run();

        assertAcknowledged(true);
    }

    @Test
    public void playerIsFoundByNameInOfflineModeTest() {
        requireOnline = true;
        webstoreType = "OFF";
        when(server.getPlayer("Buyer")).thenReturn(Optional.of(mock(Player.class)));

        poll.run();

        assertAcknowledged(true);
    }

    @Test
    public void queueIsNotPolledBeforeThePluginIsConnectedTest() {
        when(platform.getConnection()).thenReturn(null);

        poll.run();

        assertEquals(Collections.emptyList(), requests);
    }

    @Test(timeout = 9000)
    public void stopWaitsForTheAcknowledgementOfARunningPollTest() throws Exception {
        CompletableFuture<Boolean> dispatch = new CompletableFuture<>();
        commandCompletesWith(dispatch);
        // Velocity interrupts the poll when its task is cancelled
        Thread pollThread = new Thread(poll);
        doAnswer(invocation -> {
            pollThread.interrupt();
            return null;
        }).when(scheduledTask).cancel();

        pollThread.start();
        verify(server.getCommandManager(), timeout(5000)).executeAsync(any(), anyString());
        Thread stopThread = new Thread(queueTask::stop);
        stopThread.start();
        stopThread.join(300);
        verify(scheduledTask, never()).cancel();

        dispatch.complete(true);
        stopThread.join();
        pollThread.join();

        verify(scheduledTask).cancel();
        assertAcknowledged(true);
    }

    @Test
    public void noPollStartsAfterStopTest() throws InterruptedException {
        queueTask.stop();

        Thread pollThread = new Thread(poll);
        pollThread.start();
        pollThread.join();

        assertEquals(Collections.emptyList(), requests);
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
