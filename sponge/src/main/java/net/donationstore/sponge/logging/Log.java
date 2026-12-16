package net.donationstore.sponge.logging;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;

import java.util.List;

public class Log {

    public static void send(Audience sender, String log) {
        if (sender instanceof ServerPlayer) {
            sender.sendMessage(Component.text("[Donation Store]", NamedTextColor.GREEN)
                    .append(Component.text(String.format(": %s", log), NamedTextColor.WHITE)));
        } else {
            Log.toConsole(String.format("[Donation Store]: %s", log));
        }
    }

    public static void toConsole(String log) {
        System.out.println(String.format("[Donation Store]: %s", log));
    }

    public static void displayLogs(Audience sender, List<String> logs) {
        for(String log: logs) {
            Log.send(sender, log);
        }
    }

}
