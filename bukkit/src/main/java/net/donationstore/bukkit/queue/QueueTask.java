package net.donationstore.bukkit.queue;

import net.donationstore.bukkit.DonationStorePlugin;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.PurchasedCommand;
import org.bukkit.entity.Player;

import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * Polls the webstore on another thread, and runs the purchased commands on the server thread.
 */
public class QueueTask {

    private final DonationStorePlugin plugin;

    public QueueTask(DonationStorePlugin plugin) {
        this.plugin = plugin;
    }

    public QueueRunner createRunner(BiConsumer<Level, String> log) {
        return new QueueRunner(
                task -> plugin.getServer().getScheduler().callSyncMethod(plugin, Executors.callable(task)).get(),
                (command, offlineMode) -> getPlayer(command, offlineMode) != null,
                command -> plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), command.command),
                plugin.getDataFolder().toPath(),
                log);
    }

    public Runnable schedule(Runnable task, int delaySeconds) {
        return plugin.getServer().getScheduler().runTaskLaterAsynchronously(plugin, task, delaySeconds * 20L)::cancel;
    }

    private Player getPlayer(PurchasedCommand command, boolean offlineMode) {
        return offlineMode
                ? plugin.getServer().getPlayerExact(command.username)
                : plugin.getServer().getPlayer(command.uuid);
    }
}
