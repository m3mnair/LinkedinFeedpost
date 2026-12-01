package deskpost.service;

import deskpost.Links;
import deskpost.RequestProblem;
import deskpost.domain.SavedLink;
import deskpost.repo.SavedLinkRepository;
import deskpost.web.dto.Records.FeedView;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SavedLinkService {

  private final SavedLinkRepository links;

  public SavedLinkService(SavedLinkRepository links) {
    this.links = links;
  }

  @Transactional(readOnly = true)
  public List<FeedView> list() {
    return links.findAllByOrderByCopiedAtDesc().stream().map(SavedLinkService::toView).toList();
  }

  @Transactional(readOnly = true)
  public int count() {
    return (int) Math.min(Integer.MAX_VALUE, links.count());
  }

  @Transactional
  public FeedView add(String rawUrl, byte[] png) {
    String url = Links.savedLink(rawUrl);
    if (url == null) {
      throw new RequestProblem(400, "That is not an https link.");
    }
    var existing = links.findByPostUrl(url);
    if (existing.isPresent()) {
      SavedLink row = existing.get();
      if (row.isSnapshotReady() || png == null || png.length <= 32) {
        throw new RequestProblem(409, "That link is already in the saved grid.");
      }
      storeSnapshot(row, png);
      return toView(links.save(row));
    }
    SavedLink row = new SavedLink();
    row.setPostUrl(url);
    row.setCopiedAt(Instant.now());
    row.setSnapshotReady(false);
    SavedLink saved;
    try {
      saved = links.saveAndFlush(row);
    } catch (DataIntegrityViolationException exception) {
      throw new RequestProblem(409, "That link is already in the saved grid.");
    }
    if (png != null && png.length > 32) {
      storeSnapshot(saved, png);
      saved = links.save(saved);
    }
    return toView(saved);
  }

  private void storeSnapshot(SavedLink row, byte[] png) {
    if (png.length > 2_000_000) {
      throw new RequestProblem(400, "That snapshot is too large.");
    }
    try {
      Path path = snapshotFile(row.getId());
      Files.createDirectories(path.getParent());
      Files.write(path, png);
      row.setSnapshotReady(true);
    } catch (IOException exception) {
      throw new RequestProblem(500, "The link was saved but the snapshot could not be stored.");
    }
  }

  @Transactional
  public void delete(List<Long> ids) {
    if (ids == null || ids.isEmpty()) {
      throw new RequestProblem(400, "Check one or more rows.");
    }
    for (Long id : ids) {
      if (id == null || id < 1 || links.findById(id).isEmpty()) {
        continue;
      }
      deleteSnapshot(id);
      links.deleteById(id);
    }
  }

  @Transactional(readOnly = true)
  public String excelCsv(List<Long> ids) {
    if (ids == null || ids.isEmpty()) {
      throw new RequestProblem(400, "Check one or more rows.");
    }
    List<SavedLink> rows = links.findByIdInOrderByCopiedAtDesc(ids);
    if (rows.isEmpty()) {
      throw new RequestProblem(400, "Check one or more rows.");
    }
    StringBuilder csv = new StringBuilder();
    csv.append('\uFEFF');
    csv.append("URL Post,Date copied\r\n");
    for (SavedLink row : rows) {
      csv.append(escape(row.getPostUrl())).append(',').append(row.getCopiedAt().toString()).append("\r\n");
    }
    return csv.toString();
  }

  @Transactional(readOnly = true)
  public byte[] snapshot(long id) {
    SavedLink row = links.findById(id).orElseThrow(() -> new RequestProblem(404, "No row with that id."));
    if (!row.isSnapshotReady()) {
      throw new RequestProblem(404, "No snapshot yet.");
    }
    try {
      Path path = snapshotFile(id);
      if (!Files.isRegularFile(path)) {
        throw new RequestProblem(404, "No snapshot yet.");
      }
      return Files.readAllBytes(path);
    } catch (IOException exception) {
      throw new RequestProblem(404, "No snapshot yet.");
    }
  }

  private void deleteSnapshot(long id) {
    try {
      Files.deleteIfExists(snapshotFile(id));
    } catch (IOException ignored) {
      // The row is still removed.
    }
  }

  static Path snapshotFile(long id) {
    if (id < 1) {
      throw new RequestProblem(404, "No row with that id.");
    }
    Path dir = Path.of("data", "saved").toAbsolutePath().normalize();
    Path file = dir.resolve(id + ".png").normalize();
    if (!file.startsWith(dir)) {
      throw new RequestProblem(400, "Bad snapshot path.");
    }
    return file;
  }

  private static FeedView toView(SavedLink row) {
    return new FeedView(row.getId(), row.getPostUrl(), row.getCopiedAt(), row.isSnapshotReady());
  }

  private static String escape(String value) {
    String text = value == null ? "" : value;
    if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
      return "\"" + text.replace("\"", "\"\"") + "\"";
    }
    return text;
  }
}
