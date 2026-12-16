package net.donationstore.bungeecord.queue;

import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.Command;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

public class QueueTask {

    public void run(Configuration configuration, Plugin plugin) {
        ProxyServer proxy = plugin.getProxy();
        Logger logger = plugin.getLogger();
        // A proxy has no main thread
        QueueRunner queueRunner = new QueueRunner(Runnable::run,
                (command, offlineMode) -> execute(proxy, logger, command, offlineMode), logger::warning);

        proxy.getScheduler().schedule(plugin, () -> {
            if (configuration.getString("secret_key").isEmpty() || configuration.getString("webstore_api_location").isEmpty()) {
                logger.warning("You must connect the plugin to your webstore before it can start executing purchased packages.");
                logger.warning("Use /ds connect");
            } else {
                queueRunner.run(new CommandManager(configuration.getString("secret_key"), configuration.getString("webstore_api_location")));
            }
        }, 1, configuration.getInt("queue_delay"), TimeUnit.SECONDS);
    }

    static boolean execute(ProxyServer proxy, Logger logger, Command command, boolean offlineMode) {
        if (command.requireOnline && getPlayer(proxy, command, offlineMode) == null) {
            return false;
        }

        try {
            // BungeeCord logs an exception thrown by the command itself, and reports the command as handled
            if (!proxy.getPluginManager().dispatchCommand(proxy.getConsole(), command.command)) {
                logger.warning(String.format("Purchased command %d '%s' does not exist on this server. It will be tried again.", command.id, command.command));
                return false;
            }
        } catch (Error error) {
            // BungeeCord does not catch these. The command did start, so it must not be run again.
            logger.log(Level.SEVERE, String.format("Purchased command %d '%s' failed", command.id, command.command), error);
        }
        return true;
    }

    private static ProxiedPlayer getPlayer(ProxyServer proxy, Command command, boolean offlineMode) {
        return offlineMode ? proxy.getPlayer(command.username) : proxy.getPlayer(UUID.fromString(command.uuid));
    }
}
