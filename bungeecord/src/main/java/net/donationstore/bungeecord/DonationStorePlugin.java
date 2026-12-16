package net.donationstore.bungeecord;

import net.donationstore.bungeecord.commands.DonationStoreCommand;
import net.donationstore.bungeecord.queue.QueueTask;
import net.donationstore.commands.CommandService;
import net.donationstore.config.ConfigFile;
import net.donationstore.logging.Logging;
import net.donationstore.service.PollingService;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;

import java.util.Map;
import java.util.stream.Collectors;

public class DonationStorePlugin extends Plugin {

    private PollingService pollingService;
    private CommandService commandService;

    @Override
    public void onEnable() {
        getLogger().info(String.format(Logging.enableLog(), getDescription().getVersion(), "BungeeCord"));

        ConfigFile configFile = new ConfigFile(getDataFolder().toPath().resolve("config.yml"), ConfigFile.Format.YAML,
                DonationStorePlugin::parse, getLogger()::warning);
        QueueTask queueTask = new QueueTask(this);

        pollingService = new PollingService(configFile, queueTask::schedule, queueTask::createRunner, getLogger()::log);
        // A proxy has no main thread
        commandService = pollingService.createCommandService(Runnable::run);
        getProxy().getPluginManager().registerCommand(this, new DonationStoreCommand(commandService, getDescription().getVersion()));

        pollingService.start();
    }

    private static Map<String, Object> parse(String text) {
        Configuration yaml = ConfigurationProvider.getProvider(YamlConfiguration.class).load(text);
        return yaml.getKeys().stream().collect(Collectors.toMap(key -> key, key -> String.valueOf(yaml.get(key, ""))));
    }

    @Override
    public void onDisable() {
        // First, because a purchased command may be a /ds command
        pollingService.close(10);
        commandService.close();
        getLogger().info("Stopping plugin, bye bye!");
    }
}
