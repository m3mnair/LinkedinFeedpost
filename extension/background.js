const FEED_URL = "https://www.linkedin.com/feed/foryou/";

function fromThisDesk(url) {
  try {
    const parsed = new URL(url || "");
    if (parsed.protocol !== "http:" && parsed.protocol !== "https:") return false;
    return parsed.hostname === "localhost" || parsed.hostname === "127.0.0.1";
  } catch {
    return false;
  }
}

chrome.runtime.onMessageExternal.addListener((message, sender, sendResponse) => {
  if (!fromThisDesk(sender.url)) {
    sendResponse({ ok: false });
    return;
  }
  if (!message || message.type === "ping") {
    sendResponse({ ok: true, attached: true });
    return;
  }
  if (message.type !== "open-foryou") {
    sendResponse({ ok: false });
    return;
  }
  openFeedTab()
    .then(() => sendResponse({ ok: true, attached: true }))
    .catch(() => sendResponse({ ok: false }));
  return true;
});

function openFeedTab() {
  return chrome.windows.getLastFocused({ windowTypes: ["normal"] }).then((win) => {
    if (win && typeof win.id === "number") {
      return chrome.tabs.create({ windowId: win.id, url: FEED_URL, active: true });
    }
    return chrome.windows.create({ url: FEED_URL, focused: true, type: "normal" });
  });
}
