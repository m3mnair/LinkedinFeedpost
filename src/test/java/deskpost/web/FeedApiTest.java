package deskpost.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import deskpost.web.dto.Records.FeedView;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class FeedApiTest {

  @Autowired
  TestRestTemplate http;

  @Test
  void captureLogKeepsTheStatusLine() {
    String message = "Start capture clicked for the log test.";
    ResponseEntity<String> saved = http.exchange(
        "/api/feed/log",
        HttpMethod.POST,
        json(Map.of("message", message)),
        String.class);
    assertEquals(HttpStatus.OK, saved.getStatusCode());
    assertTrue(saved.getBody().contains(message));
    assertTrue(saved.getBody().contains("data/capture.log"));

    ResponseEntity<String> read = http.exchange("/api/feed/log", HttpMethod.GET, new HttpEntity<>(headers()), String.class);
    assertEquals(HttpStatus.OK, read.getStatusCode());
    assertTrue(read.getBody().contains(message));
  }

  @Test
  void gridStoresASnapshotWithTheLink() {
    String png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";
    ResponseEntity<String> rejected = http.exchange(
        "/api/feed",
        HttpMethod.POST,
        json(Map.of(
            "postUrl", "https://www.linkedin.com/feed/update/urn%3Ali%3Aactivity%3A77/",
            "snapshot", "not-a-png")),
        String.class);
    assertEquals(HttpStatus.BAD_REQUEST, rejected.getStatusCode());

    ResponseEntity<FeedView> created = http.exchange(
        "/api/feed",
        HttpMethod.POST,
        json(Map.of(
            "postUrl", "https://www.linkedin.com/feed/update/urn%3Ali%3Aactivity%3A77/",
            "snapshot", png)),
        FeedView.class);
    assertEquals(HttpStatus.CREATED, created.getStatusCode());
    assertTrue(created.getBody().snapshotReady());

    ResponseEntity<FeedView> bare = http.exchange(
        "/api/feed",
        HttpMethod.POST,
        json(Map.of("postUrl", "https://www.linkedin.com/feed/update/urn%3Ali%3Aactivity%3A88/")),
        FeedView.class);
    assertEquals(HttpStatus.CREATED, bare.getStatusCode());
    assertTrue(!bare.getBody().snapshotReady());

    ResponseEntity<FeedView> filled = http.exchange(
        "/api/feed",
        HttpMethod.POST,
        json(Map.of(
            "postUrl", "https://www.linkedin.com/feed/update/urn%3Ali%3Aactivity%3A88/",
            "snapshot", png)),
        FeedView.class);
    assertEquals(HttpStatus.CREATED, filled.getStatusCode());
    assertTrue(filled.getBody().snapshotReady());
  }

  @Test
  void gridStoresAPastedLinkAndExportsCheckedRows() {
    ResponseEntity<String> rejected = http.exchange(
        "/api/feed",
        HttpMethod.POST,
        json(Map.of("postUrl", "https://example.com/post")),
        String.class);
    assertEquals(HttpStatus.BAD_REQUEST, rejected.getStatusCode());

    ResponseEntity<FeedView> created = http.exchange(
        "/api/feed",
        HttpMethod.POST,
        json(Map.of("postUrl", "Copied from the menu https://lnkd.in/p/eZVfv4aH")),
        FeedView.class);
    assertEquals(HttpStatus.CREATED, created.getStatusCode());
    assertEquals("https://lnkd.in/p/eZVfv4aH", created.getBody().postUrl());

    ResponseEntity<String> duplicate = http.exchange(
        "/api/feed",
        HttpMethod.POST,
        json(Map.of("postUrl", "https://lnkd.in/p/eZVfv4aH")),
        String.class);
    assertEquals(HttpStatus.CONFLICT, duplicate.getStatusCode());

    ResponseEntity<String> csv = http.exchange(
        "/api/feed/export.csv?id=" + created.getBody().id(),
        HttpMethod.GET,
        new HttpEntity<>(headers()),
        String.class);
    assertEquals(HttpStatus.OK, csv.getStatusCode());
    assertTrue(csv.getBody().contains("URL Post"));
    assertTrue(csv.getBody().contains("https://lnkd.in/p/eZVfv4aH"));

    ResponseEntity<Void> deleted = http.exchange(
        "/api/feed/delete",
        HttpMethod.POST,
        json(Map.of("ids", List.of(created.getBody().id()))),
        Void.class);
    assertEquals(HttpStatus.NO_CONTENT, deleted.getStatusCode());

    ResponseEntity<List<FeedView>> remaining = http.exchange(
        "/api/feed",
        HttpMethod.GET,
        new HttpEntity<>(headers()),
        new ParameterizedTypeReference<>() {});
    assertEquals(HttpStatus.OK, remaining.getStatusCode());
    assertTrue(remaining.getBody().stream().noneMatch(row -> row.id() == created.getBody().id()));
  }

  @Test
  void savedGridStaysSeparateFromForYou() {
    ResponseEntity<FeedView> pulse = http.exchange(
        "/api/saved",
        HttpMethod.POST,
        json(Map.of("postUrl", "https://www.linkedin.com/pulse/saved-article-example")),
        FeedView.class);
    assertEquals(HttpStatus.CREATED, pulse.getStatusCode());

    ResponseEntity<FeedView> article = http.exchange(
        "/api/saved",
        HttpMethod.POST,
        json(Map.of("postUrl", "Copy link https://example.com/article-from-saved")),
        FeedView.class);
    assertEquals(HttpStatus.CREATED, article.getStatusCode());
    assertEquals("https://example.com/article-from-saved", article.getBody().postUrl());

    ResponseEntity<List<FeedView>> feed = http.exchange(
        "/api/feed",
        HttpMethod.GET,
        new HttpEntity<>(headers()),
        new ParameterizedTypeReference<>() {});
    assertEquals(HttpStatus.OK, feed.getStatusCode());
    assertTrue(feed.getBody().stream().noneMatch(row -> row.postUrl().contains("example.com")));
    assertTrue(feed.getBody().stream().noneMatch(row -> row.postUrl().contains("saved-article-example")));

    ResponseEntity<String> duplicate = http.exchange(
        "/api/saved",
        HttpMethod.POST,
        json(Map.of("postUrl", "https://example.com/article-from-saved")),
        String.class);
    assertEquals(HttpStatus.CONFLICT, duplicate.getStatusCode());

    ResponseEntity<String> rejected = http.exchange(
        "/api/saved",
        HttpMethod.POST,
        json(Map.of("postUrl", "not a link")),
        String.class);
    assertEquals(HttpStatus.BAD_REQUEST, rejected.getStatusCode());
  }

  @Test
  void collectionStaysOffWhenTheBrowserIsDisabled() {
    ResponseEntity<String> response = http.exchange(
        "/api/feed/collect",
        HttpMethod.POST,
        new HttpEntity<>(headers()),
        String.class);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());

    ResponseEntity<String> open = http.exchange(
        "/api/feed/open",
        HttpMethod.POST,
        new HttpEntity<>(headers()),
        String.class);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, open.getStatusCode());

    ResponseEntity<String> saved = http.exchange(
        "/api/saved/collect",
        HttpMethod.POST,
        new HttpEntity<>(headers()),
        String.class);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, saved.getStatusCode());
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
}
