package deskpost.service;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.LoadState;
import deskpost.RequestProblem;
import deskpost.config.DeskpostProperties;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class PreviewService {

  private static final Logger log = LoggerFactory.getLogger(PreviewService.class);

  private final boolean enabled;
  private final ExecutorService thread = Executors.newSingleThreadExecutor(runnable -> {
    Thread worker = new Thread(runnable, "deskpost-chrome");
    worker.setDaemon(true);
    return worker;
  });

  private Playwright playwright;
  private Browser browser;
  private volatile String browserState;
  private volatile String detail;

  public PreviewService(DeskpostProperties properties) {
    this.enabled = properties.isBrowser();
    if (enabled) {
      this.browserState = "starting";
      this.detail = "Checking headless Chrome.";
    } else {
      this.browserState = "unavailable";
      this.detail = "Browser snapshots are off. The on-screen preview still works.";
    }
  }

  @EventListener(ApplicationReadyEvent.class)
  public void start() {
    if (!enabled) {
      return;
    }
    thread.submit(this::launch);
  }

  public String browserState() {
    return browserState;
  }

  public String detail() {
    return detail;
  }

  public byte[] snapshot(String displayName, String headline, String composed) {
    if (!enabled) {
      throw new RequestProblem(503, "Browser snapshots are off. The on-screen preview still works.");
    }
    String html = PreviewMarkup.document(cardCss(), displayName, headline, composed, PostText.count(composed));
    return onBrowser(() -> {
      if (browser == null) {
        throw new RequestProblem(503, detail);
      }
      try (Page page = browser.newPage()) {
        page.setViewportSize(760, 1100);
        page.setContent(html);
        page.waitForLoadState(LoadState.DOMCONTENTLOADED);
        return page.locator("article.feed-card").screenshot();
      }
    });
  }

  private void launch() {
    try {
      playwright = Playwright.create(driverOptions(true));
      try {
        browser = openChrome();
        markReady("Headless Chrome is ready for snapshots.");
        return;
      } catch (RuntimeException chromeFailure) {
        log.warn("Installed Chrome could not start. Trying Playwright Chromium.");
        closeBrowserQuietly();
        playwright = Playwright.create(driverOptions(false));
        browser = openBundledChromium();
        markReady("Headless Chromium is ready for snapshots.");
      }
    } catch (RuntimeException failure) {
      browserState = "unavailable";
      detail = "The on-screen preview works. Snapshots need Chrome or the Playwright Chromium runtime.";
      log.warn("Snapshot browser is unavailable.");
    }
  }

  private void markReady(String message) {
    browserState = "ready";
    detail = message;
    log.info(message);
  }

  private static Playwright.CreateOptions driverOptions(boolean skipBrowserDownload) {
    Map<String, String> env = new HashMap<>(System.getenv());
    if (skipBrowserDownload) {
      env.put("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
    } else {
      env.remove("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD");
    }
    return new Playwright.CreateOptions().setEnv(env);
  }

  private void closeBrowserQuietly() {
    try {
      if (browser != null) {
        browser.close();
      }
    } catch (RuntimeException ignored) {
      // Trying the next browser.
    }
    browser = null;
    try {
      if (playwright != null) {
        playwright.close();
      }
    } catch (RuntimeException ignored) {
      // Trying the next browser.
    }
    playwright = null;
  }

  private Browser openChrome() {
    return playwright.chromium().launch(launchOptions().setChannel("chrome"));
  }

  private Browser openBundledChromium() {
    return playwright.chromium().launch(launchOptions());
  }

  private static BrowserType.LaunchOptions launchOptions() {
    // The snapshot document is markup this app generated. These flags let Chrome
    // start in a container, where the default sandbox often cannot.
    return new BrowserType.LaunchOptions()
        .setHeadless(true)
        .setArgs(List.of(
            "--no-sandbox",
            "--disable-dev-shm-usage",
            "--disable-gpu",
            "--no-first-run",
            "--no-default-browser-check"));
  }

  private String cardCss() {
    try {
      byte[] bytes = new ClassPathResource("static/css/preview.css").getContentAsByteArray();
      return new String(bytes, StandardCharsets.UTF_8);
    } catch (IOException exception) {
      return "";
    }
  }

  private <T> T onBrowser(Callable<T> work) {
    try {
      return thread.submit(work).get(45, TimeUnit.SECONDS);
    } catch (TimeoutException exception) {
      throw new RequestProblem(504, "Chrome took too long to snapshot.");
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new RequestProblem(503, "Snapshot interrupted.");
    } catch (ExecutionException exception) {
      Throwable cause = exception.getCause();
      if (cause instanceof RequestProblem problem) {
        throw problem;
      }
      log.warn("Snapshot failed.");
      throw new RequestProblem(503, "Chrome could not render the snapshot.");
    }
  }

  @PreDestroy
  public void stop() {
    thread.submit(() -> {
      try {
        if (browser != null) {
          browser.close();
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
