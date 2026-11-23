const FEED_URL = "https://www.linkedin.com/feed/foryou/";

let stopCapture = false;
let stepTabId = null;
let stepWindowId = null;
let stepSeen = new Set();
let stepSaved = 0;

function fromThisDesk(url) {
  try {
    const parsed = new URL(url || "");
    if (parsed.protocol !== "http:" && parsed.protocol !== "https:") return false;
    const host = parsed.hostname.toLowerCase();
    if (host === "linkedin.com" || host === "www.linkedin.com" || host.endsWith(".linkedin.com")) return false;
    return true;
  } catch {
    return false;
  }
}

function deskOrigin(url) {
  if (!fromThisDesk(url)) return "";
  try {
    return new URL(url).origin;
  } catch {
    return "";
  }
}

function handleDeskMessage(message, sendResponse) {
  if (!message || message.type === "ping") {
    showConnection();
    sendResponse({ ok: true, attached: true });
    return;
  }
  if (message.type === "stop-capture") {
    stopCapture = true;
    sendResponse({ ok: true });
    return;
  }
  if (message.type === "open-foryou") {
    openFeedTab()
      .then(() => sendResponse({ ok: true, attached: true }))
      .catch(() => sendResponse({ ok: false }));
    return true;
  }
  if (message.type === "start-capture" || message.type === "capture-step") {
    const first = message.type === "start-capture" || message.first === true;
    if (message.type === "start-capture") stopCapture = false;
    const run = message.type === "start-capture" ? runCapture(message) : captureStep(Object.assign({}, message, { first }));
    run
      .then((result) => sendResponse(result))
      .catch(() => sendResponse({ ok: false, error: "Capture could not read the For you tab. Sign in if LinkedIn asks, then try again." }));
    return true;
  }
  sendResponse({ ok: false, error: "Unknown request." });
}

chrome.runtime.onMessageExternal.addListener((message, sender, sendResponse) => {
  if (!fromThisDesk(sender.url)) {
    sendResponse({ ok: false });
    return;
  }
  return handleDeskMessage(message, sendResponse);
});

chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  if (message && message.type === "connection") {
    showConnection()
      .then(sendResponse)
      .catch(() => sendResponse({ connected: false, detail: "Not connected. Start LinkedinFeedpost on this computer." }));
    return true;
  }
  const tabUrl = sender && sender.tab && sender.tab.url;
  if (!fromThisDesk(tabUrl)) return;
  if (message && message.baseUrl && deskOrigin(message.baseUrl) !== deskOrigin(tabUrl)) {
    sendResponse({ ok: false, error: "The desk address does not match this page." });
    return;
  }
  return handleDeskMessage(message, sendResponse);
});

chrome.runtime.onInstalled.addListener(() => {
  chrome.alarms.create("deskpost-connection", { periodInMinutes: 1 });
  showConnection();
});

chrome.runtime.onStartup.addListener(() => {
  showConnection();
});

chrome.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === "deskpost-connection") showConnection();
});

chrome.storage.onChanged.addListener((changes, area) => {
  if (area === "local" && (changes.baseUrl || changes.token)) showConnection();
});

function allowedBase(raw) {
  try {
    const url = new URL(raw || "http://127.0.0.1:8744");
    if (url.protocol !== "http:" && url.protocol !== "https:") return "";
    const host = url.hostname.toLowerCase();
    if (host === "linkedin.com" || host === "www.linkedin.com" || host.endsWith(".linkedin.com")) return "";
    return url.origin;
  } catch {
    return "";
  }
}

async function connectionState() {
  const stored = await chrome.storage.local.get(["baseUrl", "token"]);
  const origin = allowedBase(stored.baseUrl);
  const token = typeof stored.token === "string" ? stored.token.trim() : "";
  if (!origin) {
    return { connected: false, detail: "Not connected. Set the LinkedinFeedpost address in options." };
  }
  if (token.length < 8) {
    return { connected: false, detail: "Not connected. Paste the local key from the desk into options." };
  }
  try {
    const response = await fetch(origin + "/api/health", {
      headers: { "X-Deskpost-Token": token },
      cache: "no-store"
    });
    if (response.status === 401) {
      return { connected: false, detail: "Not connected. The local key does not match LinkedinFeedpost." };
    }
    if (!response.ok) {
      return { connected: false, detail: "Not connected. LinkedinFeedpost did not answer." };
    }
    return { connected: true, detail: "Connected to LinkedinFeedpost on this computer." };
  } catch {
    return { connected: false, detail: "Not connected. Start LinkedinFeedpost on this computer." };
  }
}

async function showConnection() {
  const state = await connectionState();
  const text = state.connected ? "On" : "Off";
  const color = state.connected ? "#1b7f4a" : "#9a3412";
  await chrome.action.setBadgeText({ text });
  await chrome.action.setBadgeBackgroundColor({ color });
  await chrome.action.setTitle({
    title: state.connected ? "Connected to LinkedinFeedpost" : "Not connected to LinkedinFeedpost"
  });
  return state;
}

function openFeedTab() {
  return chrome.windows.getLastFocused({ windowTypes: ["normal"] }).then((win) => {
    if (win && typeof win.id === "number") {
      return chrome.tabs.create({ windowId: win.id, url: FEED_URL, active: true });
    }
    return chrome.windows.create({ url: FEED_URL, focused: true, type: "normal" }).then((created) => {
      return created && created.tabs && created.tabs[0];
    });
  });
}

function delay(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function waitForLoad(tabId) {
  return new Promise((resolve) => {
    let settled = false;
    const finish = () => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      chrome.tabs.onUpdated.removeListener(onUpdated);
      resolve();
    };
    const timer = setTimeout(finish, 20000);
    function onUpdated(id, info) {
      if (id === tabId && info.status === "complete") finish();
    }
    chrome.tabs.onUpdated.addListener(onUpdated);
    chrome.tabs.get(tabId, (tab) => {
      if (chrome.runtime.lastError) return;
      if (tab && tab.status === "complete") finish();
    });
  });
}

function readVisiblePosts() {
  const path = location.pathname || "";
  const title = document.title || "";
  const login = path.startsWith("/login")
    || path.startsWith("/authwall")
    || path.startsWith("/checkpoint")
    || path.startsWith("/uas/")
    || /sign in|join linkedin/i.test(title);
  if (login) return { needsLogin: true, items: [] };
  const cards = [...document.querySelectorAll(
    "div.feed-shared-update-v2, div[data-urn*='urn:li:activity'], div[data-urn*='urn:li:share'], div[data-urn*='urn:li:ugcPost'], div[data-id*='urn:li:activity'], article"
  )];
  const items = [];
  const seen = new Set();
  for (const card of cards) {
    const urn = card.getAttribute("data-urn") || "";
    const anchor = card.querySelector("a[href*='/feed/update/'], a[href*='/posts/']");
    let url = anchor && anchor.href ? anchor.href : "";
    if (!url && urn.startsWith("urn:li:")) {
      url = "https://www.linkedin.com/feed/update/" + encodeURIComponent(urn) + "/";
    }
    if (!url || seen.has(url)) continue;
    seen.add(url);
    const index = items.length;
    card.setAttribute("data-deskpost-index", String(index));
    items.push({ url, index });
  }
  if (items.length === 0) {
    for (const anchor of document.querySelectorAll("a[href*='/feed/update/'], a[href*='/posts/']")) {
      if (!anchor.href || seen.has(anchor.href)) continue;
      seen.add(anchor.href);
      items.push({ url: anchor.href, index: items.length });
    }
  }
  return { needsLogin: false, items };
}

function focusPost(index) {
  const card = document.querySelector(`[data-deskpost-index="${index}"]`);
  if (!card) return false;
  card.scrollIntoView({ block: "center" });
  return true;
}

async function savePost(origin, token, postUrl, dataUrl) {
  const snapshot = typeof dataUrl === "string" && dataUrl.includes(",") ? dataUrl.split(",")[1] : "";
  const response = await fetch(origin + "/api/feed", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Deskpost-Token": token
    },
    body: JSON.stringify({ postUrl, snapshot })
  });
  if (response.status === 409) return "duplicate";
  if (response.status === 400) {
    const data = await response.json().catch(() => ({}));
    if (String(data.error || "").includes("100")) return "full";
    return "skip";
  }
  if (!response.ok) {
    const data = await response.json().catch(() => ({}));
    throw new Error(data.error || "LinkedinFeedpost refused a post.");
  }
  return "saved";
}

async function report(origin, token, message) {
  try {
    await fetch(origin + "/api/feed/log", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Deskpost-Token": token
      },
      body: JSON.stringify({ message })
    });
  } catch {
    // Capture continues when the log cannot be stored.
  }
}

function captureArgs(message) {
  const origin = deskOrigin(message && message.baseUrl);
  const token = message && typeof message.token === "string" ? message.token.trim() : "";
  if (!origin || token.length < 8 || token.length > 200) {
    return null;
  }
  return { origin, token };
}

async function captureStep(message) {
  const args = captureArgs(message);
  if (!args) {
    return { ok: false, error: "LinkedinFeedpost did not send a local key. Reload this page and try again." };
  }
  const { origin, token } = args;
  if (message && message.first) {
    stepSeen = new Set();
    stepSaved = 0;
    stopCapture = false;
    await report(origin, token, "LinkedinFeedpost received Start capture in this Chrome.");
    const tab = await openFeedTab();
    stepTabId = tab && tab.id;
    stepWindowId = tab && tab.windowId;
    if (!stepTabId) {
      await report(origin, token, "LinkedinFeedpost could not open a For you tab.");
      return { ok: false, error: "Could not open For you in this Chrome." };
    }
    await report(origin, token, "LinkedinFeedpost opened For you in a tab and is waiting for it to load.");
    await waitForLoad(stepTabId);
    await delay(2000);
  }
  if (!stepTabId) {
    return { ok: false, error: "Click Start capture again. The For you tab is not open." };
  }
  if (stopCapture) {
    const detail = `Stopped at ${stepSaved} copied posts.`;
    await report(origin, token, detail);
    return { ok: true, done: true, saved: stepSaved, added: 0, detail };
  }
  let page = null;
  for (let attempt = 0; attempt < 4; attempt++) {
    const read = await chrome.scripting.executeScript({ target: { tabId: stepTabId }, func: readVisiblePosts });
    page = read && read[0] && read[0].result;
    if (!page) break;
    if (page.needsLogin || (page.items && page.items.length)) break;
    await delay(1000);
  }
  if (!page) {
    await report(origin, token, "LinkedinFeedpost could not read the For you tab.");
    return { ok: false, error: "Could not read the For you tab." };
  }
  const visible = (page.items && page.items.length) || 0;
  await report(origin, token, "LinkedinFeedpost sees " + visible + " posts on screen. Saved " + stepSaved + ".");
  if (page.needsLogin) {
    const detail = "Sign in on the LinkedIn tab in this Chrome. The password stays in Chrome. Then click Start capture.";
    await report(origin, token, detail);
    return { ok: true, done: true, saved: stepSaved, added: 0, detail };
  }
  let added = 0;
  for (const item of page.items || []) {
    if (stopCapture || stepSaved >= 100 || added >= 4) break;
    if (!item || !item.url || stepSeen.has(item.url)) continue;
    stepSeen.add(item.url);
    if (typeof item.index === "number") {
      await chrome.scripting.executeScript({ target: { tabId: stepTabId }, func: focusPost, args: [item.index] });
      await delay(200);
    }
    let dataUrl = "";
    try {
      dataUrl = await chrome.tabs.captureVisibleTab(stepWindowId, { format: "png" });
    } catch {
      dataUrl = "";
    }
    let outcome = await savePost(origin, token, item.url, dataUrl);
    if (outcome === "skip" && dataUrl) outcome = await savePost(origin, token, item.url, "");
    if (outcome === "full") {
      const detail = `Copied ${stepSaved} posts. The grid stops at 100.`;
      await report(origin, token, detail);
      return { ok: true, done: true, saved: stepSaved, added, detail };
    }
    if (outcome === "saved") {
      stepSaved += 1;
      added += 1;
      await report(origin, token, "Saved " + item.url);
    }
  }
  if (stepSaved >= 100) {
    const detail = `Copied ${stepSaved} posts. The grid stops at 100.`;
    await report(origin, token, detail);
    return { ok: true, done: true, saved: stepSaved, added, detail };
  }
  await chrome.scripting.executeScript({
    target: { tabId: stepTabId },
    func: () => window.scrollBy(0, Math.max(900, window.innerHeight))
  });
  return {
    ok: true,
    done: false,
    saved: stepSaved,
    added,
    detail: `Saved ${stepSaved}. Looking for the next posts.`
  };
}

async function runCapture(message) {
  let empty = 0;
  let last = null;
  for (let step = 0; step < 40 && empty < 6 && !stopCapture; step++) {
    last = await captureStep(Object.assign({}, message, { first: step === 0 }));
    if (!last || last.ok !== true || last.done) return last;
    if (!last.added) empty += 1;
    else empty = 0;
  }
  const saved = last && last.saved ? last.saved : 0;
  const detail = stopCapture
    ? `Stopped at ${saved} copied posts.`
    : saved
      ? `Copied ${saved} posts from this Chrome.`
      : "No posts were copied. Stay signed in on For you in this Chrome and try again.";
  const args = captureArgs(message);
  if (args) await report(args.origin, args.token, detail);
  return { ok: true, done: true, saved, added: 0, detail };
}
