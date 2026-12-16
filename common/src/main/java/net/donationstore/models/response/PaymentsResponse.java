package net.donationstore.models.response;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import net.donationstore.models.Command;
import net.donationstore.models.MalformedToNullDeserializer;
import net.donationstore.models.Meta;
import net.donationstore.models.Variable;

import java.util.ArrayList;
import java.util.List;

public class PaymentsResponse {
    @JsonDeserialize(using = MalformedToNullDeserializer.class)
    public Meta meta;

    @JsonDeserialize(contentUsing = MalformedToNullDeserializer.class)
    public List<Command> commands;

    @JsonDeserialize(contentUsing = MalformedToNullDeserializer.class)
    public List<Variable> variables;

    public PaymentsResponse() {
        commands = new ArrayList<>();
        meta = new Meta();
        variables = new ArrayList<>();
    }
}
