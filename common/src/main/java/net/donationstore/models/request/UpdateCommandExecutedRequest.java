package net.donationstore.models.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import net.donationstore.models.WebstoreId;

import java.util.ArrayList;

public class UpdateCommandExecutedRequest {
    @JsonProperty("commands")
    @JsonSerialize(contentUsing = WebstoreId.Serializer.class)
    private ArrayList<String> commands;

    public UpdateCommandExecutedRequest() {
        commands = new ArrayList<>();
    }

    public ArrayList<String> getCommands() {
        return commands;
    }

    public UpdateCommandExecutedRequest setCommands(ArrayList<String> commands) {
        this.commands = commands;
        return this;
    }
}
