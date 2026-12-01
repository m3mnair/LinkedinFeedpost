package deskpost.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ExtensionDownloadTest {

  @Autowired
  TestRestTemplate http;

  @Autowired
  ObjectMapper mapper;

  @Test
  void pagesOfferOnlyTheCurrentExtension() {
    ResponseEntity<String> drafts = http.getForEntity("/", String.class);
    assertEquals(HttpStatus.OK, drafts.getStatusCode());
    assertTrue(drafts.getBody().contains("Download LinkedinFeedpost 1.21.0"));
    assertFalse(drafts.getBody().contains("Download extension 1.2.0"));
    assertFalse(drafts.getBody().contains("Download extension 1.0.0"));
    assertTrue(drafts.getBody().contains("LinkedinFeedpost-1.21.0.zip"));
    assertFalse(drafts.getBody().contains("deskpost-extension"));
    assertTrue(drafts.getBody().contains("Version 1.21.0"));

    ResponseEntity<String> feed = http.getForEntity("/feed", String.class);
    assertEquals(HttpStatus.OK, feed.getStatusCode());
    assertTrue(feed.getBody().contains("Download LinkedinFeedpost 1.21.0"));
    assertTrue(feed.getBody().contains("LinkedinFeedpost-1.21.0.zip"));
    assertFalse(feed.getBody().contains("deskpost-extension"));
    assertFalse(feed.getBody().contains("Download extension 1.2.0"));
    assertTrue(feed.getBody().contains("Version 1.21.0"));
    assertTrue(feed.getBody().contains("/js/feed.js?v=1.21.0"));
    assertTrue(feed.getBody().contains("/css/app.css?v=1.21.0"));
    assertTrue(feed.getBody().contains("Checking whether the extension is connected."));
    assertTrue(feed.getBody().contains("Capture log"));
    assertTrue(feed.getBody().contains("data/capture.log"));
    assertTrue(feed.getBody().contains("Start capture"));
    assertTrue(feed.getBody().contains("new tab"));
    assertTrue(feed.getBody().contains("Open Chrome in"));
    assertTrue(feed.getBody().contains(">Server</option>"));
    assertTrue(feed.getBody().contains(">This browser</option>"));
    assertTrue(feed.getBody().contains("nnpmoebhbdllhjacmlmaccgegbgogafh"));
    assertTrue(feed.getBody().contains("Saved posts"));

    ResponseEntity<String> saved = http.getForEntity("/saved", String.class);
    assertEquals(HttpStatus.OK, saved.getStatusCode());
    assertTrue(saved.getBody().contains("Saved posts"));
    assertTrue(saved.getBody().contains("Saved items"));
    assertTrue(saved.getBody().contains("Saved posts and articles"));
    assertTrue(saved.getBody().contains("three dots"));
    assertTrue(saved.getBody().contains("Version 1.21.0"));
    assertTrue(saved.getBody().contains("/js/feed.js?v=1.21.0"));
  }

  @Test
  void eachReleaseDownloadsAZipStampedWithThatVersion() throws Exception {
    assertZip("1.21.0");

    ResponseEntity<String> older = http.getForEntity("/extension/deskpost-extension-1.2.0.zip", String.class);
    assertEquals(HttpStatus.NOT_FOUND, older.getStatusCode());
    ResponseEntity<String> missing = http.getForEntity("/extension/deskpost-extension-9.9.9.zip", String.class);
    assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
  }

  private void assertZip(String version) throws Exception {
    ResponseEntity<byte[]> response = http.getForEntity("/extension/LinkedinFeedpost-" + version + ".zip", byte[].class);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(MediaType.parseMediaType("application/zip"), response.getHeaders().getContentType());
    assertTrue(response.getHeaders().getContentDisposition().getFilename().equals("LinkedinFeedpost-" + version + ".zip"));

    ResponseEntity<byte[]> alias = http.getForEntity("/extension/deskpost-extension-" + version + ".zip", byte[].class);
    assertEquals(HttpStatus.OK, alias.getStatusCode());
    assertTrue(alias.getHeaders().getContentDisposition().getFilename().equals("LinkedinFeedpost-" + version + ".zip"));

    Set<String> names = new HashSet<>();
    String manifest = null;
    String notes = null;
    String background = "";
    String popup = "";
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(response.getBody()))) {
      var entry = zip.getNextEntry();
      while (entry != null) {
        names.add(entry.getName());
        byte[] bytes = zip.readAllBytes();
        if ("manifest.json".equals(entry.getName())) {
          manifest = new String(bytes);
        }
        if ("INSTALL.txt".equals(entry.getName())) {
          notes = new String(bytes);
        }
        if ("background.js".equals(entry.getName())) {
          background = new String(bytes);
        }
        if ("popup.js".equals(entry.getName())) {
          popup = new String(bytes);
        }
        entry = zip.getNextEntry();
      }
    }
    assertTrue(names.containsAll(Set.of("manifest.json", "popup.js", "content.js", "linkedin-feed.js", "options.html", "icon128.png", "INSTALL.txt")));
    JsonNode tree = mapper.readTree(manifest);
    assertEquals(version, tree.path("version").asText());
    assertEquals("LinkedinFeedpost", tree.path("name").asText());
    assertTrue(notes.contains("version " + version));
    if ("1.21.0".equals(version)) {
      assertEquals("background.js", tree.path("background").path("service_worker").asText());
      assertTrue(tree.path("externally_connectable").path("matches").toString().contains("http://localhost/*"));
      assertTrue(tree.path("content_scripts").toString().contains("content.js"));
      assertTrue(tree.path("content_scripts").toString().contains("linkedin-feed.js"));
      assertTrue(tree.path("content_scripts").toString().contains("MAIN"));
      assertTrue(tree.path("content_scripts").toString().contains("http://*/*"));
      assertTrue(tree.path("host_permissions").toString().contains("http://*/*"));
      assertTrue(tree.path("permissions").toString().contains("alarms"));
      assertEquals("nnpmoebhbdllhjacmlmaccgegbgogafh", extensionId(tree.path("key").asText()));
      assertTrue(background.contains("chrome.tabs.create"));
      assertTrue(background.contains("windowId"));
      assertTrue(background.contains("start-capture"));
      assertTrue(background.contains("feed-full-update"));
      assertTrue(background.contains("Copy link"));
      assertTrue(background.contains("captureVisibleTab"));
      assertTrue(background.contains("setBadgeText"));
      assertTrue(background.contains("Connected to LinkedinFeedpost on this computer."));
      assertTrue(background.contains("/api/feed/log"));
      assertTrue(background.contains("Saved items"));
      assertTrue(background.contains("Saved posts and articles"));
      assertTrue(background.contains("copySavedLink"));
      assertTrue(background.contains("/api/saved"));
      assertTrue(notes.contains("LinkedinFeedpost"));
      assertTrue(background.contains("Not connected."));
      assertTrue(popup.contains("Not connected."));
      assertFalse(background.contains("new-window"));
    }
  }

  private static String extensionId(String key) throws Exception {
    byte[] pub = java.util.Base64.getDecoder().decode(key);
    byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(pub);
    StringBuilder id = new StringBuilder();
    for (int i = 0; i < 16; i++) {
      int value = digest[i] & 0xff;
      id.append((char) ('a' + (value >> 4)));
      id.append((char) ('a' + (value & 0xf)));
    }
    return id.toString();
  }
}
