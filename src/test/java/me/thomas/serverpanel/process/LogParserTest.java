package me.thomas.serverpanel.process;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogParserTest {

    @Test
    void detectsJoinAndLeave() {
        Optional<LogParser.LogEvent> joined = LogParser.parse("[12:00:00 INFO]: Notch joined the game");
        assertTrue(joined.isPresent());
        assertTrue(joined.get().joined());
        assertFalse(joined.get().left());

        Optional<LogParser.LogEvent> left = LogParser.parse("[12:00:00 INFO]: Notch left the game");
        assertTrue(left.isPresent());
        assertTrue(left.get().left());
    }

    @Test
    void detectsTpsFromPaperSpigotMessage() {
        Optional<LogParser.LogEvent> event = LogParser.parse(
                "[12:00:00 INFO]: TPS from last 1m, 5m, 15m: 19.87, 20.0, 20.0");
        assertTrue(event.isPresent());
        assertEquals(19.87, event.get().tps());
    }

    @Test
    void detectsListOutputAndMaxPlayers() {
        Optional<LogParser.LogEvent> event = LogParser.parse(
                "[12:00:00 INFO]: There are 3 of a max of 20 players online: Notch, Jeb, Steve");
        assertTrue(event.isPresent());
        assertEquals(20, event.get().maxPlayers());
    }

    @Test
    void detectsStartupCompletion() {
        Optional<LogParser.LogEvent> event = LogParser.parse("[12:00:01 INFO]: Done (5.231s)! For help, type \"help\"");
        assertTrue(event.isPresent());
        assertTrue(event.get().ready());
    }

    @Test
    void ignoresUnrelatedLines() {
        assertTrue(LogParser.parse("[12:00:00 INFO]: Preparing spawn area: 12%").isEmpty());
        assertTrue(LogParser.parse("").isEmpty());
    }

    @Test
    void doesNotMistakeChatForAJoin() {
        assertTrue(LogParser.parse("[12:00:00 INFO]: <Notch> I joined the game yesterday").isEmpty());
    }
}
