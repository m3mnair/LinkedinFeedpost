package deskpost.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Opens For you in a Chrome tab when Chrome is already running. */
public final class ChromeOpen {

  public enum Plan {
    /** Deskpost's Chrome is up. Add a tab in that window. */
    TAB_IN_OURS,
    /** Some other Chrome is already running. Hand it a tab and do not start a second window. */
    TAB_IN_RUNNING,
    /** Nothing is open, so Chrome has to start in a window. */
    NEW_WINDOW
  }

  private ChromeOpen() {}

  public static Plan plan(boolean oursOpen, boolean chromeAlreadyRunning) {
    if (oursOpen) {
      return Plan.TAB_IN_OURS;
    }
    if (chromeAlreadyRunning) {
      return Plan.TAB_IN_RUNNING;
    }
    return Plan.NEW_WINDOW;
  }

  public static boolean running() {
    String os = osName();
    List<String> command;
    if (os.contains("win")) {
      command = List.of("tasklist", "/FI", "IMAGENAME eq chrome.exe", "/NH");
    } else if (os.contains("mac")) {
      command = List.of("pgrep", "-x", "Google Chrome");
    } else {
      command = List.of("pgrep", "-x", "chrome");
    }
    try {
      Process process = new ProcessBuilder(command)
          .redirectError(ProcessBuilder.Redirect.DISCARD)
          .start();
      boolean finished = process.waitFor(3, TimeUnit.SECONDS);
      if (!finished) {
        process.destroyForcibly();
        return false;
      }
      String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      if (os.contains("win")) {
        return output.toLowerCase().contains("chrome.exe");
      }
      return process.exitValue() == 0;
    } catch (IOException exception) {
      return false;
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  public static void openTab(String url) throws IOException {
    List<String> command = tabCommand(osName(), chromeProgram(), url);
    Process process = new ProcessBuilder(command)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
    try {
      if (!process.waitFor(8, TimeUnit.SECONDS)) {
        process.destroy();
      }
    } catch (InterruptedException exception) {
      process.destroy();
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted while opening the Chrome tab.", exception);
    }
  }

  static List<String> tabCommand(String os, String program, String url) {
    String name = os == null ? "" : os.toLowerCase();
    if (name.contains("mac")) {
      return List.of("open", "-a", program, url);
    }
    return List.of(program, "--new-tab", url);
  }

  private static String osName() {
    return System.getProperty("os.name", "").toLowerCase();
  }

  private static String chromeProgram() {
    String os = osName();
    if (os.contains("mac")) {
      return "Google Chrome";
    }
    if (os.contains("win")) {
      String found = windowsChrome();
      return found == null ? "chrome" : found;
    }
    for (String name : List.of("google-chrome", "google-chrome-stable", "chromium", "chromium-browser")) {
      if (onPath(name)) {
        return name;
      }
    }
    return "google-chrome";
  }

  private static String windowsChrome() {
    List<Path> candidates = new ArrayList<>();
    String programFiles = System.getenv("PROGRAMFILES");
    String localAppData = System.getenv("LOCALAPPDATA");
    if (programFiles != null) {
      candidates.add(Path.of(programFiles, "Google", "Chrome", "Application", "chrome.exe"));
    }
    if (localAppData != null) {
      candidates.add(Path.of(localAppData, "Google", "Chrome", "Application", "chrome.exe"));
    }
    for (Path candidate : candidates) {
      if (Files.isRegularFile(candidate)) {
        return candidate.toString();
      }
    }
    return null;
  }

  private static boolean onPath(String name) {
    String path = System.getenv("PATH");
    if (path == null || path.isBlank()) {
      return false;
    }
    for (String dir : path.split(":")) {
      if (Files.isExecutable(Path.of(dir, name))) {
        return true;
      }
    }
    return false;
  }
}
