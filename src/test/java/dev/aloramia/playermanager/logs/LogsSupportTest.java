package dev.aloramia.playermanager.logs;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LogsSupportTest {

    @Test
    void parseTypeAcceptsKnownIdsAndAliases() {
        assertEquals(LogsSupport.LogType.BLOCKS, LogsSupport.parseType("blocks"));
        assertEquals(LogsSupport.LogType.BLOCKS, LogsSupport.parseType(" Block "));
        assertEquals(LogsSupport.LogType.CONTAINERS, LogsSupport.parseType("containers"));
        assertEquals(LogsSupport.LogType.CONTAINERS, LogsSupport.parseType("chests"));
        assertEquals(LogsSupport.LogType.ITEMS, LogsSupport.parseType("items"));
        assertEquals(LogsSupport.LogType.INVENTORY, LogsSupport.parseType("inventory"));
        assertEquals(LogsSupport.LogType.COMMANDS, LogsSupport.parseType("commands"));
        assertEquals(LogsSupport.LogType.CHAT, LogsSupport.parseType("chat"));
        assertEquals(LogsSupport.LogType.SESSIONS, LogsSupport.parseType("sessions"));
        assertEquals(LogsSupport.LogType.SESSIONS, LogsSupport.parseType("logins"));
    }

    @Test
    void parseTypeRejectsUnknownAndNull() {
        assertNull(LogsSupport.parseType("kills")); // not supported: no typed API in CoreProtect v24
        assertNull(LogsSupport.parseType("everything"));
        assertNull(LogsSupport.parseType(""));
        assertNull(LogsSupport.parseType(null));
    }

    @Test
    void clampHoursRespectsBounds() {
        assertEquals(24, LogsSupport.clampHours(null, 24, 168));
        assertEquals(1, LogsSupport.clampHours(-5, 24, 168));
        assertEquals(168, LogsSupport.clampHours(9999, 24, 168));
        assertEquals(6, LogsSupport.clampHours(6, 24, 168));
    }

    @Test
    void lookbackSecondsConvertsHours() {
        assertEquals(3600, LogsSupport.lookbackSeconds(1));
        assertEquals(86_400, LogsSupport.lookbackSeconds(24));
        assertEquals(604_800, LogsSupport.lookbackSeconds(168));
    }

    @Test
    void toMillisNormalizesSecondsAndMillis() {
        assertEquals(1_700_000_000_000L, LogsSupport.toMillis(1_700_000_000L));
        assertEquals(1_700_000_000_000L, LogsSupport.toMillis(1_700_000_000_000L));
        assertEquals(0, LogsSupport.toMillis(-1));
    }

    @Test
    void csvEscapesAccordingToRfc4180() {
        assertEquals("plain", LogsSupport.csv("plain"));
        assertEquals("\"a,b\"", LogsSupport.csv("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", LogsSupport.csv("say \"hi\""));
        assertEquals("\"line1\nline2\"", LogsSupport.csv("line1\nline2"));
        assertEquals("", LogsSupport.csv(null));
    }

    @Test
    void toCsvEmitsHeaderAndRow() {
        LogsSupport.LogEntry entry = new LogsSupport.LogEntry(
                Instant.parse("2026-12-31T12:00:00Z").toEpochMilli(),
                "Notch", "BREAK", "world", 10, 64, -30, "stone", true);
        String csv = LogsSupport.toCsv(List.of(entry));
        String[] lines = csv.split("\n");
        assertEquals("time,player,action,world,x,y,z,rolled_back,detail", lines[0]);
        assertEquals("2026-12-31T12:00:00Z,Notch,BREAK,world,10,64,-30,true,stone", lines[1]);
    }
}
