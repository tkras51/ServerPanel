package me.thomas.serverpanel.process;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts the handful of facts the panel cares about from a vanilla/Paper console line.
 * Everything else is passed straight through to the console view.
 */
final class LogParser {

    private static final Pattern JOINED = Pattern.compile("\\b([A-Za-z0-9_]{1,16}) joined the game");
    private static final Pattern LEFT = Pattern.compile("\\b([A-Za-z0-9_]{1,16}) left the game");
    private static final Pattern TPS = Pattern.compile("TPS from last 1m, 5m, 15m: ([0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern LIST = Pattern.compile("There are (\\d+) of a max of (\\d+) players online");
    private static final Pattern DONE = Pattern.compile("Done \\([0-9.]+s\\)!");

    private LogParser() {
    }

    record LogEvent(boolean joined, boolean left, boolean ready, Integer maxPlayers, Double tps) {
    }

    static Optional<LogEvent> parse(String line) {
        if (line == null || line.isBlank()) {
            return Optional.empty();
        }
        // Chat is not an event: a player typing "joined the game" must not move the counter.
        String message = line;
        int marker = line.indexOf("]: ");
        if (marker >= 0) {
            message = line.substring(marker + 3);
        }
        if (message.startsWith("<")) {
            return Optional.empty();
        }
        line = message;
        if (DONE.matcher(line).find()) {
            return Optional.of(new LogEvent(false, false, true, null, null));
        }
        Matcher joined = JOINED.matcher(line);
        if (joined.find()) {
            return Optional.of(new LogEvent(true, false, false, null, null));
        }
        Matcher left = LEFT.matcher(line);
        if (left.find()) {
            return Optional.of(new LogEvent(false, true, false, null, null));
        }
        Matcher list = LIST.matcher(line);
        if (list.find()) {
            return Optional.of(new LogEvent(false, false, false, Integer.parseInt(list.group(2)), null));
        }
        Matcher tps = TPS.matcher(line);
        if (tps.find()) {
            return Optional.of(new LogEvent(false, false, false, null, Double.parseDouble(tps.group(1))));
        }
        return Optional.empty();
    }
}
