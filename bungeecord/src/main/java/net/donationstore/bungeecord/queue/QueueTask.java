package net.donationstore.bungeecord.queue;

import net.donationstore.commands.QueueRunner;
import net.donationstore.models.PurchasedCommand;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Plugin;

import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.logging.Level;

public class QueueTask {

    private final Plugin plugin;

    public QueueTask(Plugin plugin) {
        this.plugin = plugin;
    }

    public QueueRunner createRunner(BiConsumer<Level, String> log) {
        // A proxy has no main thread
        return new QueueRunner(Runnable::run,
                (command, offlineMode) -> isOnline(plugin.getProxy(), command, offlineMode),
                command -> dispatch(plugin.getProxy(), command),
                plugin.getDataFolder().toPath(),
                log);
    }

    public Runnable schedule(Runnable task, int delaySeconds) {
        return plugin.getProxy().getScheduler().schedule(plugin, task, delaySeconds, TimeUnit.SECONDS)::cancel;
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
