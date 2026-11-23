package deskpost.web;

import deskpost.RequestProblem;
import deskpost.service.CaptureLog;
import deskpost.service.FeedCollector;
import deskpost.service.FeedLinkService;
import deskpost.web.dto.Records.FeedStatus;
import deskpost.web.dto.Records.FeedView;
import deskpost.web.dto.Records.FeedWrite;
import deskpost.web.dto.Records.IdList;
import deskpost.web.dto.Records.LogView;
import deskpost.web.dto.Records.LogWrite;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FeedController {

  private final FeedLinkService links;
  private final FeedCollector collector;
  private final CaptureLog journal;

  public FeedController(FeedLinkService links, FeedCollector collector, CaptureLog journal) {
    this.links = links;
    this.collector = collector;
    this.journal = journal;
  }

  @GetMapping("/api/feed")
  public List<FeedView> list() {
    return links.list();
  }

  @GetMapping("/api/feed/status")
  public FeedStatus status() {
    return collector.status();
  }

  @PostMapping("/api/feed/collect")
  public FeedStatus collect() {
    return collector.collect();
  }

  @PostMapping("/api/feed/open")
  public FeedStatus open() {
    return collector.open();
  }

  @PostMapping("/api/feed/stop")
  public FeedStatus stop() {
    return collector.stop();
  }

  @GetMapping("/api/feed/log")
  public LogView log() {
    return new LogView(journal.recent(), "data/capture.log");
  }

  @PostMapping("/api/feed/log")
  public LogView note(@Valid @RequestBody LogWrite write) {
    journal.event(write.message());
    return log();
  }

  @PostMapping("/api/feed")
  public ResponseEntity<FeedView> add(@Valid @RequestBody FeedWrite write) {
    return ResponseEntity.status(HttpStatus.CREATED).body(links.add(write.postUrl(), png(write.snapshot())));
  }

  private static byte[] png(String snapshot) {
    if (snapshot == null || snapshot.isBlank()) {
      return null;
    }
    String raw = snapshot.trim();
    int comma = raw.indexOf(',');
    if (raw.startsWith("data:") && comma > 0) {
      raw = raw.substring(comma + 1);
    }
    byte[] bytes;
    try {
      bytes = Base64.getDecoder().decode(raw);
    } catch (IllegalArgumentException exception) {
      throw new RequestProblem(400, "The snapshot could not be read.");
    }
    if (bytes.length < 8
        || (bytes[0] & 0xff) != 0x89
        || bytes[1] != 0x50
        || bytes[2] != 0x4e
        || bytes[3] != 0x47) {
      throw new RequestProblem(400, "The snapshot is not a PNG.");
    }
    return bytes;
  }

  @PostMapping("/api/feed/delete")
  public ResponseEntity<Void> delete(@Valid @RequestBody IdList body) {
    links.delete(body.ids());
    return ResponseEntity.noContent().build();
  }

  @GetMapping(value = "/api/feed/export.csv", produces = "text/csv")
  public ResponseEntity<byte[]> export(@RequestParam("id") List<Long> ids) {
    byte[] csv = links.excelCsv(ids).getBytes(StandardCharsets.UTF_8);
    ContentDisposition disposition = ContentDisposition.attachment().filename("for-you.csv").build();
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .cacheControl(CacheControl.noStore())
        .body(csv);
  }

  @GetMapping(value = "/api/feed/{id}/snapshot.png", produces = MediaType.IMAGE_PNG_VALUE)
  public ResponseEntity<byte[]> snapshot(@PathVariable long id) {
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .cacheControl(CacheControl.noStore())
        .body(links.snapshot(id));
  }
}
