package net.donationstore.models;

import net.donationstore.enums.WebstoreMode;
import net.donationstore.exception.RejectedCommandException;
import net.donationstore.models.response.PaymentsResponse;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A command from the purchase queue which was checked, and is ready to run from the console.
 */
public class PurchasedCommand {

    // The longest command a command block accepts
    private static final int MAX_COMMAND_LENGTH = 32500;
    private static final int MAX_VALUE_LENGTH = 256;

    private static final Pattern BRACES = Pattern.compile("\\{([^{}]+)}");
    // Tells {username} from the braces of JSON, NBT and colour codes, which are part of the command
    private static final Pattern PLACEHOLDER_NAME = Pattern.compile("\\w[\\w -]*");
    // UUID.fromString also accepts shorter groups
    private static final Pattern UUID_FORMAT = Pattern.compile("\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}");

    public final String id;
    public final String command;
    public final boolean requireOnline;
    /** The player who has to be online. Null unless the command needs one and the webstore is in offline mode. */
    public final String username;
    /** The player who has to be online. Null unless the command needs one and the webstore is in online mode. */
    public final UUID uuid;

    private PurchasedCommand(String id, String command, boolean requireOnline, String username, UUID uuid) {
        this.id = id;
        this.command = command;
        this.requireOnline = requireOnline;
        this.username = username;
        this.uuid = uuid;
    }

    /**
     * Fills in the placeholders. Only the fields which the command uses are checked.
     */
    public static PurchasedCommand from(WebstoreMode mode, PaymentsResponse payment, Command command) throws RejectedCommandException {
        if (!WebstoreId.isValid(command.id)) {
            throw new RejectedCommandException("it has no valid id");
        }
        if (command.requireOnline && mode == WebstoreMode.UNKNOWN) {
            throw new RejectedCommandException("it needs an online player, but the webstore type is missing or unknown");
        }

        String text = fillPlaceholders(payment, command);
        String username = command.requireOnline && mode == WebstoreMode.OFFLINE ? checkUsername(command.username) : null;
        UUID uuid = command.requireOnline && mode == WebstoreMode.ONLINE ? UUID.fromString(checkUuid(command.uuid)) : null;
        return new PurchasedCommand(command.id, text, command.requireOnline, username, uuid);
    }

    private static String fillPlaceholders(PaymentsResponse payment, Command command) throws RejectedCommandException {
        String template = check("command text", command.command, MAX_COMMAND_LENGTH).trim();

        // In one pass, so that a placeholder inside a value is never filled in
        Matcher matcher = BRACES.matcher(template);
        StringBuffer text = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(text, Matcher.quoteReplacement(getValue(matcher.group(1), payment, command)));
        }
        matcher.appendTail(text);

        return check("command text", text.toString(), MAX_COMMAND_LENGTH);
    }

    private static String getValue(String name, PaymentsResponse payment, Command command) throws RejectedCommandException {
        // The list of the payment mixes the choices of all its packages, which can use the same name
        List<Variable> variables = command.variables != null ? command.variables : payment.variables;
        if (variables != null) {
            for (Variable variable : variables) {
                if (variable != null && name.equals(variable.identifier)) {
                    return checkValue(name, variable.choice);
                }
            }
        }

        switch (name) {
            case "username":
                return checkUsername(command.username);
            case "uuid":
                return checkUuid(command.uuid);
            case "transactionId":
                return checkValue(name, payment.meta == null ? null : payment.meta.transactionId);
            case "server":
                return checkValue(name, command.server);
            case "amount":
                return checkValue(name, command.amount);
            case "packageId":
                return checkValue(name, command.packageResponse == null || !WebstoreId.isValid(command.packageResponse.id)
                        ? null : command.packageResponse.id);
            case "packagePrice":
                return checkValue(name, command.packageResponse == null ? null : command.packageResponse.price);
            case "packageName":
                return checkValue(name, command.packageResponse == null ? null : command.packageResponse.name);
            default:
                if (PLACEHOLDER_NAME.matcher(name).matches()) {
                    throw new RejectedCommandException(String.format("nothing is known about its placeholder {%s}", name));
                }
                return "{" + name + "}";
        }
    }

    private static String checkUsername(String username) throws RejectedCommandException {
        // Offline webstores let the buyer type it. A space would add arguments to the command.
        if (checkValue("username", username).chars().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c))) {
            throw new RejectedCommandException("its username contains a space");
        }
        return username;
    }

    private static String checkUuid(String uuid) throws RejectedCommandException {
        if (!UUID_FORMAT.matcher(checkValue("uuid", uuid)).matches()) {
            throw new RejectedCommandException("its uuid is malformed");
        }
        return uuid;
    }

    private static String checkValue(String name, String value) throws RejectedCommandException {
        check(name, value, MAX_VALUE_LENGTH);

        Matcher matcher = BRACES.matcher(value);
        while (matcher.find()) {
            if (PLACEHOLDER_NAME.matcher(matcher.group(1)).matches()) {
                throw new RejectedCommandException(String.format("its %s contains a placeholder", name));
            }
        }
        return value;
    }

    private static String check(String name, String value, int maxLength) throws RejectedCommandException {
        if (value == null || value.trim().isEmpty()) {
            throw new RejectedCommandException(String.format("its %s is missing", name));
        }
        if (value.length() > maxLength) {
            throw new RejectedCommandException(String.format("its %s is longer than %d characters", name, maxLength));
        }
        if (value.chars().anyMatch(PurchasedCommand::isControlOrLineBreak)) {
            throw new RejectedCommandException(String.format("its %s contains a control character or line break", name));
        }
        return value;
    }

    private static boolean isControlOrLineBreak(int character) {
        int type = Character.getType(character);
        return type == Character.CONTROL || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR;
    }
}
