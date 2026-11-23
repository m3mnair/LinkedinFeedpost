package deskpost.web;

import deskpost.RequestProblem;
import deskpost.service.PostService;
import deskpost.service.PreviewService;
import deskpost.web.dto.Records.HealthView;
import deskpost.web.dto.Records.InboxWrite;
import deskpost.web.dto.Records.PostView;
import deskpost.web.dto.Records.PostWrite;
import deskpost.web.dto.Records.SettingsView;
import deskpost.web.dto.Records.SettingsWrite;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class ApiController {

  private final PostService posts;
  private final PreviewService previews;
  private final Environment environment;

  public ApiController(PostService posts, PreviewService previews, Environment environment) {
    this.posts = posts;
    this.previews = previews;
    this.environment = environment;
  }

  @GetMapping("/api/health")
  public HealthView health() {
    return new HealthView("ok", previews.browserState(), previews.detail(), port());
  }

  @GetMapping("/api/settings")
  public SettingsView settings() {
    return posts.ensureSettings();
  }

  @PutMapping("/api/settings")
  public SettingsView updateSettings(@Valid @RequestBody SettingsWrite write) {
    return posts.updateSettings(write);
  }

  @GetMapping("/api/posts")
  public Map<String, Object> list() {
    List<PostView> rows = posts.list();
    return Map.of("posts", rows, "capped", rows.size() >= 200);
  }

  @PostMapping("/api/posts")
  public ResponseEntity<PostView> create(@Valid @RequestBody PostWrite write) {
    return ResponseEntity.status(HttpStatus.CREATED).body(posts.create(write));
  }

  @PutMapping("/api/posts/{id}")
  public PostView update(@PathVariable long id, @Valid @RequestBody PostWrite write) {
    return posts.update(id, write);
  }

  @PostMapping("/api/posts/{id}/duplicate")
  public ResponseEntity<PostView> duplicate(@PathVariable long id) {
    return ResponseEntity.status(HttpStatus.CREATED).body(posts.duplicate(id));
  }

  @DeleteMapping("/api/posts/{id}")
  public ResponseEntity<Void> delete(@PathVariable long id) {
    posts.delete(id);
    return ResponseEntity.noContent().build();
  }

  @PostMapping(value = "/api/import/pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<PostView> importPdf(@RequestParam("file") MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new RequestProblem(400, "Choose a PDF to import.");
    }
    String name = file.getOriginalFilename() == null ? "post.pdf" : file.getOriginalFilename();
    if (!name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
      throw new RequestProblem(400, "Import a .pdf file.");
    }
    try {
      return ResponseEntity.status(HttpStatus.CREATED).body(posts.importPdf(name, file.getBytes()));
    } catch (IOException exception) {
      throw new RequestProblem(400, "That file could not be read.");
    }
  }

  @PostMapping("/api/inbox")
  public ResponseEntity<PostView> inbox(@Valid @RequestBody InboxWrite write) {
    return ResponseEntity.status(HttpStatus.CREATED).body(posts.inbox(write));
  }

  @PostMapping("/api/posts/{id}/snapshot")
  public PostView snapshot(@PathVariable long id) {
    return posts.snapshot(id);
  }

  @GetMapping(value = "/api/posts/{id}/preview.png", produces = MediaType.IMAGE_PNG_VALUE)
  public ResponseEntity<byte[]> preview(@PathVariable long id) {
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .cacheControl(CacheControl.noStore())
        .body(posts.previewPng(id));
  }

  private int port() {
    String raw = environment.getProperty("local.server.port", environment.getProperty("server.port", "8744"));
    try {
      return Integer.parseInt(raw);
    } catch (NumberFormatException exception) {
      return 8744;
    }
  }
}
