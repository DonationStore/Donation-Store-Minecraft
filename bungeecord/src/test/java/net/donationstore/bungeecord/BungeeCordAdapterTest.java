package net.donationstore.bungeecord;

import net.donationstore.testing.FakeWebstore;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.PluginDescription;
import net.md_5.bungee.api.plugin.PluginManager;
import net.md_5.bungee.api.scheduler.ScheduledTask;
import net.md_5.bungee.api.scheduler.TaskScheduler;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static net.donationstore.testing.FakeWebstore.PURCHASED_COMMAND;
import static net.donationstore.testing.FakeWebstore.SECRET_KEY;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BungeeCordAdapterTest {

    private static final UUID BUYER = UUID.fromString("28408e37-5b7d-4c6d-b723-b7a845418dcd");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private FakeWebstore webstore;
    private MockedStatic<ProxyServer> proxyServer;
    private DonationStorePlugin plugin;
    private Command command;
    // The last poll which was scheduled. Connecting schedules one on another thread.
    private volatile Runnable poll;

    private final ProxyServer proxy = mock(ProxyServer.class);
    private final PluginManager pluginManager = mock(PluginManager.class);
    private final TaskScheduler scheduler = mock(TaskScheduler.class);
    private final CommandSender console = mock(CommandSender.class);
    private final ProxiedPlayer player = mock(ProxiedPlayer.class);

    @Before
    public void setup() throws Exception {
        webstore = new FakeWebstore();

        when(proxy.getPluginManager()).thenReturn(pluginManager);
        when(proxy.getScheduler()).thenReturn(scheduler);
        when(proxy.getConsole()).thenReturn(console);
        when(pluginManager.dispatchCommand(console, PURCHASED_COMMAND)).thenReturn(true);
        when(player.getUniqueId()).thenReturn(BUYER);
        when(console.hasPermission(anyString())).thenReturn(true);
        when(scheduler.schedule(any(), any(Runnable.class), anyLong(), eq(TimeUnit.SECONDS))).thenAnswer(invocation -> {
            poll = invocation.getArgument(1);
            return mock(ScheduledTask.class);
        });
        proxyServer = mockStatic(ProxyServer.class);
        proxyServer.when(ProxyServer::getInstance).thenReturn(proxy);

        enable();
    }

    @After
    public void cleanup() {
        plugin.onDisable();
        proxyServer.close();
        webstore.close();
    }

    private void enable() {
        // A Plugin can only be constructed by the class loader of a real proxy
        plugin = mock(DonationStorePlugin.class, CALLS_REAL_METHODS);
        doReturn(proxy).when(plugin).getProxy();
        doReturn(folder.getRoot()).when(plugin).getDataFolder();
        doReturn(Logger.getLogger("test")).when(plugin).getLogger();
        doReturn(new PluginDescription()).when(plugin).getDescription();
        plugin.onEnable();

        ArgumentCaptor<Command> registered = ArgumentCaptor.forClass(Command.class);
        verify(pluginManager).registerCommand(eq(plugin), registered.capture());
        command = registered.getValue();
    }

    private void ds(CommandSender sender, String... args) {
        command.execute(sender, args);
    }

    private Configuration savedConfig() throws IOException {
        return ConfigurationProvider.getProvider(YamlConfiguration.class).load(new File(folder.getRoot(), "config.yml"));
    }

    /** The webstore is contacted on another thread, so the answer may take a moment. */
    private static void assertTold(CommandSender sender, String text) {
        verify(sender, timeout(10000).atLeastOnce()).sendMessage(argThat((BaseComponent message) -> message.toPlainText().contains(text)));
    }

    private void connect() {
        ds(console, "connect", SECRET_KEY, webstore.url());
        assertTold(console, "Connected to webstore Example Store");
    }

    @Test
    public void nothingIsSentBeforeThePluginIsConnectedTest() {
        ds(console, "balance");

        assertNull(poll);
        assertTrue(webstore.requests.isEmpty());
    }

    @Test
    public void playerCannotConnectTest() throws Exception {
        ds(player, "connect", SECRET_KEY, webstore.url());

        assertTrue(webstore.requests.isEmpty());
        assertEquals("", savedConfig().getString("secret_key"));
        assertTold(player, "only be executed from the console");
    }

    @Test
    public void connectionIsSavedAndUsedAfterRestartTest() throws Exception {
        connect();
        assertEquals(SECRET_KEY, savedConfig().getString("secret_key"));
        assertEquals(webstore.url(), savedConfig().getString("webstore_api_location"));
        assertEquals(180, savedConfig().getInt("queue_delay"));

        enable();
        poll.run();

        // Command 2 waits for its player, and command 3 does not exist
        assertEquals(Arrays.asList("GET information", "GET queue", "POST commands/execute {\"commands\":[1]}"), webstore.requests);
    }

    @Test
    public void playerNeedsThePermissionTest() {
        connect();
        webstore.requests.clear();

        ds(player, "balance");
        assertTrue(webstore.requests.isEmpty());
        assertTold(player, "don't have permission");

        when(player.hasPermission("donationstore.balance")).thenReturn(true);
        ds(player, "balance");
        assertTold(player, "EUR: 1.00");
        assertEquals(Collections.singletonList("POST currency/balances {\"uuid\":\"" + BUYER + "\"}"), webstore.requests);
    }
}
