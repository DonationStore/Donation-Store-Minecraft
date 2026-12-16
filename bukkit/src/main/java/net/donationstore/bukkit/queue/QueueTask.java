package net.donationstore.bukkit.queue;

import net.donationstore.bukkit.DonationStorePlugin;
import net.donationstore.bukkit.Settings;
import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.Command;
import org.bukkit.Server;
import org.bukkit.command.CommandException;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;
import java.util.concurrent.Executors;

/**
 * Polls the webstore on another thread, and runs the purchased commands on the server thread.
 */
public class QueueTask {

    private final DonationStorePlugin plugin;

    // Also read by the log callback of the runner, on another thread
    private volatile Settings settings;
    private BukkitTask timer;
    private QueueRunner queueRunner;

    public QueueTask(DonationStorePlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Starts polling, or starts again with other settings. Must be called on the server thread.
     */
    public void start(Settings newSettings) {
        if (timer != null) {
            timer.cancel();
        }

        // The runner remembers which commands still have to be acknowledged, so it is kept for as long as the
        // webstore stays the same. Another webstore uses the same ids for other commands.
        if (queueRunner == null || !settings.webstoreApiLocation.equals(newSettings.webstoreApiLocation)) {
            queueRunner = new QueueRunner(
                    task -> plugin.getServer().getScheduler().callSyncMethod(plugin, Executors.callable(task)).get(),
                    this::execute,
                    log -> plugin.getLogger().warning(settings.redact(log)));
        }
        settings = newSettings;

        QueueRunner runner = queueRunner;
        timer = plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, () -> poll(runner, newSettings),
                1, newSettings.queueDelay * 20L);
    }

    private void poll(QueueRunner runner, Settings settings) {
        if (settings.isConnected()) {
            runner.run(new CommandManager(settings.secretKey, settings.webstoreApiLocation));
        } else {
            plugin.getLogger().warning("You must connect the plugin to your webstore before it can start executing purchased packages.");
            plugin.getLogger().warning("Use /ds connect");
        }
    }

    private boolean execute(Command command, boolean offlineMode) {
        if (command.requireOnline && getPlayer(command, offlineMode) == null) {
            return false;
        }

        Server server = plugin.getServer();
        // Only the name of the command, because its arguments may hold details of the buyer
        String label = command.command.split(" ", 2)[0];
        try {
            if (!server.dispatchCommand(server.getConsoleSender(), command.command)) {
                plugin.getLogger().warning(String.format("Purchased command %d (%s) does not exist on this server. It will be tried again.", command.id, label));
                return false;
            }
        } catch (CommandException exception) {
            plugin.getLogger().warning(String.format("Purchased command %d (%s) failed: %s", command.id, label,
                    exception.getCause() == null ? exception : exception.getCause()));
        }
        return true;
    }

    private Player getPlayer(Command command, boolean offlineMode) {
        return offlineMode
                ? plugin.getServer().getPlayerExact(command.username)
                : plugin.getServer().getPlayer(UUID.fromString(command.uuid));
    }
}
