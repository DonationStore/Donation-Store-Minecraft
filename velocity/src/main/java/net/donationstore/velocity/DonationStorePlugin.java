package net.donationstore.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import net.donationstore.commands.CommandService;
import net.donationstore.config.ConfigFile;
import net.donationstore.logging.Logging;
import net.donationstore.service.PollingService;
import net.donationstore.velocity.commands.DonationStoreCommand;
import net.donationstore.velocity.queue.QueueTask;
import org.slf4j.Logger;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.hocon.HoconConfigurationLoader;

import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;

/**
 * Declared in velocity-plugin.json, which Maven fills in with the version from pom.xml.
 */
public class DonationStorePlugin {

    private final ProxyServer server;
    private final Logger logger;
    private final String version;
    private final PollingService pollingService;
    private final CommandService commandService;

    @Inject
    public DonationStorePlugin(ProxyServer server, Logger logger, PluginDescription description, @DataDirectory Path dataDirectory) {
        this.server = server;
        this.logger = logger;
        this.version = description.getVersion().orElse("unknown");

        ConfigFile configFile = new ConfigFile(dataDirectory.resolve("config.conf"), ConfigFile.Format.HOCON,
                DonationStorePlugin::parse, logger::warn);
        QueueTask queueTask = new QueueTask(this, server, dataDirectory);
        this.pollingService = new PollingService(configFile, queueTask::schedule, queueTask::createRunner, this::log);
        // A proxy has no main thread
        this.commandService = pollingService.createCommandService(Runnable::run);
    }

    private void log(Level level, String message) {
        if (level == Level.INFO) {
            logger.info(message);
        } else {
            logger.warn(message);
        }
    }

    private static Map<String, Object> parse(String text) throws ConfigurateException {
        ConfigurationNode hocon = HoconConfigurationLoader.builder()
                .source(() -> new BufferedReader(new StringReader(text))).build().load();
        Map<String, Object> values = new HashMap<>();
        hocon.childrenMap().forEach((key, node) -> values.put(key.toString(), node.raw()));
        return values;
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        CommandManager commandManager = server.getCommandManager();
        commandManager.register(commandManager.metaBuilder("ds").plugin(this).build(), new DonationStoreCommand(commandService, version));

        logger.info(String.format(Logging.enableLog(), version, "Velocity"));

        pollingService.start();
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        // First, because a purchased command may be a /ds command
        pollingService.close(10);
        commandService.close();
        logger.info("Stopping plugin, bye bye!");
    }
}
