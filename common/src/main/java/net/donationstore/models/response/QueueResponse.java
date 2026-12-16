package net.donationstore.models.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import net.donationstore.models.MalformedToNullDeserializer;

import java.util.ArrayList;

public class QueueResponse {

    @JsonDeserialize(using = MalformedToNullDeserializer.class)
    public WebstoreResponse webstore;

    @JsonProperty("payments")
    @JsonDeserialize(contentUsing = MalformedToNullDeserializer.class)
    public ArrayList<PaymentsResponse> payments;

    public QueueResponse() {
        payments = new ArrayList<>();
    }
}
