package net.donationstore.bukkit.command;

import net.donationstore.bukkit.DonationStorePlugin;
import net.donationstore.commands.Command;
import net.donationstore.commands.CommandSource;
import net.donationstore.enums.CommandType;

import java.util.Collections;
import java.util.List;

public class ReloadCommand extends Command {

    private final DonationStorePlugin plugin;

    public ReloadCommand(DonationStorePlugin plugin) {
        super("reload", "Reloads config.yml", "donationstore.admin", CommandType.ANY);
        this.plugin = plugin;
    }

    @Override
    public boolean usesWebstore() {
        return false;
    }

    @Override
    public Call prepare(CommandSource source, List<String> arguments) {
        return client -> {
            plugin.reload();
            return Collections.singletonList("Reloaded config.yml.");
        };
    }
}
