package net.donationstore.bungeecord.commands;

import net.donationstore.bungeecord.logging.Log;
import net.donationstore.commands.CommandService;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.TabExecutor;

public class DonationStoreCommand extends Command implements TabExecutor {

    private final CommandService commandService;
    private final String version;

    public DonationStoreCommand(CommandService commandService, String version) {
        super("ds");
        this.commandService = commandService;
        this.version = version;
    }

    @Override
    public void execute(CommandSender commandSender, String[] strings) {
        if(strings.length < 1) {
            Log.send(commandSender, "Webstore and Helpdesk for Game Servers");
            Log.send(commandSender, "BungeeCord Plugin - Version " + version);
            Log.send(commandSender, "https://donationstore.net");
            Log.send(commandSender, "Type /ds help for command information");
        } else {
            commandService.execute(new BungeeCordCommandSource(commandSender), strings);
        }
    }

    @Override
    public Iterable<String> onTabComplete(CommandSender commandSender, String[] strings) {
        return commandService.complete(new BungeeCordCommandSource(commandSender), strings);
    }
}
