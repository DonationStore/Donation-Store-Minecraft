package net.donationstore.bukkit.queue;

import net.donationstore.bukkit.DonationStorePlugin;
import net.donationstore.bukkit.Settings;
import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.http.HttpService;
import net.donationstore.models.PurchasedCommand;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.concurrent.Executors;

/**
 * Polls the webstore on another thread, and runs the purchased commands on the server thread.
 */
public class QueueTask {

    private final DonationStorePlugin plugin;
    private final HttpService httpService;

    // Also read by the log callback of the runner, on another thread
    private volatile Settings settings;
    private BukkitTask timer;
    private QueueRunner queueRunner;

    public QueueTask(DonationStorePlugin plugin, HttpService httpService) {
        this.plugin = plugin;
        this.httpService = httpService;
    }

    /**
     * Starts polling, or starts again with other settings. Must be called on the server thread.
     */
    public void start(Settings newSettings) {
        if (timer != null) {
            timer.cancel();
        }

        if (queueRunner == null) {
            queueRunner = new QueueRunner(
                    task -> plugin.getServer().getScheduler().callSyncMethod(plugin, Executors.callable(task)).get(),
                    (command, offlineMode) -> getPlayer(command, offlineMode) != null,
                    command -> plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), command.command),
                    plugin.getDataFolder().toPath(),
                    (level, log) -> plugin.getLogger().log(level, settings.redact(log)));
        }
        settings = newSettings;

        QueueRunner runner = queueRunner;
        timer = plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, () -> poll(runner, newSettings),
                1, newSettings.queueDelay * 20L);
    }

    private void poll(QueueRunner runner, Settings settings) {
        if (settings.isConnected()) {
            runner.run(new CommandManager(settings.secretKey, settings.webstoreApiLocation, httpService));
        } else {
            plugin.getLogger().warning("You must connect the plugin to your webstore before it can start executing purchased packages.");
            plugin.getLogger().warning("Use /ds connect");
        }
    }

    private Player getPlayer(PurchasedCommand command, boolean offlineMode) {
        return offlineMode
                ? plugin.getServer().getPlayerExact(command.username)
                : plugin.getServer().getPlayer(command.uuid);
    }
}
