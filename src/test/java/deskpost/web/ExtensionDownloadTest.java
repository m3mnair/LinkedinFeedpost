package deskpost.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
  void pagesOfferADownloadButtonForEveryRelease() {
    ResponseEntity<String> drafts = http.getForEntity("/", String.class);
    assertEquals(HttpStatus.OK, drafts.getStatusCode());
    assertTrue(drafts.getBody().contains("Download extension 1.1.0"));
    assertTrue(drafts.getBody().contains("Download extension 1.0.0"));
    assertTrue(drafts.getBody().contains("deskpost-extension-1.1.0.zip"));
    assertTrue(drafts.getBody().contains("deskpost-extension-1.0.0.zip"));
    assertTrue(drafts.getBody().contains("Version 1.1.0"));

    ResponseEntity<String> feed = http.getForEntity("/feed", String.class);
    assertEquals(HttpStatus.OK, feed.getStatusCode());
    assertTrue(feed.getBody().contains("Download extension 1.1.0"));
    assertTrue(feed.getBody().contains("Version 1.1.0"));
  }

  @Test
  void eachReleaseDownloadsAZipStampedWithThatVersion() throws Exception {
    assertZip("1.1.0");
    assertZip("1.0.0");

    ResponseEntity<String> missing = http.getForEntity("/extension/deskpost-extension-9.9.9.zip", String.class);
    assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
  }

  private void assertZip(String version) throws Exception {
    ResponseEntity<byte[]> response = http.getForEntity("/extension/deskpost-extension-" + version + ".zip", byte[].class);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(MediaType.parseMediaType("application/zip"), response.getHeaders().getContentType());
    assertTrue(response.getHeaders().getContentDisposition().getFilename().equals("deskpost-extension-" + version + ".zip"));

    Set<String> names = new HashSet<>();
    String manifest = null;
    String notes = null;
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
        entry = zip.getNextEntry();
      }
    }
    assertTrue(names.containsAll(Set.of("manifest.json", "popup.js", "options.html", "icon128.png", "INSTALL.txt")));
    JsonNode tree = mapper.readTree(manifest);
    assertEquals(version, tree.path("version").asText());
    assertEquals("Deskpost", tree.path("name").asText());
    assertTrue(notes.contains("version " + version));
  }
}
