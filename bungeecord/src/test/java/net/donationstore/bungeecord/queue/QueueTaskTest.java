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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.BDDMockito.given;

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

    private Command command;

    @Before
    public void setup() {
        command = new Command();
        command.id = "12";
        command.command = "alert hi";
        command.username = "Buyer";
        command.uuid = BUYER.toString();
    }

    private PurchasedCommand purchased(boolean offlineMode) throws RejectedCommandException {
        return PurchasedCommand.from(offlineMode ? WebstoreMode.OFFLINE : WebstoreMode.ONLINE, new PaymentsResponse(), command);
    }

    private boolean isOnline(boolean offlineMode) throws RejectedCommandException {
        return QueueTask.isOnline(proxy, purchased(offlineMode), offlineMode);
    }

    @Test
    public void resultOfTheProxyIsReportedTest() throws RejectedCommandException {
        given(proxy.getPluginManager()).willReturn(pluginManager);
        given(proxy.getConsole()).willReturn(console);
        given(pluginManager.dispatchCommand(console, "alert hi")).willReturn(true, false);

        assertTrue(QueueTask.dispatch(proxy, purchased(false)));
        assertFalse(QueueTask.dispatch(proxy, purchased(false)));
    }

    @Test
    public void playerIsFoundByUuidOrByNameInOfflineModeTest() throws RejectedCommandException {
        command.requireOnline = true;
        assertFalse(isOnline(false));

        given(proxy.getPlayer(BUYER)).willReturn(player);
        assertTrue(isOnline(false));
        assertFalse(isOnline(true));

        given(proxy.getPlayer("Buyer")).willReturn(player);
        assertTrue(isOnline(true));
    }
}
