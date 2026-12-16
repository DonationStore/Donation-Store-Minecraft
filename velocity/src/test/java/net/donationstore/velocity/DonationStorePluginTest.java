package net.donationstore.velocity;

import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import com.velocitypowered.api.scheduler.Scheduler;
import net.donationstore.velocity.commands.DonationStoreCommand;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class DonationStorePluginTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final ProxyServer server = mock(ProxyServer.class, RETURNS_DEEP_STUBS);
    private final Scheduler.TaskBuilder taskBuilder = mock(Scheduler.TaskBuilder.class, RETURNS_SELF);
    private final ScheduledTask task = mock(ScheduledTask.class);
    private DonationStorePlugin plugin;

    @Before
    public void setup() {
        PluginDescription description = mock(PluginDescription.class);
        when(description.getVersion()).thenReturn(Optional.of("1.2.3"));
        when(server.getScheduler().buildTask(any(), any(Runnable.class))).thenReturn(taskBuilder);
        doReturn(task).when(taskBuilder).schedule();

        plugin = new DonationStorePlugin(server, mock(Logger.class), description, folder.getRoot().toPath());
    }

    @Test
    public void startRegistersTheCommandAndTheQueueTest() throws IOException {
        // Written by plugin version 2.2
        Path config = folder.getRoot().toPath().resolve("config.conf");
        Files.write(config, "queue-delay=60\nsecret-key=secret\nwebstore-api-location=\"https://example.com/api\"\n".getBytes(StandardCharsets.UTF_8));
        CommandMeta meta = mock(CommandMeta.class);
        when(server.getCommandManager().metaBuilder("ds").plugin(plugin).build()).thenReturn(meta);

        plugin.onProxyInitialization(null);

        verify(server.getCommandManager()).register(eq(meta), any(DonationStoreCommand.class));
        verify(taskBuilder).delay(20, TimeUnit.SECONDS);
        verify(taskBuilder).schedule();
        String converted = new String(Files.readAllBytes(config), StandardCharsets.UTF_8);
        assertTrue(converted, converted.contains("queue-delay=60\n"));
        assertTrue(converted, converted.contains("secret-key=\"secret\"\nwebstore-api-location=\"https://example.com/api\"\n"));
    }

    @Test
    public void shutdownCancelsTheQueueTest() throws IOException {
        startRegistersTheCommandAndTheQueueTest();
        plugin.onProxyShutdown(null);

        verify(task).cancel();
    }

    @Test
    public void shutdownAfterAFailedStartTest() {
        plugin.onProxyShutdown(null);
    }
}
