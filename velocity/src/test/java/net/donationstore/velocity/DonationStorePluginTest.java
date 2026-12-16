package net.donationstore.velocity;

import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import com.velocitypowered.api.scheduler.Scheduler;
import net.donationstore.velocity.commands.DonationStoreCommand;
import net.donationstore.velocity.config.FileConfiguration;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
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
    public void startRegistersTheCommandAndTheQueueTest() {
        CommandMeta meta = mock(CommandMeta.class);
        when(server.getCommandManager().metaBuilder("ds").plugin(plugin).build()).thenReturn(meta);

        plugin.onProxyInitialization(null);

        verify(server.getCommandManager()).register(eq(meta), any(DonationStoreCommand.class));
        verify(taskBuilder).repeat(180, TimeUnit.SECONDS);
        assertEquals(180, new FileConfiguration(folder.getRoot().toPath()).getInt("queue-delay"));
    }

    @Test
    public void shutdownCancelsTheQueueTest() {
        plugin.onProxyInitialization(null);
        plugin.onProxyShutdown(null);

        verify(task).cancel();
    }

    @Test
    public void shutdownAfterAFailedStartTest() {
        plugin.onProxyShutdown(null);
    }
}
