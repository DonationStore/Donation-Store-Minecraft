package net.donationstore.bungeecord.queue;

import net.donationstore.enums.WebstoreMode;
import net.donationstore.exception.RejectedCommandException;
import net.donationstore.models.Command;
import net.donationstore.models.PurchasedCommand;
import net.donationstore.models.response.PaymentsResponse;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.PluginManager;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class QueueTaskTest {

    private static final UUID BUYER = UUID.fromString("28408e37-5b7d-4c6d-b723-b7a845418dcd");

    @Rule
    public MockitoRule rule = MockitoJUnit.rule();

    @Mock
    private ProxyServer proxy;
    @Mock
    private PluginManager pluginManager;
    @Mock
    private CommandSender console;
    @Mock
    private ProxiedPlayer player;
    @Mock
    private Logger logger;

    private Command command;

    @Before
    public void setup() {
        given(proxy.getPluginManager()).willReturn(pluginManager);
        given(proxy.getConsole()).willReturn(console);

        command = new Command();
        command.id = 12;
        command.command = "alert hi";
        command.username = "Buyer";
        command.uuid = BUYER.toString();
    }

    private boolean execute(boolean offlineMode) throws RejectedCommandException {
        PurchasedCommand purchasedCommand = PurchasedCommand.from(
                offlineMode ? WebstoreMode.OFFLINE : WebstoreMode.ONLINE, new PaymentsResponse(), command);
        return QueueTask.execute(proxy, logger, purchasedCommand, offlineMode);
    }

    @Test
    public void handledCommandIsReportedAsRunTest() throws RejectedCommandException {
        given(pluginManager.dispatchCommand(console, "alert hi")).willReturn(true);

        assertTrue(execute(false));
    }

    @Test
    public void unknownCommandIsTriedAgainTest() throws RejectedCommandException {
        given(pluginManager.dispatchCommand(console, "alert hi")).willReturn(false);

        assertFalse(execute(false));
        verify(logger).warning("Purchased command 12 'alert hi' does not exist on this server. It will be tried again.");
    }

    @Test
    public void errorInsideTheCommandDoesNotStopTheQueueTest() throws RejectedCommandException {
        given(pluginManager.dispatchCommand(console, "alert hi")).willThrow(new NoClassDefFoundError("missing"));

        assertTrue(execute(false));
    }

    @Test
    public void commandForAPlayerWaitsUntilTheyAreOnlineTest() throws RejectedCommandException {
        command.requireOnline = true;

        assertFalse(execute(false));
        assertFalse(execute(true));
        verify(pluginManager, never()).dispatchCommand(any(), anyString());
    }

    @Test
    public void playerIsFoundByUuidOrByNameInOfflineModeTest() throws RejectedCommandException {
        command.requireOnline = true;
        given(pluginManager.dispatchCommand(console, "alert hi")).willReturn(true);

        given(proxy.getPlayer(BUYER)).willReturn(player);
        assertTrue(execute(false));
        assertFalse(execute(true));

        given(proxy.getPlayer("Buyer")).willReturn(player);
        assertTrue(execute(true));
    }
}
