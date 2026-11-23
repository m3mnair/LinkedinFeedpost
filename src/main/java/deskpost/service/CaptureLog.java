package deskpost.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.List;
import org.springframework.stereotype.Service;

/** Append-only capture status. The same lines are shown on For you and kept in data/capture.log. */
@Service
public class CaptureLog {

  public static final Path FILE = Path.of("data", "capture.log");

  private static final int MAX = 200;
  private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z");
  private static final ZoneId EASTERN = ZoneId.of("America/New_York");

  private final ArrayDeque<String> lines = new ArrayDeque<>();

  public CaptureLog() {
    try {
      if (Files.isRegularFile(FILE)) {
        List<String> existing = Files.readAllLines(FILE, StandardCharsets.UTF_8);
        int start = Math.max(0, existing.size() - MAX);
        for (int index = start; index < existing.size(); index++) {
          String row = existing.get(index).trim();
          if (!row.isEmpty()) {
            lines.addLast(row);
          }
        }
      }
    } catch (IOException ignored) {
      // A missing or unreadable log still accepts new lines.
    }
  }

  public synchronized void event(String message) {
    String clean = message == null ? "" : message.replaceAll("[\\r\\n]+", " ").trim();
    if (clean.isEmpty()) {
      return;
    }
    if (clean.length() > 400) {
      clean = clean.substring(0, 400);
    }
    String row = ZonedDateTime.now(EASTERN).truncatedTo(ChronoUnit.SECONDS).format(STAMP) + "  " + clean;
    lines.addLast(row);
    while (lines.size() > MAX) {
      lines.removeFirst();
    }
    try {
      Path parent = FILE.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.writeString(
          FILE,
          row + System.lineSeparator(),
          StandardCharsets.UTF_8,
          StandardOpenOption.CREATE,
          StandardOpenOption.APPEND);
    } catch (IOException ignored) {
      // The in-memory lines are still shown on the page.
    }
  }

  public synchronized List<String> recent() {
    return List.copyOf(lines);
  }
}
