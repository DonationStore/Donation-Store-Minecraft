package net.donationstore.service;

import net.donationstore.commands.Command;
import net.donationstore.commands.CommandSource;
import net.donationstore.enums.CommandType;

import java.util.List;
import java.util.function.Supplier;

/**
 * A /ds subcommand which shows or changes the settings. It also works before the plugin is connected to a webstore.
 */
class SettingsCommand extends Command {

    private final Supplier<List<String>> action;

    SettingsCommand(String name, String description, CommandType commandType, Supplier<List<String>> action) {
        super(name, description, "donationstore.admin", commandType);
        this.action = action;
    }

    @Override
    public boolean usesWebstore() {
        return false;
    }

    @Override
    public Call prepare(CommandSource source, List<String> arguments) {
        return client -> action.get();
    }
}
