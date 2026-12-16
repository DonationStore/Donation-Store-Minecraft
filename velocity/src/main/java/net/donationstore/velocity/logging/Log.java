package net.donationstore.velocity.logging;

import com.velocitypowered.api.command.CommandSource;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

public class Log {

    public static void send(CommandSource sender, String log) {
        sender.sendMessage(Component.text("[Donation Store]", NamedTextColor.GREEN)
                .append(Component.text(String.format(": %s", log), NamedTextColor.WHITE)));
    }
}
