package net.donationstore.bungeecord.queue;

import net.donationstore.commands.CommandManager;
import net.donationstore.commands.CommandService;
import net.donationstore.commands.QueueRunner;
import net.donationstore.http.HttpService;
import net.donationstore.http.WebstoreConnection;
import net.donationstore.models.PurchasedCommand;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;

import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

public class QueueTask {

    public void run(Configuration configuration, Plugin plugin, CommandService.Platform platform, HttpService httpService) {
        ProxyServer proxy = plugin.getProxy();
        Logger logger = plugin.getLogger();
        // A proxy has no main thread
        QueueRunner queueRunner = new QueueRunner(Runnable::run,
                (command, offlineMode) -> isOnline(proxy, command, offlineMode),
                command -> dispatch(proxy, command),
                plugin.getDataFolder().toPath(),
                logger::log);

        proxy.getScheduler().schedule(plugin, () -> {
            WebstoreConnection connection = platform.getConnection();
            if (connection == null) {
                logger.warning("You must connect the plugin to your webstore before it can start executing purchased packages.");
                logger.warning("Use /ds connect");
            } else {
                queueRunner.run(new CommandManager(connection.getSecretKey(), connection.getApiLocation(), httpService));
            }
        }, 1, configuration.getInt("queue_delay"), TimeUnit.SECONDS);
    }

    static boolean isOnline(ProxyServer proxy, PurchasedCommand command, boolean offlineMode) {
        return getPlayer(proxy, command, offlineMode) != null;
    }

    static boolean dispatch(ProxyServer proxy, PurchasedCommand command) {
        // BungeeCord logs an exception thrown by the command itself, and reports the command as handled
        return proxy.getPluginManager().dispatchCommand(proxy.getConsole(), command.command);
    }

    private static ProxiedPlayer getPlayer(ProxyServer proxy, PurchasedCommand command, boolean offlineMode) {
        return offlineMode ? proxy.getPlayer(command.username) : proxy.getPlayer(command.uuid);
    }
}
