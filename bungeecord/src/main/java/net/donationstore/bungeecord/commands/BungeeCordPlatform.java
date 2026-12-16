package net.donationstore.bungeecord.commands;

import net.donationstore.commands.CommandService;
import net.donationstore.http.WebstoreConnection;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;

import java.io.File;
import java.io.IOException;

public class BungeeCordPlatform implements CommandService.Platform {

    private final Plugin plugin;
    private final Configuration configuration;

    // The configuration itself is not thread-safe
    private volatile WebstoreConnection connection;

    public BungeeCordPlatform(Plugin plugin, Configuration configuration) {
        this.plugin = plugin;
        this.configuration = configuration;
        this.connection = WebstoreConnection.of(configuration.getString("secret_key"), configuration.getString("webstore_api_location"));
    }

    @Override
    public void run(Runnable task) {
        // A proxy has no main thread
        task.run();
    }

    @Override
    public WebstoreConnection getConnection() {
        return connection;
    }

    @Override
    public void saveConnection(WebstoreConnection connection) throws IOException {
        configuration.set("secret_key", connection.getSecretKey());
        configuration.set("webstore_api_location", connection.getApiLocation());
        ConfigurationProvider.getProvider(YamlConfiguration.class).save(configuration, new File(plugin.getDataFolder(), "config.yml"));
        this.connection = connection;
    }

    @Override
    public void log(String message) {
        plugin.getLogger().warning(message);
    }
}
