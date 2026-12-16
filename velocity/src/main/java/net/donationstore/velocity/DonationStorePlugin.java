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
import net.donationstore.http.HttpService;
import net.donationstore.logging.Logging;
import net.donationstore.velocity.commands.DonationStoreCommand;
import net.donationstore.velocity.commands.VelocityPlatform;
import net.donationstore.velocity.config.FileConfiguration;
import net.donationstore.velocity.queue.QueueTask;
import org.slf4j.Logger;

import java.nio.file.Path;

/**
 * Declared in velocity-plugin.json, which Maven fills in with the version from pom.xml.
 */
public class DonationStorePlugin {

    private final ProxyServer server;
    private final Logger logger;
    private final Path dataDirectory;
    private final String version;
    private final HttpService httpService = new HttpService();
    private final QueueTask queueTask;
    private CommandService commandService;

    @Inject
    public DonationStorePlugin(ProxyServer server, Logger logger, PluginDescription description, @DataDirectory Path dataDirectory) {
        this.server = server;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
        this.version = description.getVersion().orElse("unknown");
        this.queueTask = new QueueTask(server, logger, dataDirectory, httpService);
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        FileConfiguration fileConfiguration = new FileConfiguration(dataDirectory);

        if (fileConfiguration.getInt("queue-delay") == 0) {
            fileConfiguration.set("queue-delay", 180);
            fileConfiguration.save();
        }

        VelocityPlatform platform = new VelocityPlatform(fileConfiguration, logger);
        commandService = new CommandService(platform, httpService);

        CommandManager commandManager = server.getCommandManager();
        commandManager.register(commandManager.metaBuilder("ds").plugin(this).build(), new DonationStoreCommand(commandService, version));

        queueTask.start(fileConfiguration, platform, this);

        logger.info(String.format(Logging.enableLog(), version, "Velocity"));
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        // So that stop() does not wait for a poll which has not run any commands yet
        httpService.close();
        // Before the command service, because a purchased command may be a /ds command
        queueTask.stop();
        // Missing when the plugin failed to start
        if (commandService != null) {
            commandService.close();
        }
        logger.info("Stopping plugin, bye bye!");
    }
}
