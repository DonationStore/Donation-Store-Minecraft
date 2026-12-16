package net.donationstore.bukkit.command;

import net.donationstore.bukkit.DonationStorePlugin;
import net.donationstore.bukkit.logging.Log;
import net.donationstore.commands.CommandService;
import net.donationstore.http.HttpService;
import net.donationstore.http.WebstoreConnection;
import org.bukkit.command.CommandSender;

import java.util.List;

/**
 * Handles /ds. Commands are checked and answered on the server thread, and only talk to the webstore on another thread.
 */
public class CommandHandler implements CommandService.Platform {

    private final DonationStorePlugin plugin;
    private final CommandService commandService;

    public CommandHandler(DonationStorePlugin plugin, HttpService httpService) {
        this.plugin = plugin;
        this.commandService = new CommandService(this, httpService, new ReloadCommand(plugin));
    }

    public void handleCommand(CommandSender sender, String[] args) {
        if (args.length == 0) {
            Log.send(sender, "Webstore and Helpdesk for Game Servers");
            Log.send(sender, "Bukkit Plugin - Version " + plugin.getDescription().getVersion());
            Log.send(sender, "https://donationstore.net");
            Log.send(sender, "Type /ds help for command information");
        } else {
            commandService.execute(new BukkitCommandSource(sender), args);
        }
    }

    public List<String> complete(CommandSender sender, String[] args) {
        return commandService.complete(new BukkitCommandSource(sender), args);
    }

    public void close() {
        commandService.close();
    }

    @Override
    public void run(Runnable task) {
        plugin.getServer().getScheduler().runTask(plugin, task);
    }

    @Override
    public WebstoreConnection getConnection() {
        return WebstoreConnection.of(plugin.getSettings().secretKey, plugin.getSettings().webstoreApiLocation);
    }

    @Override
    public void saveConnection(WebstoreConnection connection) {
        plugin.connect(connection);
    }

    @Override
    public void log(String message) {
        plugin.getLogger().warning(message);
    }
}
