package net.donationstore.bungeecord;

import net.donationstore.bungeecord.commands.BungeeCordPlatform;
import net.donationstore.bungeecord.commands.DonationStoreCommand;
import net.donationstore.bungeecord.config.FileConfiguration;
import net.donationstore.bungeecord.queue.QueueTask;
import net.donationstore.commands.CommandService;
import net.donationstore.exception.ClientException;
import net.donationstore.http.HttpService;
import net.donationstore.logging.Logging;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;

import java.io.*;

public class DonationStorePlugin extends Plugin {

    private Plugin plugin;
    private QueueTask queueTask;
    private Configuration configuration;
    private CommandService commandService;
    private HttpService httpService;

    @Override
    public void onEnable() {
        plugin = this;

        queueTask = new QueueTask();

        getLogger().info(String.format(Logging.enableLog(), getDescription().getVersion(), "BungeeCord"));

        try {
            configuration = ConfigurationProvider.getProvider(YamlConfiguration.class).load(FileConfiguration.loadResource(plugin, "config.yml"));

            if (configuration.getInt("queue_delay") == 0) {
                configuration.set("queue_delay", 180);
            }

            BungeeCordPlatform platform = new BungeeCordPlatform(plugin, configuration);
            httpService = new HttpService();
            commandService = new CommandService(platform, httpService);

            getProxy().getPluginManager().registerCommand(this, new DonationStoreCommand(commandService, getDescription().getVersion()));

            queueTask.run(configuration, plugin, platform, httpService);
        } catch(IOException exception) {
            throw new ClientException(String.format("Exception when starting Donation Store plugin: %s", exception.getMessage()));
        }
    }

    @Override
    public void onDisable() {
        // Null when the plugin failed to start
        if (commandService != null) {
            httpService.close();
            commandService.close();
        }
        getLogger().info("Stopping plugin, bye bye!");
    }
}
