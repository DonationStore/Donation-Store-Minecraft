package net.donationstore.models;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import net.donationstore.models.response.PackageResponse;

import java.util.List;

public class Command {
    /** See {@link WebstoreId} */
    public String id;

    public String command;

    public String uuid;

    @JsonProperty("require_online")
    public boolean requireOnline;

    public String server;

    public String amount;

    public String username;

    @JsonProperty("package")
    @JsonDeserialize(using = MalformedToNullDeserializer.class)
    public PackageResponse packageResponse;

    /** The choices for the package of this command. Null when the webstore only sends the list of the payment. */
    @JsonDeserialize(contentUsing = MalformedToNullDeserializer.class)
    public List<Variable> variables;
}
