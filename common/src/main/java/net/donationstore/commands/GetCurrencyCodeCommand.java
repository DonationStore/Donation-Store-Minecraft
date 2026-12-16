package net.donationstore.commands;

import net.donationstore.enums.CommandType;
import net.donationstore.enums.HttpMethod;
import net.donationstore.models.request.CurrencyCodeRequest;
import net.donationstore.models.response.CurrencyCodeResponse;

import java.util.Collections;
import java.util.List;

public class GetCurrencyCodeCommand extends Command {

    public GetCurrencyCodeCommand() {
        super("code", "Generates a virtual currency code", "donationstore.code", CommandType.PLAYER);
    }

    @Override
    public Call prepare(CommandSource source, List<String> arguments) {
        CurrencyCodeRequest request = new CurrencyCodeRequest().setUuid(source.getPlayerId().toString());

        return client -> {
            CurrencyCodeResponse response = client.sendRequest(
                    client.buildDefaultRequest("currency/code/generate", HttpMethod.POST, request), CurrencyCodeResponse.class).getBody();

            return Collections.singletonList(String.format("Currency Code: %s", response.getCode()));
        };
    }
}
