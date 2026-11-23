package deskpost.web;

import deskpost.RequestProblem;
import deskpost.service.ExtensionArchive;
import deskpost.service.ReleaseCatalog;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExtensionController {

  private static final MediaType ZIP = MediaType.parseMediaType("application/zip");

  private final ReleaseCatalog releases;
  private final ExtensionArchive archive;

  public ExtensionController(ReleaseCatalog releases, ExtensionArchive archive) {
    this.releases = releases;
    this.archive = archive;
  }

  @GetMapping({"/extension/LinkedinFeedpost.zip", "/extension/deskpost-extension.zip"})
  public ResponseEntity<byte[]> current() {
    return zip(releases.version());
  }

  @GetMapping({
    "/extension/LinkedinFeedpost-{version:\\d+\\.\\d+\\.\\d+}.zip",
    "/extension/deskpost-extension-{version:\\d+\\.\\d+\\.\\d+}.zip"
  })
  public ResponseEntity<byte[]> version(@PathVariable String version) {
    if (!releases.downloadable(version)) {
      throw new RequestProblem(404, "No extension was published for that version.");
    }
    return zip(version);
  }

  private ResponseEntity<byte[]> zip(String version) {
    String filename = "LinkedinFeedpost-" + version + ".zip";
    return ResponseEntity.ok()
        .contentType(ZIP)
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
        .cacheControl(CacheControl.noStore())
        .body(archive.zip(version));
  }
}
