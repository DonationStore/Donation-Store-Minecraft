package net.donationstore.bukkit.command;

import net.donationstore.bukkit.DonationStorePlugin;
import net.donationstore.bukkit.Settings;
import net.donationstore.bukkit.logging.Log;
import net.donationstore.commands.Command;
import net.donationstore.commands.CommandFactory;
import net.donationstore.exception.InvalidCommandUseException;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Handles /ds. Commands are checked and answered on the server thread, and only talk to the webstore on another thread.
 */
public class CommandHandler {

    private final DonationStorePlugin plugin;

    // Senders whose last command is still running. Only used on the server thread.
    private final Set<String> busy = new HashSet<>();

    public CommandHandler(DonationStorePlugin plugin) {
        this.plugin = plugin;
    }

    public void handleCommand(CommandSender sender, String[] args) {
        if (args.length == 0) {
            Log.send(sender, "Webstore and Helpdesk for Game Servers");
            Log.send(sender, "Bukkit Plugin - Version " + plugin.getDescription().getVersion());
            Log.send(sender, "https://donationstore.net");
            Log.send(sender, "Type /ds help for command information");
        } else if (args[0].equals("reload")) {
            reload(sender);
        } else if (args[0].equals("connect")) {
            connect(sender, args);
        } else if (!plugin.getSettings().isConnected()) {
            Log.send(sender, "Cannot run commands as this plugin has not yet been setup.");
        } else {
            Settings settings = plugin.getSettings();

            List<String> fullArgs = new ArrayList<>(Arrays.asList(args));
            fullArgs.addAll(1, Arrays.asList(settings.secretKey, settings.webstoreApiLocation));
            if (sender instanceof Player) {
                fullArgs.add(((Player) sender).getUniqueId().toString());
            }
            run(sender, fullArgs.toArray(new String[0]), settings, () -> { });
        }
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission("donationstore.admin")) {
            denyPermission(sender);
            return;
        }
        plugin.reload();
        Log.send(sender, "Reloaded config.yml.");
    }

    private void connect(CommandSender sender, String[] args) {
        if (sender instanceof Player) {
            Log.send(sender, "For security reasons, that command can only be executed from the console.");
            return;
        }
        Settings connection = args.length == 3
                ? new Settings(args[1], args[2], plugin.getSettings().queueDelay)
                : plugin.getSettings();
        run(sender, args, connection, () -> plugin.connect(connection));
    }

    private void run(CommandSender sender, String[] args, Settings settings, Runnable onSuccess) {
        Command command;
        try {
            // A new factory for each use, because its commands remember their arguments
            command = new CommandFactory().getCommand(args);
        } catch (InvalidCommandUseException exception) {
            Log.send(sender, exception.getMessage());
            return;
        }

        if (!sender.hasPermission(command.getPermission())) {
            denyPermission(sender);
            return;
        }

        String name = sender.getName();
        if (!busy.add(name)) {
            Log.send(sender, "Please wait for your previous command to finish.");
            return;
        }

        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            Runnable answer;
            try {
                List<String> logs = command.runCommand();
                answer = () -> {
                    onSuccess.run();
                    logs.forEach(log -> Log.send(sender, log));
                };
            } catch (Exception exception) {
                plugin.getLogger().warning(String.format("'/ds %s' from %s failed: %s", args[0], name, settings.describe(exception)));
                answer = () -> Log.send(sender, "That did not work. The server log has the details.");
            }
            answerOnServerThread(name, answer);
        });
    }

    private void answerOnServerThread(String name, Runnable answer) {
        try {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                busy.remove(name);
                answer.run();
            });
        } catch (IllegalPluginAccessException exception) {
            // The plugin was disabled while the webstore was answering, so there is nobody left to answer
        }
    }

    private static void denyPermission(CommandSender sender) {
        Log.send(sender, "You don't have permission to execute that command.");
    }
}
