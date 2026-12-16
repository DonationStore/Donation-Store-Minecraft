package net.donationstore.commands;

import net.donationstore.enums.CommandType;
import net.donationstore.enums.HttpMethod;
import net.donationstore.exception.InvalidCommandUseException;
import net.donationstore.models.request.GiveCurrencyRequest;
import net.donationstore.models.response.GiveCurrencyResponse;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

public class GiveCurrencyCommand extends Command {

    public GiveCurrencyCommand() {
        super("currency", "Gives that player that amount of that currency", "donationstore.currency", CommandType.ANY,
                "player", "currency-code", "amount");
    }

    @Override
    public Call prepare(CommandSource source, List<String> arguments) {
        GiveCurrencyRequest request = new GiveCurrencyRequest()
                .setUsername(arguments.get(0))
                .setCurrencyCode(arguments.get(1))
                .setAmount(parseAmount(arguments.get(2)));

        return client -> {
            GiveCurrencyResponse response = client.sendRequest(
                    client.buildDefaultRequest("currency/give", HttpMethod.POST, request), GiveCurrencyResponse.class).getBody();

            return Collections.singletonList(response.getMessage());
        };
    }

    private static String parseAmount(String amount) {
        try {
            new BigDecimal(amount);
            return amount;
        } catch (NumberFormatException exception) {
            throw new InvalidCommandUseException(Collections.singletonList("The amount must be a number."));
        }
    }
}
