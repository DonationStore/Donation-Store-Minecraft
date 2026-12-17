package net.donationstore.velocity.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import net.donationstore.commands.CommandService;
import net.donationstore.velocity.logging.Log;

import java.util.List;

public class DonationStoreCommand implements SimpleCommand {

    private final CommandService commandService;
    private final String version;

    public DonationStoreCommand(CommandService commandService, String version) {
        this.commandService = commandService;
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
            commandService.execute(new VelocityCommandSource(commandSender), strings);
        }
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        return commandService.complete(new VelocityCommandSource(invocation.source()), invocation.arguments());
    }
}
