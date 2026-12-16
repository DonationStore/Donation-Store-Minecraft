package net.donationstore.commands;

import net.donationstore.enums.CommandType;
import net.donationstore.enums.HttpMethod;
import net.donationstore.models.request.CurrencyBalanceRequest;
import net.donationstore.models.response.CurrencyBalanceResponse;

import java.util.ArrayList;
import java.util.List;

public class GetCurrencyBalancesCommand extends Command {

    public GetCurrencyBalancesCommand() {
        super("balance", "Gets your virtual currency balances", "donationstore.balance", CommandType.PLAYER);
    }

    @Override
    public Call prepare(CommandSource source, List<String> arguments) {
        CurrencyBalanceRequest request = new CurrencyBalanceRequest().setUuid(source.getPlayerId().toString());

        return client -> {
            CurrencyBalanceResponse response = client.sendRequest(
                    client.buildDefaultRequest("currency/balances", HttpMethod.POST, request), CurrencyBalanceResponse.class).getBody();

            List<String> messages = new ArrayList<>();
            response.getBalances().forEach((currency, balance) -> messages.add(String.format("%s: %s", currency, balance)));
            return messages;
        };
    }
}
