package net.donationstore.velocity.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import net.donationstore.commands.CommandFactory;
import net.donationstore.velocity.config.FileConfiguration;
import net.donationstore.velocity.logging.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class DonationStoreCommand implements SimpleCommand {

    private FileConfiguration fileConfiguration;
    private CommandFactory commandFactory;
    private String version;

    public DonationStoreCommand(FileConfiguration configuration, String version) {
        this.fileConfiguration = configuration;
        this.commandFactory = new CommandFactory();
        this.version = version;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource commandSender = invocation.source();
        String[] strings = invocation.arguments();

        if(strings.length < 1) {
            Log.send(commandSender, "Webstore and Helpdesk for Game Servers");
            Log.send(commandSender, String.format("Velocity Plugin - Version %s", version));
            Log.send(commandSender, "https://donationstore.net");
            Log.send(commandSender, "Type /ds help for command information");
        } else {
            if (fileConfiguration.getString("secret-key") == null || fileConfiguration.getString("webstore-api-location") == null) {
                if (strings[0].equals("connect")) {
                    if (commandSender instanceof Player) {
                        Log.send(commandSender, "For security reasons, that command can only be executed from the console.");
                    } else {
                        try {
                            Log.displayLogs(commandSender, commandFactory.getCommand(strings).runCommand());

                            fileConfiguration.set("secret-key", strings[1]);
                            fileConfiguration.set("webstore-api-location", strings[2]);

                            fileConfiguration.save();
                        } catch(Exception exception) {
                            Log.send(commandSender, exception.getMessage());
                        }
                    }
                } else {
                    Log.send(commandSender,"Cannot run commands as this plugin has not yet been setup.");
                }
            } else {
                try {
                    List<String> listOfArgs = new ArrayList<>();

                    listOfArgs.add(strings[0]);
                    listOfArgs.add(fileConfiguration.getString("secret-key"));
                    listOfArgs.add(fileConfiguration.getString("webstore-api-location"));

                    Collections.addAll(listOfArgs, Arrays.copyOfRange(strings, 1, strings.length));

                    if (commandSender instanceof Player) {
                        listOfArgs.add(((Player) commandSender).getUniqueId().toString());

                        if (commandSender.hasPermission(commandFactory.getCommand(listOfArgs.toArray(new String[0])).getPermission())) {
                            Log.displayLogs(commandSender, commandFactory.getCommand(listOfArgs.toArray(new String[0])).runCommand());
                        } else {
                            Log.send(commandSender, "You don't have permission to execute that command.");
                        }
                    } else {
                        Log.displayLogs(commandSender, commandFactory.getCommand(listOfArgs.toArray(new String[0])).runCommand());
                    }
                } catch(Exception exception) {
                    Log.send(commandSender, exception.getMessage());
                }
            }
        }
    }
}
