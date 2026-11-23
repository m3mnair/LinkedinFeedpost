package deskpost.service;

import deskpost.Links;
import deskpost.RequestProblem;
import deskpost.domain.DeskSettings;
import deskpost.domain.Post;
import deskpost.domain.PostSource;
import deskpost.domain.PostStatus;
import deskpost.repo.DeskSettingsRepository;
import deskpost.repo.PostRepository;
import deskpost.web.dto.Records.InboxWrite;
import deskpost.web.dto.Records.PostView;
import deskpost.web.dto.Records.PostWrite;
import deskpost.web.dto.Records.SettingsView;
import deskpost.web.dto.Records.SettingsWrite;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PostService {

  private final PostRepository posts;
  private final DeskSettingsRepository settings;
  private final PreviewService previews;

  public PostService(PostRepository posts, DeskSettingsRepository settings, PreviewService previews) {
    this.posts = posts;
    this.settings = settings;
    this.previews = previews;
  }

  @Transactional
  public SettingsView ensureSettings() {
    return toSettings(loadSettings());
  }

  @Transactional
  public SettingsView updateSettings(SettingsWrite write) {
    DeskSettings row = loadSettings();
    row.setDisplayName(write.displayName().trim());
    row.setHeadline(write.headline().trim());
    row.setUpdatedAt(Instant.now());
    return toSettings(settings.save(row));
  }

  @Transactional(readOnly = true)
  public List<PostView> list() {
    return posts.findTop200ByOrderByUpdatedAtDesc().stream().map(this::toView).toList();
  }

  @Transactional
  public PostView create(PostWrite write) {
    Post post = new Post();
    post.setCreatedAt(Instant.now());
    post.setSource(parseCreateSource(write.source()));
    apply(post, write);
    return toView(posts.save(post));
  }

  @Transactional
  public PostView update(long id, PostWrite write) {
    Post post = required(id);
    apply(post, write);
    return toView(posts.save(post));
  }

  @Transactional
  public PostView duplicate(long id) {
    Post source = required(id);
    Post copy = new Post();
    Instant now = Instant.now();
    copy.setCreatedAt(now);
    copy.setUpdatedAt(now);
    copy.setTitle(PostText.clip("Copy of " + source.getTitle(), 180));
    copy.setHook(source.getHook());
    copy.setBody(source.getBody());
    copy.setHashtags(source.getHashtags());
    copy.setStatus(PostStatus.DRAFT);
    copy.setSource(PostSource.MANUAL);
    copy.setSourceLabel("Duplicated");
    return toView(posts.save(copy));
  }

  @Transactional
  public void delete(long id) {
    Post post = required(id);
    deletePreviewFile(post.getId());
    posts.delete(post);
  }

  @Transactional
  public PostView importPdf(String filename, byte[] bytes) {
    String safeName = baseName(filename);
    String text = PdfDocuments.extractText(bytes);
    PostText.DraftParts parts = PostText.fromExtracted(text, safeName);
    if (parts.body().isBlank()) {
      throw new RequestProblem(400, "No text found in that PDF.");
    }
    Post post = new Post();
    Instant now = Instant.now();
    post.setCreatedAt(now);
    post.setUpdatedAt(now);
    post.setTitle(parts.title());
    post.setHook("");
    post.setBody(parts.body());
    post.setHashtags(parts.hashtags());
    post.setStatus(PostStatus.DRAFT);
    post.setSource(PostSource.PDF);
    post.setSourceLabel(parts.trimmed()
        ? "Imported from " + PostText.clip(safeName, 120) + " (trimmed)"
        : "Imported from " + PostText.clip(safeName, 160));
    return toView(posts.save(post));
  }

  @Transactional
  public PostView inbox(InboxWrite write) {
    String url = Links.linkedinHttps(write.sourceUrl());
    if (url == null) {
      throw new RequestProblem(400, "Only an https LinkedIn post URL can be saved from the extension.");
    }
    String body = write.body().trim();
    boolean trimmed = PostText.count(body) > PostText.LINKEDIN_LIMIT;
    if (trimmed) {
      body = PostText.clip(body, PostText.LINKEDIN_LIMIT);
    }
    String title = write.title() == null ? "" : write.title().trim();
    title = title.replaceAll("(?i)\\s*\\|\\s*LinkedIn\\s*$", "").trim();
    if (title.isBlank()) {
      int newline = body.indexOf('\n');
      title = newline < 0 ? body : body.substring(0, newline);
    }
    title = PostText.clip(title, 180);
    if (title.isBlank()) {
      title = "LinkedIn post";
    }
    Post post = new Post();
    Instant now = Instant.now();
    post.setCreatedAt(now);
    post.setUpdatedAt(now);
    post.setTitle(title);
    post.setHook("");
    post.setBody(body);
    post.setHashtags("");
    post.setStatus(PostStatus.DRAFT);
    post.setSource(PostSource.EXTENSION);
    post.setSourceUrl(url);
    post.setSourceLabel(trimmed ? "Saved from Chrome, trimmed to 3,000 characters" : "Saved from Chrome");
    return toView(posts.save(post));
  }

  @Transactional
  public PostView snapshot(long id) {
    Post post = required(id);
    DeskSettings voice = loadSettings();
    String composed = PostText.compose(post.getHook(), post.getBody(), post.getHashtags());
    byte[] png = previews.snapshot(voice.getDisplayName(), voice.getHeadline(), composed);
    if (png == null || png.length < 8) {
      throw new RequestProblem(503, "Chrome returned an empty snapshot.");
    }
    try {
      Path path = previewFile(post.getId());
      Files.createDirectories(path.getParent());
      Files.write(path, png);
    } catch (IOException exception) {
      throw new RequestProblem(500, "The snapshot was rendered but could not be stored.");
    }
    post.setPreviewReady(true);
    post.setPreviewAt(Instant.now());
    return toView(posts.save(post));
  }

  @Transactional(readOnly = true)
  public byte[] previewPng(long id) {
    Post post = required(id);
    if (!post.isPreviewReady()) {
      throw new RequestProblem(404, "No snapshot yet.");
    }
    try {
      Path path = previewFile(id);
      if (!Files.isRegularFile(path)) {
        throw new RequestProblem(404, "No snapshot yet.");
      }
      return Files.readAllBytes(path);
    } catch (IOException exception) {
      throw new RequestProblem(404, "No snapshot yet.");
    }
  }

  private void apply(Post post, PostWrite write) {
    String title = write.title().trim();
    String hook = write.hook() == null ? "" : write.hook().trim();
    String body = write.body().trim();
    String tags = write.hashtags() == null ? "" : write.hashtags().trim();
    requireLength(title, 180, "Title must be 180 characters or fewer.");
    requireLength(hook, 600, "Hook must be 600 characters or fewer.");
    requireLength(body, PostText.LINKEDIN_LIMIT, "Body must be 3,000 characters or fewer.");
    requireLength(tags, 500, "Hashtags must be 500 characters or fewer.");
    PostStatus status = parseStatus(write.status());
    String composed = PostText.compose(hook, body, tags);
    if (status == PostStatus.READY && PostText.count(composed) > PostText.LINKEDIN_LIMIT) {
      throw new RequestProblem(400, "A ready post has to fit in 3,000 characters. Shorten it, or keep it as a draft.");
    }
    post.setTitle(title);
    post.setHook(hook);
    post.setBody(body);
    post.setHashtags(tags);
    post.setStatus(status);
    post.setScheduledAt(parseSchedule(write.scheduledAt()));
    post.setUpdatedAt(Instant.now());
  }

  private Post required(long id) {
    return posts.findById(id).orElseThrow(() -> new RequestProblem(404, "No draft with that id."));
  }

  private DeskSettings loadSettings() {
    return settings.findById((short) 1).orElseGet(() -> {
      DeskSettings created = new DeskSettings();
      created.setId((short) 1);
      created.setDisplayName("You");
      created.setHeadline("Drafts that stay on this machine");
      created.setUpdatedAt(Instant.now());
      return settings.save(created);
    });
  }

  private PostView toView(Post post) {
    String composed = PostText.compose(post.getHook(), post.getBody(), post.getHashtags());
    int length = PostText.count(composed);
    return new PostView(
        post.getId(),
        post.getTitle(),
        post.getHook(),
        post.getBody(),
        post.getHashtags(),
        composed,
        length,
        length > PostText.LINKEDIN_LIMIT,
        post.getStatus().name(),
        post.getSource().name(),
        post.getSourceUrl(),
        post.getSourceLabel(),
        post.getScheduledAt(),
        post.getCreatedAt(),
        post.getUpdatedAt(),
        post.isPreviewReady(),
        post.getPreviewAt());
  }

  private static SettingsView toSettings(DeskSettings row) {
    return new SettingsView(row.getDisplayName(), row.getHeadline(), row.getUpdatedAt());
  }

  private static PostStatus parseStatus(String raw) {
    if (raw == null || raw.isBlank()) {
      return PostStatus.DRAFT;
    }
    try {
      return PostStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException exception) {
      throw new RequestProblem(400, "Status must be DRAFT, READY, or ARCHIVED.");
    }
  }

  private static PostSource parseCreateSource(String raw) {
    if (raw == null || raw.isBlank() || raw.equalsIgnoreCase("MANUAL")) {
      return PostSource.MANUAL;
    }
    if (raw.equalsIgnoreCase("SAMPLE")) {
      return PostSource.SAMPLE;
    }
    throw new RequestProblem(400, "Source must be MANUAL or SAMPLE.");
  }

  private static Instant parseSchedule(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return Instant.parse(raw.trim());
    } catch (DateTimeException exception) {
      throw new RequestProblem(400, "Schedule must be an ISO-8601 timestamp.");
    }
  }

  private static void requireLength(String value, int max, String message) {
    if (PostText.count(value) > max) {
      throw new RequestProblem(400, message);
    }
  }

  private static String baseName(String filename) {
    String name = filename == null || filename.isBlank() ? "post.pdf" : filename.trim();
    int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
    if (slash >= 0) {
      name = name.substring(slash + 1);
    }
    if (name.isBlank()) {
      return "post.pdf";
    }
    return name;
  }

  private void deletePreviewFile(long id) {
    try {
      Files.deleteIfExists(previewFile(id));
    } catch (IOException ignored) {
      // The row is still removed.
    }
  }

  static Path previewFile(long id) {
    if (id < 1) {
      throw new RequestProblem(404, "No draft with that id.");
    }
    Path dir = Path.of("data", "previews").toAbsolutePath().normalize();
    Path file = dir.resolve(id + ".png").normalize();
    if (!file.startsWith(dir)) {
      throw new RequestProblem(400, "Bad preview path.");
    }
    return file;
  }
}
