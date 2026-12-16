package net.donationstore.bukkit;

import net.donationstore.bukkit.command.CommandHandler;
import net.donationstore.bukkit.queue.QueueTask;
import net.donationstore.logging.Logging;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Everything in this class runs on the server thread.
 */
public class DonationStorePlugin extends JavaPlugin {

    private Settings settings;
    private QueueTask queueTask;
    private CommandHandler commandHandler;

    @Override
    public void onEnable() {
        getLogger().info(String.format(Logging.enableLog(), getDescription().getVersion(), "Bukkit"));

        saveDefaultConfig();

        queueTask = new QueueTask(this);
        commandHandler = new CommandHandler(this);
        applyConfig();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        commandHandler.handleCommand(sender, args);
        return true;
    }

    @Override
    public void onDisable() {
        // Bukkit cancels the queue task, and refuses new tasks from requests which are still running
        getLogger().info("Stopping plugin, bye bye!");
    }

    public Settings getSettings() {
        return settings;
    }

    public void reload() {
        reloadConfig();
        applyConfig();
    }

    public void connect(Settings connection) {
        getConfig().set("secret_key", connection.secretKey);
        getConfig().set("webstore_api_location", connection.webstoreApiLocation);
        saveConfig();
        applyConfig();
        getLogger().info("Saved the connection to the webstore.");
    }

    private void applyConfig() {
        settings = Settings.from(getConfig());
        queueTask.start(settings);
    }
}
