import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FanCommandLogTest {
    @Test
    void readerGetsOnlyNewCommandsAndOldOnesExpire() throws Exception {
        long now = 1_800_000_000_000L;
        long old = now - FanCommandLog.RETENTION_MILLIS - 1;
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            FanCommandLog.ensureTable(conn);
            FanCommandLog.ensureTable(conn);
            FanCommandLog.insert(conn, new FanCommandLog.FanCommand(old, 2, 3, "Shower boost", true));
            FanCommandLog.insert(conn, new FanCommandLog.FanCommand(now, -1, 1, "Normal + \"Heat-loss guard\"", false));

            assertEquals("{\"latest\":" + now + ",\"commands\":[{\"id\":" + now + ",\"at\":" + now
                    + ",\"from\":null,\"to\":1,\"reason\":\"Normal + \\\"Heat-loss guard\\\"\",\"ok\":false}]}",
                    FanCommandLog.json(conn, old));

            assertEquals(1, FanCommandLog.deleteExpired(conn, now));
            assertEquals("{\"latest\":" + now + ",\"commands\":[]}", FanCommandLog.json(conn, now));
        }
    }

    @Test
    void idsKeepGoingUpAfterARestartAClockStepAndARestoredBackup(@TempDir Path dir) throws Exception {
        long t = 1_800_000_000_000L;
        Path db = dir.resolve("genvex.db");
        Path backup = dir.resolve("backup.db");
        String url = "jdbc:sqlite:" + db;
        try (Connection conn = DriverManager.getConnection(url)) {
            FanCommandLog.ensureTable(conn);
            FanCommandLog.insert(conn, new FanCommandLog.FanCommand(t, 1, 2, "High humidity", true));
        }
        Files.copy(db, backup);
        // A service restart opens the same file again.
        try (Connection conn = DriverManager.getConnection(url)) {
            FanCommandLog.ensureTable(conn);
            FanCommandLog.insert(conn, new FanCommandLog.FanCommand(t, 2, 3, "Shower boost", true));
            FanCommandLog.insert(conn, new FanCommandLog.FanCommand(t - 60_000, 3, 1, "Normal", true));
            assertEquals(t + 2, latest(conn));
        }
        // The reader saw up to t + 2. Then the backup comes back and a new command is written.
        Files.copy(backup, db, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        try (Connection conn = DriverManager.getConnection(url)) {
            FanCommandLog.ensureTable(conn);
            assertEquals(t, latest(conn));
            FanCommandLog.insert(conn, new FanCommandLog.FanCommand(t + 120_000, 1, 2, "Evening cooling", true));
            assertEquals("{\"latest\":" + (t + 120_000) + ",\"commands\":[{\"id\":" + (t + 120_000) + ",\"at\":"
                    + (t + 120_000) + ",\"from\":1,\"to\":2,\"reason\":\"Evening cooling\",\"ok\":true}]}",
                    FanCommandLog.json(conn, t + 2));
        }
    }

    @Test
    void afterIsReadFromTheQuery() {
        String[][] cases = {
                {null, "0"}, {"", "0"}, {"after=0", "0"}, {"after=1800000000000", "1800000000000"},
                {"x=1&after=7", "7"}, {"after=-5", "0"}, {"after=", "-1"}, {"after=abc", "-1"},
                {"after=1.5", "-1"}, {"after=99999999999999999999", "-1"},
        };
        for (String[] c : cases) {
            assertEquals(Long.parseLong(c[1]), FanCommandLog.parseAfter(c[0]), String.valueOf(c[0]));
        }
    }

    private static long latest(Connection conn) throws Exception {
        String json = FanCommandLog.json(conn, Long.MAX_VALUE);
        return Long.parseLong(json.substring("{\"latest\":".length(), json.indexOf(',')));
    }
}
