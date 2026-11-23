package deskpost.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import deskpost.web.dto.Records.PostView;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class PostApiTest {

  @Autowired
  TestRestTemplate http;

  @Test
  void pageRendersAndApiRequiresTheLocalKey() {
    ResponseEntity<String> page = http.getForEntity("/", String.class);
    assertEquals(HttpStatus.OK, page.getStatusCode());
    assertTrue(page.getBody().contains("LinkedinFeedpost"));
    assertTrue(page.getBody().contains("test-token-value-123"));

    ResponseEntity<String> denied = http.getForEntity("/api/posts", String.class);
    assertEquals(HttpStatus.UNAUTHORIZED, denied.getStatusCode());
  }

  @Test
  void draftsRoundTripAndReadyRejectsAnOverlongPost() {
    ResponseEntity<PostView> created = http.exchange(
        "/api/posts",
        HttpMethod.POST,
        json(Map.of(
            "title", "Ship the draft",
            "hook", "Start here.",
            "body", "Then write the rest.",
            "hashtags", "#build",
            "status", "DRAFT")),
        PostView.class);
    assertEquals(HttpStatus.CREATED, created.getStatusCode());
    PostView post = created.getBody();
    assertEquals("Start here.\n\nThen write the rest.\n\n#build", post.composed());
    assertFalse(post.overLimit());

    ResponseEntity<String> ready = http.exchange(
        "/api/posts/" + post.id(),
        HttpMethod.PUT,
        json(Map.of(
            "title", "Ship the draft",
            "hook", "x".repeat(600),
            "body", "y".repeat(2500),
            "hashtags", "#build",
            "status", "READY")),
        String.class);
    assertEquals(HttpStatus.BAD_REQUEST, ready.getStatusCode());
    assertTrue(ready.getBody().contains("3,000"));

    ResponseEntity<PostView> duplicate = http.exchange(
        "/api/posts/" + post.id() + "/duplicate",
        HttpMethod.POST,
        new HttpEntity<>(headers()),
        PostView.class);
    assertEquals(HttpStatus.CREATED, duplicate.getStatusCode());
    assertEquals("Copy of Ship the draft", duplicate.getBody().title());

    ResponseEntity<Void> deleted = http.exchange(
        "/api/posts/" + duplicate.getBody().id(),
        HttpMethod.DELETE,
        new HttpEntity<>(headers()),
        Void.class);
    assertEquals(HttpStatus.NO_CONTENT, deleted.getStatusCode());
  }

  @Test
  void inboxAcceptsOnlyLinkedInUrls() {
    ResponseEntity<String> rejected = http.exchange(
        "/api/inbox",
        HttpMethod.POST,
        json(Map.of(
            "title", "Elsewhere",
            "body", "Not a LinkedIn post",
            "sourceUrl", "https://example.com/post")),
        String.class);
    assertEquals(HttpStatus.BAD_REQUEST, rejected.getStatusCode());

    ResponseEntity<PostView> saved = http.exchange(
        "/api/inbox",
        HttpMethod.POST,
        json(Map.of(
            "title", "A note | LinkedIn",
            "body", "Captured from the open tab.",
            "sourceUrl", "https://www.linkedin.com/feed/update/urn:li:activity:1")),
        PostView.class);
    assertEquals(HttpStatus.CREATED, saved.getStatusCode());
    assertEquals("A note", saved.getBody().title());
    assertEquals("EXTENSION", saved.getBody().source());
    assertEquals("https://www.linkedin.com/feed/update/urn:li:activity:1", saved.getBody().sourceUrl());
  }

  @Test
  void pdfImportCreatesADraft() throws Exception {
    byte[] pdf = onePage("A short title", "Body from the pdf");
    HttpHeaders headers = headers();
    headers.setContentType(MediaType.MULTIPART_FORM_DATA);
    MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
    body.add("file", new ByteArrayResource(pdf) {
      @Override
      public String getFilename() {
        return "Linedin Post.pdf";
      }
    });
    ResponseEntity<PostView> imported = http.exchange(
        "/api/import/pdf",
        HttpMethod.POST,
        new HttpEntity<>(body, headers),
        PostView.class);
    assertEquals(HttpStatus.CREATED, imported.getStatusCode());
    assertEquals("PDF", imported.getBody().source());
    assertTrue(imported.getBody().body().contains("Body from the pdf")
        || imported.getBody().title().contains("short title")
        || imported.getBody().body().contains("short title"));
  }

  private HttpEntity<Map<String, Object>> json(Map<String, Object> payload) {
    return new HttpEntity<>(payload, headers());
  }

  private HttpHeaders headers() {
    HttpHeaders headers = new HttpHeaders();
    headers.set("X-Deskpost-Token", "test-token-value-123");
    headers.setContentType(MediaType.APPLICATION_JSON);
    return headers;
  }

  private static byte[] onePage(String line, String second) throws Exception {
    try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      PDPage page = new PDPage();
      document.addPage(page);
      try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
        stream.beginText();
        stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
        stream.newLineAtOffset(72, 720);
        stream.showText(line);
        stream.newLineAtOffset(0, -24);
        stream.showText(second);
        stream.endText();
      }
      document.save(out);
      return out.toByteArray();
    }
  }
}
