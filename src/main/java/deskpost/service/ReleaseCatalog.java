package deskpost.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import deskpost.config.DeskpostProperties;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Numbered releases. The newest entry matches the version Maven stamps into the app. */
@Component
public class ReleaseCatalog {

  public static final Pattern VERSION = Pattern.compile("\\d+\\.\\d+\\.\\d+");

  private final ObjectMapper mapper;
  private final String version;
  private final List<Release> releases;

  public ReleaseCatalog(DeskpostProperties properties, ObjectMapper mapper) throws IOException {
    this.mapper = mapper;
    this.version = requireVersion(properties.getVersion(), "deskpost.version");
    this.releases = readReleases();
    if (!version.equals(releases.get(0).version())) {
      throw new IllegalStateException(
          "The first release in releases.json is " + releases.get(0).version()
              + " and deskpost.version is " + version + ". They have to match.");
    }
    requireManifest("extension/manifest.json", version);
    for (Release release : releases) {
      if (!release.version().equals(version)) {
        requireManifest("extension-releases/" + release.version() + "/manifest.json", release.version());
      }
    }
  }

  public String version() {
    return version;
  }

  public List<Release> releases() {
    return releases;
  }

  public boolean downloadable(String candidate) {
    if (candidate == null || !VERSION.matcher(candidate).matches()) {
      return false;
    }
    return releases.stream().anyMatch(release -> release.version().equals(candidate));
  }

  private List<Release> readReleases() throws IOException {
    ClassPathResource resource = new ClassPathResource("releases.json");
    if (!resource.exists()) {
      throw new IllegalStateException("releases.json is missing.");
    }
    JsonNode tree;
    try (InputStream input = resource.getInputStream()) {
      tree = mapper.readTree(input);
    }
    if (!tree.isArray() || tree.isEmpty()) {
      throw new IllegalStateException("releases.json needs one entry per release, newest first.");
    }
    List<Release> parsed = new ArrayList<>();
    for (JsonNode node : tree) {
      String number = requireVersion(node.path("version").asText(""), "releases.json");
      String summary = node.path("summary").asText("").trim();
      if (summary.isEmpty()) {
        throw new IllegalStateException("Release " + number + " needs a summary.");
      }
      if (parsed.stream().anyMatch(release -> release.version().equals(number))) {
        throw new IllegalStateException("Release " + number + " is listed twice.");
      }
      parsed.add(new Release(number, summary));
    }
    return List.copyOf(parsed);
  }

  private void requireManifest(String location, String expected) throws IOException {
    ClassPathResource resource = new ClassPathResource(location);
    if (!resource.exists()) {
      throw new IllegalStateException("Missing " + location + " for release " + expected + ".");
    }
    JsonNode tree;
    try (InputStream input = resource.getInputStream()) {
      tree = mapper.readTree(input);
    }
    String found = tree.path("version").asText("");
    if (!expected.equals(found)) {
      throw new IllegalStateException(location + " says " + found + " and should say " + expected + ".");
    }
  }

  static String requireVersion(String value, String source) {
    String trimmed = value == null ? "" : value.trim();
    if (!VERSION.matcher(trimmed).matches()) {
      throw new IllegalStateException(source + " needs a version like 1.2.3.");
    }
    return trimmed;
  }

  public record Release(String version, String summary) {}
}
