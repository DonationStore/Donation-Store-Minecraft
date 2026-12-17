package net.donationstore.bukkit;

import net.donationstore.bukkit.command.CommandHandler;
import net.donationstore.bukkit.queue.QueueTask;
import net.donationstore.config.ConfigFile;
import net.donationstore.logging.Logging;
import net.donationstore.service.PollingService;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;

/**
 * Everything in this class runs on the server thread.
 */
public class DonationStorePlugin extends JavaPlugin {

    private PollingService pollingService;
    private CommandHandler commandHandler;

    @Override
    public void onEnable() {
        getLogger().info(String.format(Logging.enableLog(), getDescription().getVersion(), "Bukkit"));

        // Not Bukkit's own configuration, because that is not thread-safe
        ConfigFile configFile = new ConfigFile(getDataFolder().toPath().resolve("config.yml"), ConfigFile.Format.YAML,
                DonationStorePlugin::parse, getLogger()::warning);
        QueueTask queueTask = new QueueTask(this);

        pollingService = new PollingService(configFile, queueTask::schedule, queueTask::createRunner, getLogger()::log);
        commandHandler = new CommandHandler(this, pollingService);

        pollingService.start();
    }

    private static Map<String, Object> parse(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml.getValues(false);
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
        pollingService.close(0);
        commandHandler.close();
        getLogger().info("Stopping plugin, bye bye!");
    }
}
