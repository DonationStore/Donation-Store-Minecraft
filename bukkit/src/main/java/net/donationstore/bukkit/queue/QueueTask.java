package net.donationstore.bukkit.queue;

import net.donationstore.bukkit.logging.Log;
import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.Command;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.UUID;
import java.util.concurrent.Executors;

public class QueueTask {

    public void run(FileConfiguration config, Plugin plugin) {
        QueueRunner queueRunner = new QueueRunner(
                task -> Bukkit.getScheduler().callSyncMethod(plugin, Executors.callable(task)).get(),
                this::execute,
                Log::toConsole);

        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            if (config.getString("secret_key") == null || config.getString("webstore_api_location") == null) {
                Log.toConsole("You must connect the plugin to your webstore before it can start executing purchased packages.");
                Log.toConsole("Use /ds connect");
            } else {
                queueRunner.run(new CommandManager(config.getString("secret_key"), config.getString("webstore_api_location")));
            }
        }, 1, config.getInt("queue_delay") * 20L);
    }

    private boolean execute(Command command, boolean offlineMode) {
        if (command.requireOnline && getPlayer(command, offlineMode) == null) {
            return false;
        }

        try {
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.command)) {
                Log.toConsole(String.format("Purchased command '%s' does not exist on this server. It will be tried again.", command.command));
                return false;
            }
        } catch (CommandException exception) {
            Log.toConsole(String.format("Purchased command '%s' failed: %s", command.command,
                    exception.getCause() == null ? exception : exception.getCause()));
        }
        return true;
    }

    private Player getPlayer(Command command, boolean offlineMode) {
        return offlineMode ? Bukkit.getPlayerExact(command.username) : Bukkit.getPlayer(UUID.fromString(command.uuid));
    }
}
