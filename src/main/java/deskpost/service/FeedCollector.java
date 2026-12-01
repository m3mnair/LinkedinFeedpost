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
 * control menu's "Copy link to post" action supplies the URL. When that menu
 * is missing, the post's own permalink is stored instead.
 */
@Service
public class FeedCollector {

  static final String FEED_URL = "https://www.linkedin.com/feed/foryou/";
  static final String HOME_URL = "https://www.linkedin.com/feed/";
  static final String SAVED_POSTS_URL = "https://www.linkedin.com/my-items/saved-posts/";

  private static final String CARDS =
      "[data-view-name='feed-full-update'], div[componentkey*='FeedType_MAIN_FEED'], div.feed-shared-update-v2, div[data-urn*='urn:li:activity'], div[data-urn*='urn:li:share'], div[data-urn*='urn:li:ugcPost'], div[data-id*='urn:li:activity'], article";

  private static final Logger log = LoggerFactory.getLogger(FeedCollector.class);

  private final boolean enabled;
  private final FeedLinkService links;
  private final SavedLinkService savedLinks;
  private final CaptureLog journal;
  private final ExecutorService thread = Executors.newSingleThreadExecutor(runnable -> {
    Thread worker = new Thread(runnable, "deskpost-feed");
    worker.setDaemon(true);
    return worker;
  });
  private final AtomicBoolean running = new AtomicBoolean(false);

  private Playwright playwright;
  private BrowserContext context;
  private volatile boolean stopRequested;
  private volatile boolean headless;
  private volatile String phase;
  private volatile String detail;
  private volatile String savedPhase;
  private volatile String savedDetail;

  public FeedCollector(DeskpostProperties properties, FeedLinkService links, SavedLinkService savedLinks, CaptureLog journal) {
    this.enabled = properties.isBrowser();
    this.links = links;
    this.savedLinks = savedLinks;
    this.journal = journal;
    if (enabled) {
      this.phase = "idle";
      this.detail = "Click Start capture when you are ready. You sign in yourself in Chrome.";
      this.savedPhase = "idle";
      this.savedDetail = "Click Start capture. LinkedIn opens on the homepage, then Saved items.";
    } else {
      this.phase = "unavailable";
      this.detail = "Collection is off in this run. You can still paste a post link.";
      this.savedPhase = "unavailable";
      this.savedDetail = "Collection is off in this run. You can still paste a copied link.";
    }
  }

  public FeedStatus status() {
    return new FeedStatus(phase, detail, links.count(), 0);
  }

  public FeedStatus savedStatus() {
    return new FeedStatus(savedPhase, savedDetail, savedLinks.count(), 0);
  }

  public FeedStatus collect() {
    if (!enabled) {
      throw new RequestProblem(503, "Collection needs Chrome. It is turned off in this run.");
    }
    if (!running.compareAndSet(false, true)) {
      note("Start capture was clicked again while a capture is already running.");
      return status();
    }
    stopRequested = false;
    phase = "starting";
    note("Start capture. Server Chrome is opening For you.");
    thread.submit(() -> {
      try {
        run();
      } catch (RuntimeException exception) {
        phase = "failed";
        String reason = brief(exception);
        note(headless
            ? "Capture failed with no visible window. Choose This browser and load LinkedinFeedpost. " + reason
            : "Capture failed. Sign in in the Chrome window that opened, then try again. " + reason);
        log.warn("For you collection stopped: {} {}", exception.getClass().getSimpleName(), reason);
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
        note("Chrome could not open For you. " + brief(exception));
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
      detail = "Sign in in the Chrome tab. LinkedinFeedpost does not see your password. Then click Start capture.";
      return;
    }
    phase = "idle";
    detail = "For you is open. Click Start capture to copy posts.";
  }

  private void run() {
    Page page = openFeed();
    note("Chrome is on " + clip(page.url()) + ". Title: " + clip(page.title()) + ".");
    if (FeedSignIn.required(page.url(), page.title())) {
      phase = "needs-login";
      note(headless
          ? "Capture has no visible window, so you cannot sign in there. Choose This browser and load LinkedinFeedpost."
          : "Sign in in the Chrome window that opened. The password stays in Chrome. Then click Start capture.");
      return;
    }
    phase = "collecting";
    int saved = links.count();
    note("Reading posts. " + saved + " already in the grid.");
    for (int attempt = 0; attempt < 8; attempt++) {
      int waiting = page.locator(CARDS).count();
      if (waiting > 0) {
        break;
      }
      note("Waiting for For you to show posts. Cards on screen: 0.");
      page.waitForTimeout(1_500);
    }
    Set<String> copied = new HashSet<>();
    Map<String, Integer> failed = new HashMap<>();
    int staleScrolls = 0;
    while (staleScrolls < 8 && !stopRequested) {
      Locator posts = page.locator(CARDS);
      int count = posts.count();
      if (count == 0) {
        posts = page.locator("article");
        count = posts.count();
      }
      note("Cards on screen: " + count + ". Saved so far: " + saved + ".");
      boolean added = false;
      for (int index = 0; index < count && !stopRequested; index++) {
        Locator post = posts.nth(index);
        String marker = marker(post);
        if ("missing-box".equals(marker)) {
          marker = "index:" + index + ":" + count;
        }
        if (copied.contains(marker)) {
          continue;
        }
        if (copyOne(page, post)) {
          copied.add(marker);
          saved = links.count();
          added = true;
          detail = "Copied " + saved + ".";
        } else {
          int fails = failed.merge(marker, 1, Integer::sum);
          if (fails >= 4) {
            copied.add(marker);
            note("Could not copy a post that stayed on screen.");
          } else {
            added = true;
          }
        }
      }
      if (!added) {
        staleScrolls++;
      } else {
        staleScrolls = 0;
      }
      page.evaluate("""
          (() => {
            const distance = Math.max(700, window.innerHeight - 120);
            const boxes = [document.scrollingElement, document.querySelector('main'), document.querySelector('.scaffold-finite-scroll')];
            for (const box of boxes) {
              if (!box) continue;
              box.scrollTop = (box.scrollTop || 0) + distance;
            }
            window.scrollBy(0, distance);
          })()
          """);
      page.waitForTimeout(2_000);
    }
    if (stopRequested) {
      phase = "idle";
      note("Stopped at " + links.count() + " copied posts.");
      return;
    }
    phase = "done";
    note(saved == 0
        ? "No post links were copied. Stay signed in on For you and try again."
        : "Copied " + saved + " posts.");
  }

  private boolean copyOne(Page page, Locator post) {
    try {
      post.scrollIntoViewIfNeeded();
    } catch (RuntimeException ignored) {
      // A post that is still laying out can still have a link.
    }
    byte[] png = null;
    try {
      png = post.screenshot();
    } catch (RuntimeException ignored) {
      // The row is still useful without a picture.
    }
    String url;
    try {
      url = copyLink(page, post);
    } catch (RuntimeException exception) {
      dismiss(page);
      return false;
    }
    dismiss(page);
    if (url == null) {
      return false;
    }
    try {
      links.add(url, png);
      journal.event("Saved " + clip(url));
      return true;
    } catch (RequestProblem problem) {
      return false;
    }
  }

  private String copyLink(Page page, Locator post) {
    String direct = permalink(post);
    if (direct != null) {
      return direct;
    }
    try {
      return copiedFromMenu(page, post);
    } catch (RuntimeException exception) {
      dismiss(page);
      return null;
    }
  }

  private String copiedFromMenu(Page page, Locator post) {
    Locator menu = post.locator(
        "[data-view-name='feed-control-menu'], button[aria-label*='control menu' i], button[aria-label*='Open control menu' i]");
    if (menu.count() == 0) {
      return null;
    }
    try {
      menu.first().click();
    } catch (RuntimeException exception) {
      return null;
    }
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

  private static String permalink(Locator post) {
    String urn = post.getAttribute("data-urn");
    if (urn != null && urn.startsWith("urn:li:")) {
      String encoded = java.net.URLEncoder.encode(urn, java.nio.charset.StandardCharsets.UTF_8);
      return deskpost.Links.postLink("https://www.linkedin.com/feed/update/" + encoded + "/");
    }
    Locator link = post.locator("a[href*='/feed/update/'], a[href*='/posts/'], a[href*='lnkd.in']");
    if (link.count() == 0) {
      return null;
    }
    return deskpost.Links.postLink(link.first().getAttribute("href"));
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
      note("Chrome is already open. For you was opened in a new tab. Capture has not started.");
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
    page.navigate(
        FEED_URL,
        new Page.NavigateOptions().setTimeout(30_000).setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    try {
      page.bringToFront();
    } catch (RuntimeException ignored) {
      // The page is still usable when the window cannot be raised.
    }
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
      headless = !headed;
      if (headless) {
        note("This computer has no visible desktop, so capture cannot show a Chrome window.");
      }
    } catch (RuntimeException headedFailure) {
      log.warn("Headed Chrome did not start. Retrying headless.");
      context = launch(profile, true);
      headless = true;
      note("Chrome opened without a visible window. Choose This browser and load LinkedinFeedpost.");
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

  private void note(String message) {
    detail = message;
    journal.event(message);
  }

  private static String clip(String value) {
    if (value == null || value.isBlank()) {
      return "(blank)";
    }
    String trimmed = value.replaceAll("[\\r\\n]+", " ").trim();
    return trimmed.length() > 140 ? trimmed.substring(0, 140) : trimmed;
  }

  private static String brief(RuntimeException exception) {
    String message = exception.getMessage();
    if (message == null || message.isBlank()) {
      return "";
    }
    return message.length() > 180 ? message.substring(0, 180) : message;
  }

  static boolean desktopAvailable() {
    String os = System.getProperty("os.name", "").toLowerCase();
    if (os.contains("win") || os.contains("mac")) {
      return true;
    }
    return System.getenv("DISPLAY") != null || System.getenv("WAYLAND_DISPLAY") != null;
  }

  public FeedStatus collectSaved() {
    if (!enabled) {
      throw new RequestProblem(503, "Collection needs Chrome. It is turned off in this run.");
    }
    if (!running.compareAndSet(false, true)) {
      noteSaved("Start capture was clicked again while a capture is already running.");
      return savedStatus();
    }
    stopRequested = false;
    savedPhase = "starting";
    noteSaved("Start capture. Opening LinkedIn, then Saved items.");
    thread.submit(() -> {
      try {
        runSaved();
      } catch (RuntimeException exception) {
        savedPhase = "failed";
        String reason = brief(exception);
        noteSaved(headless
            ? "Capture failed with no visible window. Choose This browser and load LinkedinFeedpost. " + reason
            : "Capture failed. Sign in in the Chrome window that opened, then try again. " + reason);
        log.warn("Saved items collection stopped: {} {}", exception.getClass().getSimpleName(), reason);
      } finally {
        running.set(false);
      }
    });
    return savedStatus();
  }

  public FeedStatus openSaved() {
    if (!enabled) {
      throw new RequestProblem(503, "Opening Chrome is turned off in this run.");
    }
    if (!running.compareAndSet(false, true)) {
      return savedStatus();
    }
    stopRequested = false;
    savedPhase = "starting";
    savedDetail = "Opening Saved items.";
    thread.submit(() -> {
      try {
        openSavedOnly();
      } catch (RuntimeException exception) {
        savedPhase = "failed";
        noteSaved("Chrome could not open Saved items. " + brief(exception));
        log.warn("Opening Saved items stopped: {}", exception.getClass().getSimpleName());
      } finally {
        running.set(false);
      }
    });
    return savedStatus();
  }

  public FeedStatus stopSaved() {
    stopRequested = true;
    savedDetail = "Stopping after the current saved item.";
    if (!running.get() && "collecting".equals(savedPhase)) {
      savedPhase = "idle";
    }
    return savedStatus();
  }

  private void openSavedOnly() {
    Page page = openAt(HOME_URL);
    if (FeedSignIn.required(page.url(), page.title())) {
      savedPhase = "needs-login";
      savedDetail = "Sign in in the Chrome tab. LinkedinFeedpost does not see your password. Then click Start capture.";
      return;
    }
    reachSavedList(page);
    savedPhase = "idle";
    savedDetail = "Saved items is open. Click Start capture to copy each link.";
  }

  private void runSaved() {
    Page page = openAt(HOME_URL);
    noteSaved("Chrome is on " + clip(page.url()) + ". Title: " + clip(page.title()) + ".");
    if (FeedSignIn.required(page.url(), page.title())) {
      savedPhase = "needs-login";
      noteSaved(headless
          ? "Capture has no visible window, so you cannot sign in there. Choose This browser and load LinkedinFeedpost."
          : "Sign in in the Chrome window that opened. The password stays in Chrome. Then click Start capture.");
      return;
    }
    String opened = reachSavedList(page);
    savedPhase = "collecting";
    int saved = savedLinks.count();
    noteSaved("Reading saved posts and articles. " + saved + " already in the grid.");
    boolean articlesDone = opened.toLowerCase().contains("articles");
    Set<String> copied = new HashSet<>();
    Map<String, Integer> failed = new HashMap<>();
    int staleScrolls = 0;
    while (!stopRequested) {
      int marked = markSavedCards(page);
      Locator posts = page.locator("[data-deskpost-saved]");
      int count = marked;
      noteSaved("Cards on screen: " + count + ". Saved so far: " + saved + ".");
      boolean added = false;
      for (int index = 0; index < count && !stopRequested; index++) {
        Locator post = posts.nth(index);
        String marker = "saved:" + post.getAttribute("data-deskpost-saved");
        if (copied.contains(marker)) {
          continue;
        }
        if (copySaved(page, post)) {
          copied.add(marker);
          saved = savedLinks.count();
          added = true;
          savedDetail = "Copied " + saved + ".";
        } else {
          int fails = failed.merge(marker, 1, Integer::sum);
          if (fails >= 4) {
            copied.add(marker);
            noteSaved("Could not copy a saved item that stayed on screen.");
          } else {
            added = true;
          }
        }
      }
      if (!added) {
        staleScrolls++;
      } else {
        staleScrolls = 0;
      }
      if (staleScrolls >= 8) {
        if (!articlesDone) {
          articlesDone = true;
          String articles = clickText(page, "^Saved articles$");
          if (!articles.isBlank()) {
            noteSaved("Clicked " + articles + ".");
            staleScrolls = 0;
            copied.clear();
            failed.clear();
            page.waitForTimeout(1_500);
            continue;
          }
        }
        break;
      }
      page.evaluate("""
          (() => {
            const distance = Math.max(700, window.innerHeight - 120);
            const boxes = [document.scrollingElement, document.querySelector('main')];
            for (const box of boxes) {
              if (!box) continue;
              box.scrollTop = (box.scrollTop || 0) + distance;
            }
            window.scrollBy(0, distance);
          })()
          """);
      page.waitForTimeout(2_000);
    }
    if (stopRequested) {
      savedPhase = "idle";
      noteSaved("Stopped at " + savedLinks.count() + " copied saved items.");
      return;
    }
    savedPhase = "done";
    noteSaved(saved == 0
        ? "No saved links were copied. Stay signed in, open Saved items, and try again."
        : "Copied " + saved + " saved items.");
  }

  private String reachSavedList(Page page) {
    String saved = clickText(page, "^Saved items$");
    if (saved.isBlank()) {
      page.navigate(
          SAVED_POSTS_URL,
          new Page.NavigateOptions().setTimeout(30_000).setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
      noteSaved("Saved items was not on the left pane. Opened the saved posts page directly.");
    } else {
      noteSaved("Clicked Saved items.");
      page.waitForTimeout(2_000);
    }
    String list = clickText(page, "^Saved posts and articles$");
    if (list.isBlank()) {
      list = clickText(page, "^Saved posts$");
    }
    if (!list.isBlank()) {
      noteSaved("Clicked " + list + ".");
      page.waitForTimeout(1_500);
    }
    return list;
  }

  private boolean copySaved(Page page, Locator post) {
    try {
      post.scrollIntoViewIfNeeded();
    } catch (RuntimeException ignored) {
      // A card that is still laying out can still have a menu.
    }
    byte[] png = null;
    try {
      png = post.screenshot();
    } catch (RuntimeException ignored) {
      // The row is still useful without a picture.
    }
    String url = copySavedLink(page, post);
    dismiss(page);
    if (url == null) {
      return false;
    }
    try {
      savedLinks.add(url, png);
      journal.event("Saved item " + clip(url));
      return true;
    } catch (RequestProblem problem) {
      return false;
    }
  }

  private String copySavedLink(Page page, Locator post) {
    String token = "saved" + System.nanoTime();
    try {
      post.evaluate("(node, value) => node.setAttribute('data-deskpost-token', value)", token);
    } catch (RuntimeException exception) {
      return savedPermalink(post);
    }
    String copied = null;
    try {
      Object value = page.evaluate(
          """
          async (token) => {
            const card = document.querySelector('[data-deskpost-token="' + String(token).replace(/[^A-Za-z0-9_-]/g, '') + '"]');
            if (!card) return '';
            const menu = card.querySelector("button[aria-label*='More' i], button[aria-label*='control menu' i], button[aria-label*='actions' i], [data-view-name='feed-control-menu']");
            if (!menu) return '';
            let copied = '';
            const clipboard = navigator.clipboard;
            const original = clipboard && clipboard.writeText;
            if (clipboard && original) {
              clipboard.writeText = function (text) {
                copied = String(text || '');
                return original.call(clipboard, text);
              };
            }
            const onCopy = (event) => {
              try {
                const text = event.clipboardData && event.clipboardData.getData('text/plain');
                if (text) copied = text;
              } catch (error) {
                copied = copied || '';
              }
            };
            document.addEventListener('copy', onCopy, true);
            menu.click();
            await new Promise((resolve) => setTimeout(resolve, 500));
            const nodes = document.querySelectorAll("[role='menuitem'], button, a, span");
            let item = null;
            for (const node of nodes) {
              const text = (node.innerText || node.textContent || '').replace(/\\s+/g, ' ').trim();
              if (/^copy link\\b/i.test(text)) {
                item = node;
                break;
              }
            }
            if (item) item.click();
            await new Promise((resolve) => setTimeout(resolve, 600));
            document.removeEventListener('copy', onCopy, true);
            if (clipboard && original) clipboard.writeText = original;
            document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
            const dialog = document.querySelector("div[role='dialog'] input, input[aria-label*='link' i]");
            return (dialog && dialog.value) || copied || '';
          }
          """,
          token);
      copied = value == null ? null : deskpost.Links.savedLink(String.valueOf(value));
    } catch (RuntimeException exception) {
      dismiss(page);
    }
    if (copied != null) {
      return copied;
    }
    return savedPermalink(post);
  }

  private static String savedPermalink(Locator post) {
    Locator link = post.locator("a[href*='/feed/update/'], a[href*='/posts/'], a[href*='/pulse/'], a[href*='lnkd.in'], a[href^='https://']");
    if (link.count() == 0) {
      return null;
    }
    return deskpost.Links.savedLink(link.first().getAttribute("href"));
  }

  private int markSavedCards(Page page) {
    Object count = page.evaluate("""
        () => {
          document.querySelectorAll('[data-deskpost-saved]').forEach((node) => node.removeAttribute('data-deskpost-saved'));
          const buttons = [...document.querySelectorAll("button, [role='button'], [data-view-name='feed-control-menu']")];
          const menus = buttons.filter((button) => {
            const label = ((button.getAttribute('aria-label') || '') + ' ' + (button.innerText || '')).replace(/\\s+/g, ' ').trim();
            return /more|control menu|actions/i.test(label);
          });
          const used = new Set();
          let index = 0;
          for (const menu of menus) {
            let node = menu;
            for (let step = 0; step < 8 && node.parentElement; step++) {
              node = node.parentElement;
              if (node.offsetHeight > 100) break;
            }
            if (used.has(node)) continue;
            used.add(node);
            index += 1;
            node.setAttribute('data-deskpost-saved', String(index));
          }
          return index;
        }
        """);
    return count instanceof Number number ? number.intValue() : 0;
  }

  private String clickText(Page page, String pattern) {
    Object clicked = page.evaluate(
        """
        (pattern) => {
          const re = new RegExp(pattern, 'i');
          const nodes = document.querySelectorAll('a, button, [role="link"], [role="button"]');
          for (const node of nodes) {
            const text = (node.innerText || node.getAttribute('aria-label') || '').replace(/\\s+/g, ' ').trim();
            if (!text || text.length > 80 || !re.test(text)) continue;
            node.click();
            return text;
          }
          return '';
        }
        """,
        pattern);
    return clicked == null ? "" : String.valueOf(clicked);
  }

  private Page openAt(String url) {
    ensureBrowser();
    Page page = tabInOpenChrome();
    page.setDefaultTimeout(8_000);
    page.navigate(
        url,
        new Page.NavigateOptions().setTimeout(30_000).setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    try {
      page.bringToFront();
    } catch (RuntimeException ignored) {
      // The page is still usable when the window cannot be raised.
    }
    page.waitForTimeout(1_200);
    return page;
  }

  private void noteSaved(String message) {
    savedDetail = message;
    journal.event(message);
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
