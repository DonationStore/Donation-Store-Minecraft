package net.donationstore.velocity.config;

import net.donationstore.exception.ClientException;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.hocon.HoconConfigurationLoader;

import java.nio.file.Path;

public class FileConfiguration {

    private final CommentedConfigurationNode configurationNode;
    private final HoconConfigurationLoader configurationLoader;

    public FileConfiguration(Path configurationDir) {
        configurationLoader = HoconConfigurationLoader.builder().path(configurationDir.resolve("config.conf")).build();

        try {
            // Gives an empty node when the file does not exist yet
            configurationNode = configurationLoader.load();
        } catch(ConfigurateException exception) {
            throw new ClientException(String.format("Exception when loading the Donation Store configuration %s", exception.getMessage()), exception);
        }
    }

    public String getString(String node) {
        return configurationNode.node(node).getString();
    }

    public int getInt(String node) {
        return configurationNode.node(node).getInt();
    }

    public void set(String node, Object value) {
        configurationNode.node(node).raw(value);
    }

    public void save() {
        try {
            // Creates the folder and the file when needed
            configurationLoader.save(configurationNode);
        } catch(ConfigurateException exception) {
            throw new ClientException(String.format("Exception when saving the Donation Store configuration %s", exception.getMessage()), exception);
        }
    }
}
