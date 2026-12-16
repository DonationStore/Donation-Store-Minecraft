package net.donationstore.velocity.queue;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.Command;
import net.donationstore.velocity.DonationStorePlugin;
import net.donationstore.velocity.config.FileConfiguration;
import net.donationstore.velocity.logging.Log;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

public class QueueTask {

    public void run(FileConfiguration configuration, DonationStorePlugin plugin) {
        ProxyServer server = plugin.getServer();
        // A proxy has no main thread
        QueueRunner queueRunner = new QueueRunner(Runnable::run,
                (command, offlineMode) -> execute(server, command, offlineMode), Log::toConsole);

        server.getScheduler().buildTask(plugin, () -> {
            if (configuration.getNode("secret-key").getValue() == null || configuration.getNode("webstore-api-location").getValue() == null) {
                Log.toConsole("You must connect the plugin to your webstore before it can start executing purchased packages.");
                Log.toConsole("Use /ds connect");
            } else {
                queueRunner.run(new CommandManager(configuration.getNode("secret-key").getString(), configuration.getNode("webstore-api-location").getString()));
            }
        }).delay(20, TimeUnit.SECONDS).repeat(configuration.getNode("queue-delay").getInt(), TimeUnit.SECONDS).schedule();
    }

    private boolean execute(ProxyServer server, Command command, boolean offlineMode) {
        if (command.requireOnline && !getPlayer(server, command, offlineMode).isPresent()) {
            return false;
        }

        try {
            if (!server.getCommandManager().executeAsync(server.getConsoleCommandSource(), command.command).join()) {
                Log.toConsole(String.format("Purchased command '%s' does not exist on this server. It will be tried again.", command.command));
                return false;
            }
        } catch (CompletionException exception) {
            Log.toConsole(String.format("Purchased command '%s' failed: %s", command.command, exception.getCause()));
        }
        return true;
    }

    private Optional<Player> getPlayer(ProxyServer server, Command command, boolean offlineMode) {
        return offlineMode ? server.getPlayer(command.username) : server.getPlayer(UUID.fromString(command.uuid));
    }
}
