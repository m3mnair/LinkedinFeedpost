package deskpost.service;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.WaitUntilState;
import deskpost.RequestProblem;
import deskpost.config.DeskpostProperties;
import deskpost.web.dto.Records.FeedStatus;
import jakarta.annotation.PreDestroy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Walks the signed-in For you feed. The person signs in themselves in the Chrome window.
 * Deskpost never types or stores a password. Each post is snapshotted, then the
 * control menu's "Copy link to post" action supplies the URL.
 */
@Service
public class FeedCollector {

  static final String FEED_URL = "https://www.linkedin.com/feed/foryou/";

  private static final Logger log = LoggerFactory.getLogger(FeedCollector.class);

  private final boolean enabled;
  private final FeedLinkService links;
  private final ExecutorService thread = Executors.newSingleThreadExecutor(runnable -> {
    Thread worker = new Thread(runnable, "deskpost-feed");
    worker.setDaemon(true);
    return worker;
  });
  private final AtomicBoolean running = new AtomicBoolean(false);

  private Playwright playwright;
  private BrowserContext context;
  private volatile boolean stopRequested;
  private volatile String phase;
  private volatile String detail;

  public FeedCollector(DeskpostProperties properties, FeedLinkService links) {
    this.enabled = properties.isBrowser();
    this.links = links;
    if (enabled) {
      this.phase = "idle";
      this.detail = "Click Start capture when you are ready. You sign in yourself in Chrome.";
    } else {
      this.phase = "unavailable";
      this.detail = "Collection is off in this run. You can still paste a post link.";
    }
  }

  public FeedStatus status() {
    return new FeedStatus(phase, detail, links.count(), FeedLinkService.LIMIT);
  }

  public FeedStatus collect() {
    if (!enabled) {
      throw new RequestProblem(503, "Collection needs Chrome. It is turned off in this run.");
    }
    if (!running.compareAndSet(false, true)) {
      return status();
    }
    stopRequested = false;
    phase = "starting";
    detail = "Starting capture.";
    thread.submit(() -> {
      try {
        run();
      } catch (RuntimeException exception) {
        phase = "failed";
        detail = "Chrome could not read the For you feed. Sign in if the window is waiting, then try again.";
        log.warn("For you collection stopped: {}", exception.getClass().getSimpleName());
      } finally {
        running.set(false);
      }
    });
    return status();
  }

  public FeedStatus open() {
    if (!enabled) {
      throw new RequestProblem(503, "Opening Chrome is turned off in this run.");
    }
    if (!running.compareAndSet(false, true)) {
      return status();
    }
    stopRequested = false;
    phase = "starting";
    detail = "Opening For you.";
    thread.submit(() -> {
      try {
        openOnly();
      } catch (RuntimeException exception) {
        phase = "failed";
        detail = "Chrome could not open For you.";
        log.warn("Opening For you stopped: {}", exception.getClass().getSimpleName());
      } finally {
        running.set(false);
      }
    });
    return status();
  }

  public FeedStatus stop() {
    stopRequested = true;
    if (!running.get() && "collecting".equals(phase)) {
      phase = "idle";
    }
    detail = "Stopping after the current post.";
    return status();
  }

  private void openOnly() {
    if (openTabInRunningChrome()) {
      return;
    }
    Page page = openFeed();
    if (FeedSignIn.required(page.url(), page.title())) {
      phase = "needs-login";
      detail = "Sign in in the Chrome tab. Deskpost does not see your password. Then click Start capture.";
      return;
    }
    phase = "idle";
    detail = "For you is open. Click Start capture to copy posts.";
  }

  private void run() {
    Page page = openFeed();
    if (FeedSignIn.required(page.url(), page.title())) {
      phase = "needs-login";
      detail = "Sign in in the Chrome tab. Deskpost does not see your password. Then click Start capture.";
      return;
    }
    phase = "collecting";
    int saved = links.count();
    detail = "Copied " + saved + " of " + FeedLinkService.LIMIT + ".";
    Set<String> seen = new HashSet<>();
    int staleScrolls = 0;
    while (saved < FeedLinkService.LIMIT && staleScrolls < 4 && !stopRequested) {
      Locator posts = page.locator("div.feed-shared-update-v2");
      int count = posts.count();
      if (count == 0) {
        posts = page.locator("article");
        count = posts.count();
      }
      boolean added = false;
      for (int index = 0; index < count && saved < FeedLinkService.LIMIT && !stopRequested; index++) {
        Locator post = posts.nth(index);
        String marker = marker(post);
        if (!seen.add(marker)) {
          continue;
        }
        if (copyOne(page, post)) {
          saved = links.count();
          added = true;
          detail = "Copied " + saved + " of " + FeedLinkService.LIMIT + ".";
        }
      }
      if (saved >= FeedLinkService.LIMIT) {
        break;
      }
      if (!added) {
        staleScrolls++;
      } else {
        staleScrolls = 0;
      }
      page.evaluate("window.scrollBy(0, Math.max(900, window.innerHeight))");
      page.waitForTimeout(1200);
    }
    if (stopRequested) {
      phase = "idle";
      detail = "Stopped at " + links.count() + " copied posts.";
      return;
    }
    phase = "done";
    detail = saved == 0
        ? "No post links were copied. Stay on For you and try again."
        : "Copied " + saved + " posts. The grid stops at 100.";
  }

  private boolean copyOne(Page page, Locator post) {
    try {
      post.scrollIntoViewIfNeeded();
      byte[] png = post.screenshot();
      String url = copyLink(page, post);
      page.keyboard().press("Escape");
      if (url == null) {
        return false;
      }
      links.add(url, png);
      return true;
    } catch (RequestProblem problem) {
      return false;
    } catch (RuntimeException exception) {
      dismiss(page);
      return false;
    }
  }

  private String copyLink(Page page, Locator post) {
    Locator menu = post.locator(
        "button[aria-label*='control menu' i], button[aria-label*='Open control menu' i]");
    if (menu.count() == 0) {
      return null;
    }
    menu.first().click();
    Locator item = page.getByText("Copy link to post", new Page.GetByTextOptions().setExact(true));
    if (item.count() == 0) {
      dismiss(page);
      return null;
    }
    item.first().click();
    page.waitForTimeout(300);
    String clipboard = readClipboard(page);
    if (clipboard != null) {
      return clipboard;
    }
    Locator dialog = page.locator("div[role='dialog'] input, div.artdeco-modal input");
    if (dialog.count() > 0) {
      return deskpost.Links.postLink(dialog.first().inputValue());
    }
    return null;
  }

  private static String readClipboard(Page page) {
    try {
      Object value = page.evaluate("() => navigator.clipboard.readText()");
      return value == null ? null : deskpost.Links.postLink(String.valueOf(value));
    } catch (RuntimeException exception) {
      return null;
    }
  }

  private static void dismiss(Page page) {
    try {
      page.keyboard().press("Escape");
    } catch (RuntimeException ignored) {
      // The menu was already closed.
    }
  }

  private static String marker(Locator post) {
    String urn = post.getAttribute("data-urn");
    if (urn == null || urn.isBlank()) {
      urn = post.getAttribute("data-id");
    }
    if (urn != null && !urn.isBlank()) {
      return urn;
    }
    var box = post.boundingBox();
    if (box == null) {
      return "missing-box";
    }
    return "box:" + Math.round(box.x) + ":" + Math.round(box.y);
  }

  private boolean openTabInRunningChrome() {
    if (controlledOpen()) {
      return false;
    }
    if (!ChromeOpen.running()) {
      return false;
    }
    try {
      ChromeOpen.openTab(FEED_URL);
      phase = "idle";
      detail = "Chrome is already open. For you was opened in a new tab.";
      return true;
    } catch (java.io.IOException exception) {
      log.warn("Could not open a tab in the running Chrome. Starting a window.");
      return false;
    }
  }

  private boolean controlledOpen() {
    if (context == null) {
      return false;
    }
    try {
      return context.pages().stream().anyMatch(page -> !page.isClosed());
    } catch (RuntimeException exception) {
      context = null;
      return false;
    }
  }

  private Page openFeed() {
    ensureBrowser();
    Page page = tabInOpenChrome();
    page.setDefaultTimeout(8_000);
    page.navigate(FEED_URL, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    page.waitForTimeout(1_200);
    return page;
  }

  private Page tabInOpenChrome() {
    List<Page> open = context.pages().stream().filter(page -> !page.isClosed()).toList();
    if (open.isEmpty()) {
      return context.newPage();
    }
    if ("needs-login".equals(phase)) {
      return open.get(open.size() - 1);
    }
    if (open.size() == 1 && blank(open.get(0))) {
      return open.get(0);
    }
    detail = "Chrome is already open. Opening For you in a new tab.";
    return context.newPage();
  }

  private static boolean blank(Page page) {
    try {
      String url = page.url();
      return url == null || url.isBlank() || "about:blank".equals(url) || "chrome://newtab/".equals(url);
    } catch (RuntimeException exception) {
      return false;
    }
  }

  private void ensureBrowser() {
    if (context != null) {
      return;
    }
    Path profile = Path.of("data", "chrome-profile");
    try {
      Files.createDirectories(profile);
    } catch (java.io.IOException exception) {
      throw new RequestProblem(500, "Could not prepare the Chrome profile.");
    }
    Map<String, String> env = new HashMap<>(System.getenv());
    env.put("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
    playwright = Playwright.create(new Playwright.CreateOptions().setEnv(env));
    boolean headed = desktopAvailable();
    try {
      context = launch(profile, !headed);
    } catch (RuntimeException headedFailure) {
      log.warn("Headed Chrome did not start. Retrying headless.");
      context = launch(profile, true);
      detail = "Chrome opened without a visible window. Sign-in needs a desktop, so run this on your computer.";
    }
    context.grantPermissions(List.of("clipboard-read", "clipboard-write"));
  }

  private BrowserContext launch(Path profile, boolean headless) {
    BrowserType.LaunchPersistentContextOptions options = new BrowserType.LaunchPersistentContextOptions()
        .setChannel("chrome")
        .setHeadless(headless)
        .setViewportSize(1280, 1000)
        .setAcceptDownloads(false);
    if (headless) {
      options.setArgs(List.of("--no-sandbox", "--disable-dev-shm-usage", "--disable-gpu"));
    }
    return playwright.chromium().launchPersistentContext(profile, options);
  }

  static boolean desktopAvailable() {
    String os = System.getProperty("os.name", "").toLowerCase();
    if (os.contains("win") || os.contains("mac")) {
      return true;
    }
    return System.getenv("DISPLAY") != null || System.getenv("WAYLAND_DISPLAY") != null;
  }

  @PreDestroy
  public void stopBrowser() {
    stopRequested = true;
    thread.submit(() -> {
      try {
        if (context != null) {
          context.close();
        }
      } catch (RuntimeException ignored) {
        // Shutting down.
      }
      try {
        if (playwright != null) {
          playwright.close();
        }
      } catch (RuntimeException ignored) {
        // Shutting down.
      }
    });
    thread.shutdown();
  }
}
