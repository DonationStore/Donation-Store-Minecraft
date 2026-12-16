package net.donationstore.sponge;

import net.donationstore.testing.FakeWebstore;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;
import org.spongepowered.api.Game;
import org.spongepowered.api.Server;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.SystemSubject;
import org.spongepowered.api.command.Command;
import org.spongepowered.api.command.CommandCause;
import org.spongepowered.api.command.CommandResult;
import org.spongepowered.api.command.exception.CommandException;
import org.spongepowered.api.command.manager.CommandManager;
import org.spongepowered.api.command.manager.CommandMapping;
import org.spongepowered.api.command.parameter.ArgumentReader;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;
import org.spongepowered.api.event.lifecycle.RegisterCommandEvent;
import org.spongepowered.api.registry.BuilderProvider;
import org.spongepowered.api.registry.FactoryProvider;
import org.spongepowered.api.scheduler.ScheduledTask;
import org.spongepowered.api.scheduler.Scheduler;
import org.spongepowered.api.scheduler.Task;
import org.spongepowered.api.scheduler.TaskExecutorService;
import org.spongepowered.api.scheduler.TaskFuture;
import org.spongepowered.plugin.PluginContainer;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static net.donationstore.testing.FakeWebstore.PURCHASED_COMMAND;
import static net.donationstore.testing.FakeWebstore.SECRET_KEY;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SpongeAdapterTest {

    private static final UUID BUYER = UUID.fromString("28408e37-5b7d-4c6d-b723-b7a845418dcd");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private FakeWebstore webstore;
    private DonationStorePlugin plugin;
    private Command.Raw command;
    private Runnable poll;

    // Answers to /ds. The webstore is contacted on another thread, so they may take a moment.
    private final BlockingQueue<Runnable> serverThread = new LinkedBlockingQueue<>();
    private final ScheduledTask scheduledTask = mock(ScheduledTask.class);
    private final Game game = mock(Game.class);
    private final Server server = mock(Server.class);
    private final SystemSubject console = mock(SystemSubject.class);
    private final CommandManager commandManager = mock(CommandManager.class);
    private final Task.Builder taskBuilder = mock(Task.Builder.class, RETURNS_SELF);

    @Before
    public void setup() throws Exception {
        webstore = new FakeWebstore();

        TaskExecutorService executor = mock(TaskExecutorService.class);
        when(executor.submit(any(Runnable.class))).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return mock(TaskFuture.class);
        });
        doAnswer(invocation -> serverThread.add(invocation.getArgument(0))).when(executor).execute(any());
        Scheduler scheduler = mock(Scheduler.class);
        when(scheduler.submit(any())).thenReturn(scheduledTask);
        when(scheduler.executor(any())).thenReturn(executor);
        BuilderProvider builders = mock(BuilderProvider.class);
        when(builders.provide(Task.Builder.class)).thenReturn(taskBuilder);
        FactoryProvider factories = mock(FactoryProvider.class);
        when(factories.provide(CommandResult.Factory.class)).thenReturn(mock(CommandResult.Factory.class));
        when(game.builderProvider()).thenReturn(builders);
        when(game.factoryProvider()).thenReturn(factories);
        when(game.asyncScheduler()).thenReturn(scheduler);
        when(game.server()).thenReturn(server);
        when(game.systemSubject()).thenReturn(console);
        when(server.scheduler()).thenReturn(scheduler);
        when(server.commandManager()).thenReturn(commandManager);
        CommandResult success = mock(CommandResult.class);
        when(success.isSuccess()).thenReturn(true);
        when(commandManager.process(eq(console), anyString())).thenReturn(success);
        when(commandManager.commandMapping(anyString())).thenReturn(Optional.of(mock(CommandMapping.class)));
        when(commandManager.commandMapping("unknown-command")).thenReturn(Optional.empty());
        ReflectionTestUtils.setField(Sponge.class, "game", game);

        start();
    }

    @After
    public void cleanup() {
        plugin.onServerStop(null);
        webstore.close();
        ReflectionTestUtils.setField(Sponge.class, "game", null);
    }

    @SuppressWarnings("unchecked")
    private void start() {
        PluginContainer container = mock(PluginContainer.class, RETURNS_DEEP_STUBS);
        plugin = new DonationStorePlugin(container, folder.getRoot().toPath());

        RegisterCommandEvent<Command.Raw> event = mock(RegisterCommandEvent.class);
        plugin.onRegisterCommands(event);
        ArgumentCaptor<Command.Raw> registered = ArgumentCaptor.forClass(Command.Raw.class);
        verify(event).register(eq(container), registered.capture(), eq("ds"));
        command = registered.getValue();

        clearInvocations(taskBuilder);
        plugin.onServerStart(null);
        ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
        verify(taskBuilder).execute(task.capture());
        verify(taskBuilder).interval(180, TimeUnit.SECONDS);
        poll = task.getValue();
    }

    private void ds(String arguments) throws CommandException {
        CommandCause cause = mock(CommandCause.class);
        when(cause.first(ServerPlayer.class)).thenReturn(Optional.empty());
        when(cause.location()).thenReturn(Optional.empty());
        when(cause.hasPermission(anyString())).thenReturn(true);
        when(cause.audience()).thenReturn(console);
        ArgumentReader.Mutable reader = mock(ArgumentReader.Mutable.class);
        when(reader.remaining()).thenReturn(arguments);
        command.process(cause, reader);
    }

    private void connect() throws Exception {
        ds("connect " + SECRET_KEY + " " + webstore.url());
        serverThread.poll(10, TimeUnit.SECONDS).run();
    }

    @Test
    public void nothingIsSentBeforeThePluginIsConnectedTest() throws Exception {
        ds("balance");
        poll.run();

        assertTrue(webstore.requests.isEmpty());
    }

    @Test
    public void connectionIsSavedAndUsedAfterRestartTest() throws Exception {
        connect();

        start();
        poll.run();

        // Command 2 waits for its player, and command 3 does not exist
        verify(commandManager).process(console, PURCHASED_COMMAND);
        assertEquals(List.of("GET information", "GET queue", "POST commands/execute {\"commands\":[1]}"), webstore.requests);
    }

    @Test
    public void nothingRunsOnceTheServerIsStoppingTest() throws Exception {
        connect();
        plugin.onServerStop(null);

        poll.run();

        verify(scheduledTask).cancel();
        verify(commandManager, never()).process(any(), anyString());
        assertEquals(List.of("GET information", "GET queue"), webstore.requests);
    }

    @Test
    public void commandForOnlinePlayerRunsOnceThePlayerIsOnlineTest() throws Exception {
        connect();
        when(server.player(BUYER)).thenReturn(Optional.of(mock(ServerPlayer.class)));

        poll.run();

        verify(commandManager).process(console, "online-only Buyer");
        assertTrue(webstore.requests.contains("POST commands/execute {\"commands\":[1,2]}"));
    }

    @Test
    public void commandThatFailsIsNotRunAgainOrAcknowledgedTest() throws Exception {
        connect();
        when(commandManager.process(console, PURCHASED_COMMAND)).thenThrow(mock(CommandException.class));

        poll.run();
        poll.run();

        verify(commandManager).process(console, PURCHASED_COMMAND);
        assertEquals(List.of("GET information", "GET queue", "GET queue"), webstore.requests);
    }

    @Test
    public void commandThatReportsAFailureIsNotRunAgainOrAcknowledgedTest() throws Exception {
        connect();
        when(commandManager.process(console, PURCHASED_COMMAND)).thenReturn(mock(CommandResult.class));

        poll.run();
        poll.run();

        verify(commandManager).process(console, PURCHASED_COMMAND);
        assertEquals(List.of("GET information", "GET queue", "GET queue"), webstore.requests);
    }

    @Test
    public void serverThatFailsToStartCanStopThePluginTest() {
        DonationStorePlugin neverStarted = new DonationStorePlugin(mock(PluginContainer.class, RETURNS_DEEP_STUBS), folder.getRoot().toPath());

        neverStarted.onServerStop(null);

        verify(scheduledTask, never()).cancel();
    }
}
