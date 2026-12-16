package net.donationstore.velocity;

import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.donationstore.testing.FakeWebstore;
import net.kyori.adventure.text.Component;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.hocon.HoconConfigurationLoader;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static net.donationstore.testing.FakeWebstore.SECRET_KEY;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class VelocityCommandTest {

    private static final UUID BUYER = UUID.fromString("28408e37-5b7d-4c6d-b723-b7a845418dcd");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private FakeWebstore webstore;
    private DonationStorePlugin plugin;
    private SimpleCommand command;

    private final ConsoleCommandSource console = mock(ConsoleCommandSource.class);
    private final Player player = mock(Player.class);

    @Before
    public void setup() throws Exception {
        webstore = new FakeWebstore();
        ProxyServer server = mock(ProxyServer.class, RETURNS_DEEP_STUBS);
        PluginDescription description = mock(PluginDescription.class);
        when(description.getVersion()).thenReturn(Optional.of("test"));
        plugin = new DonationStorePlugin(server, mock(Logger.class), description, folder.getRoot().toPath());
        plugin.onProxyInitialization(null);
        ArgumentCaptor<SimpleCommand> registered = ArgumentCaptor.forClass(SimpleCommand.class);
        verify(server.getCommandManager()).register(any(CommandMeta.class), registered.capture());
        command = registered.getValue();
        when(player.getUniqueId()).thenReturn(BUYER);
        when(console.hasPermission(anyString())).thenReturn(true);
    }

    @After
    public void cleanup() {
        plugin.onProxyShutdown(null);
        webstore.close();
    }

    private void ds(CommandSource source, String... args) {
        SimpleCommand.Invocation invocation = mock(SimpleCommand.Invocation.class);
        when(invocation.source()).thenReturn(source);
        when(invocation.arguments()).thenReturn(args);
        command.execute(invocation);
    }

    private String saved(String node) throws ConfigurateException {
        return HoconConfigurationLoader.builder().path(folder.getRoot().toPath().resolve("config.conf")).build().load().node(node).getString();
    }

    /** The webstore is contacted on another thread, so the answer may take a moment. */
    private static void assertTold(CommandSource source, String text) {
        verify(source, timeout(10000).atLeastOnce()).sendMessage(argThat((Component message) -> message.toString().contains(text)));
    }

    private void connect() {
        ds(console, "connect", SECRET_KEY, webstore.url());
        assertTold(console, "Connected to webstore Example Store");
    }

    @Test
    public void nothingIsSentBeforeThePluginIsConnectedTest() {
        ds(console, "balance");

        assertTrue(webstore.requests.isEmpty());
    }

    @Test
    public void playerCannotConnectTest() throws Exception {
        ds(player, "connect", SECRET_KEY, webstore.url());

        assertTrue(webstore.requests.isEmpty());
        assertEquals("", saved("secret-key"));
        assertTold(player, "only be executed from the console");
    }

    @Test
    public void connectionIsSavedTest() throws Exception {
        connect();

        assertEquals(List.of("GET information"), webstore.requests);
        assertEquals(SECRET_KEY, saved("secret-key"));
        assertEquals(webstore.url(), saved("webstore-api-location"));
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
        assertEquals(List.of("POST currency/balances {\"uuid\":\"" + BUYER + "\"}"), webstore.requests);
    }
}
