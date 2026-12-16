package net.donationstore.bungeecord.queue;

import net.donationstore.bungeecord.logging.Log;
import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.Command;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class QueueTask {

    public void run(Configuration configuration, Plugin plugin) {
        ProxyServer proxy = plugin.getProxy();
        // A proxy has no main thread
        QueueRunner queueRunner = new QueueRunner(Runnable::run,
                (command, offlineMode) -> execute(proxy, command, offlineMode), Log::toConsole);

        proxy.getScheduler().schedule(plugin, () -> {
            if (configuration.getString("secret_key").isEmpty() || configuration.getString("webstore_api_location").isEmpty()) {
                Log.toConsole("You must connect the plugin to your webstore before it can start executing purchased packages.");
                Log.toConsole("Use /ds connect");
            } else {
                queueRunner.run(new CommandManager(configuration.getString("secret_key"), configuration.getString("webstore_api_location")));
            }
        }, 1, configuration.getInt("queue_delay"), TimeUnit.SECONDS);
    }

    private boolean execute(ProxyServer proxy, Command command, boolean offlineMode) {
        if (command.requireOnline && getPlayer(proxy, command, offlineMode) == null) {
            return false;
        }

        // BungeeCord logs an exception thrown by the command itself
        if (!proxy.getPluginManager().dispatchCommand(proxy.getConsole(), command.command)) {
            Log.toConsole(String.format("Purchased command '%s' does not exist on this server. It will be tried again.", command.command));
            return false;
        }
        return true;
    }

    private ProxiedPlayer getPlayer(ProxyServer proxy, Command command, boolean offlineMode) {
        return offlineMode ? proxy.getPlayer(command.username) : proxy.getPlayer(UUID.fromString(command.uuid));
    }
}
