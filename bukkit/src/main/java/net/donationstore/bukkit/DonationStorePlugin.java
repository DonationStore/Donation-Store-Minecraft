package net.donationstore.bukkit;

import net.donationstore.bukkit.command.CommandHandler;
import net.donationstore.bukkit.queue.QueueTask;
import net.donationstore.http.HttpService;
import net.donationstore.http.WebstoreConnection;
import net.donationstore.logging.Logging;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/**
 * Everything in this class runs on the server thread.
 */
public class DonationStorePlugin extends JavaPlugin {

    private Settings settings;
    private QueueTask queueTask;
    private CommandHandler commandHandler;
    private HttpService httpService;

    @Override
    public void onEnable() {
        getLogger().info(String.format(Logging.enableLog(), getDescription().getVersion(), "Bukkit"));

        saveDefaultConfig();

        httpService = new HttpService();
        queueTask = new QueueTask(this, httpService);
        commandHandler = new CommandHandler(this, httpService);
        applyConfig();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        commandHandler.handleCommand(sender, args);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        // Null makes the server suggest the names of online players
        return args.length > 1 ? null : commandHandler.complete(sender, args);
    }

    @Override
    public void onDisable() {
        // Bukkit cancels the queue task. The handler is missing when the plugin failed to start.
        if (commandHandler != null) {
            httpService.close();
            commandHandler.close();
        }
        getLogger().info("Stopping plugin, bye bye!");
    }

    public Settings getSettings() {
        return settings;
    }

    public void reload() {
        reloadConfig();
        applyConfig();
    }

    public void connect(WebstoreConnection connection) {
        getConfig().set("secret_key", connection.getSecretKey());
        getConfig().set("webstore_api_location", connection.getApiLocation());
        saveConfig();
        applyConfig();
        getLogger().info("Saved the connection to the webstore.");
    }

    private void applyConfig() {
        settings = Settings.from(getConfig());
        queueTask.start(settings);
    }
}
