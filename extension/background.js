const FEED_URL = "https://www.linkedin.com/feed/foryou/";

let stopCapture = false;
let stepTabId = null;
let stepWindowId = null;
let stepSeen = new Set();
let stepSaved = 0;
let stepNoted = "";
let stepSnapTabId = null;
let quietScrolls = 0;
let lastFeedHeight = 0;
let lastFeedCount = 0;
const stepMisses = new Map();
let stepKind = "feed";
let stepArticlesDone = false;
let stepOpenNote = "";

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
  if (message.type === "open-foryou" || message.type === "open-saved") {
    const open = message.type === "open-saved" ? openSavedTab() : openFeedTab();
    open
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

function openUrl(url) {
  return chrome.windows.getLastFocused({ windowTypes: ["normal"] }).then((win) => {
    if (win && typeof win.id === "number") {
      return chrome.tabs.create({ windowId: win.id, url, active: true });
    }
    return chrome.windows.create({ url, focused: true, type: "normal" }).then((created) => {
      return created && created.tabs && created.tabs[0];
    });
  });
}

function openFeedTab() {
  return openUrl(FEED_URL);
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
  function deepQuery(selector, root) {
    const found = [];
    const visit = (node) => {
      if (!node || !node.querySelectorAll) return;
      node.querySelectorAll(selector).forEach((element) => found.push(element));
      node.querySelectorAll("*").forEach((element) => {
        if (element.shadowRoot) visit(element.shadowRoot);
      });
    };
    visit(root || document);
    return found;
  }

  const path = location.pathname || "";
  const title = document.title || "";
  const login = path.startsWith("/login")
    || path.startsWith("/authwall")
    || path.startsWith("/checkpoint")
    || path.startsWith("/uas/")
    || /sign in|join linkedin/i.test(title);
  if (login) return { needsLogin: true, items: [], title, url: location.href };
  const storedNode = document.getElementById("deskpost-feed-urls");
  let stored = [];
  try {
    stored = JSON.parse((storedNode && storedNode.textContent) || "[]");
  } catch (error) {
    stored = [];
  }
  const selector = [
    "[data-view-name='feed-full-update']",
    "[componentkey*='FeedType_MAIN_FEED']",
    "div.feed-shared-update-v2",
    "div[data-urn*='urn:li:activity']",
    "div[data-urn*='urn:li:share']",
    "div[data-urn*='urn:li:ugcPost']",
    "div[data-id*='urn:li:activity']",
    "article"
  ].join(", ");
  let cards = deepQuery(selector).filter((card, index, all) => {
    return !all.some((other) => other !== card && other.contains(card));
  });
  if (cards.length === 0) {
    cards = deepQuery("[data-view-name='feed-control-menu'], button[aria-label*='control menu' i]").map((menu) => {
      let node = menu;
      for (let step = 0; step < 8 && node.parentElement; step++) {
        node = node.parentElement;
        if (node.offsetHeight > 160) return node;
      }
      return menu.parentElement || menu;
    }).filter(Boolean);
  }
  const items = [];
  const seen = new Set();
  if (Array.isArray(stored)) {
    stored.forEach((url) => {
      if (typeof url !== "string" || url.indexOf("linkedin.com/feed/update/") === -1 || seen.has(url)) return;
      seen.add(url);
      items.push({ url, token: "" });
    });
  }
  cards.forEach((card) => {
    const html = card.outerHTML || "";
    const urn = html.match(/urn:li:(?:activity|share|ugcPost):\d{6,}|urn:li:groupPost:\d+-\d{6,}/);
    const comment = html.match(/urn:li:comment:\((activity|share|ugcPost):(\d{6,})/);
    const anchor = card.querySelector && card.querySelector("a[href*='/feed/update/'], a[href*='/posts/'], a[href*='/feed/update/urn']");
    let url = anchor && anchor.href ? anchor.href : "";
    if (!url && urn) url = "https://www.linkedin.com/feed/update/" + urn[0] + "/";
    if (!url && comment) url = "https://www.linkedin.com/feed/update/urn:li:" + comment[1] + ":" + comment[2] + "/";
    if (url && seen.has(url)) return;
    if (url) seen.add(url);
    const rawToken = card.getAttribute("componentkey") || card.getAttribute("data-urn") || "card";
    const token = (String(rawToken).replace(/[^A-Za-z0-9_-]/g, "").slice(0, 60) || "card") + "-" + items.length;
    if (card.setAttribute) card.setAttribute("data-deskpost-token", token);
    items.push({ url, token });
  });
  const pageText = document.body ? document.body.innerText : "";
  const tail = pageText.slice(-1500);
  const atEnd = /reached the end of your feed|you.?re all caught up/i.test(tail);
  const height = (document.scrollingElement && document.scrollingElement.scrollHeight)
    || document.documentElement.scrollHeight
    || 0;
  return { needsLogin: false, items, title, url: location.href, atEnd, height };
}

function readSavedCards() {
  const path = location.pathname || "";
  const title = document.title || "";
  const login = path.startsWith("/login")
    || path.startsWith("/authwall")
    || path.startsWith("/checkpoint")
    || path.startsWith("/uas/")
    || /sign in|join linkedin/i.test(title);
  if (login) return { needsLogin: true, items: [], title, url: location.href };
  const buttons = Array.from(document.querySelectorAll("button, [role='button'], [data-view-name='feed-control-menu']"));
  const menus = buttons.filter((button) => {
    const label = ((button.getAttribute("aria-label") || "") + " " + (button.innerText || "")).replace(/\s+/g, " ").trim();
    return /more|control menu|actions/i.test(label);
  });
  const cards = [];
  const used = new Set();
  menus.forEach((menu) => {
    let node = menu;
    for (let step = 0; step < 8 && node.parentElement; step++) {
      node = node.parentElement;
      if (node.offsetHeight > 100) break;
    }
    if (used.has(node)) return;
    used.add(node);
    cards.push(node);
  });
  const items = [];
  const seen = new Set();
  cards.forEach((card) => {
    const html = card.outerHTML || "";
    const urn = html.match(/urn:li:(?:activity|share|ugcPost):\d{6,}|urn:li:groupPost:\d+-\d{6,}/);
    const anchor = card.querySelector && card.querySelector("a[href*='/feed/update/'], a[href*='/posts/'], a[href*='/pulse/'], a[href*='lnkd.in']");
    let url = anchor && anchor.href ? anchor.href : "";
    if (!url && urn) url = "https://www.linkedin.com/feed/update/" + urn[0] + "/";
    if (url && seen.has(url)) return;
    if (url) seen.add(url);
    const rawToken = card.getAttribute("componentkey") || card.getAttribute("data-urn") || "saved";
    const token = (String(rawToken).replace(/[^A-Za-z0-9_-]/g, "").slice(0, 60) || "saved") + "-" + items.length;
    if (card.setAttribute) card.setAttribute("data-deskpost-token", token);
    items.push({ url, token });
  });
  const pageText = document.body ? document.body.innerText : "";
  const tail = pageText.slice(-1500);
  const atEnd = /no saved (posts|articles|items)|you haven.?t saved|nothing saved yet/i.test(tail);
  const height = (document.scrollingElement && document.scrollingElement.scrollHeight)
    || document.documentElement.scrollHeight
    || 0;
  return { needsLogin: false, items, title, url: location.href, atEnd, height };
}

function copySavedLink(token) {
  const card = document.querySelector('[data-deskpost-token="' + token + '"]');
  if (!card) return "";
  const menu = card.querySelector("button[aria-label*='More' i], button[aria-label*='control menu' i], button[aria-label*='actions' i], [data-view-name='feed-control-menu']");
  if (!menu) return "";
  return new Promise((resolve) => {
    let copied = "";
    const clipboard = navigator.clipboard;
    const original = clipboard && clipboard.writeText;
    if (clipboard && original) {
      clipboard.writeText = function (text) {
        copied = String(text || "");
        return original.call(clipboard, text);
      };
    }
    const onCopy = (event) => {
      try {
        const text = event.clipboardData && (event.clipboardData.getData("text/plain") || event.clipboardData.getData("text"));
        if (text) copied = text;
      } catch (error) {
        copied = copied || "";
      }
    };
    document.addEventListener("copy", onCopy, true);
    const finish = (value) => {
      document.removeEventListener("copy", onCopy, true);
      if (clipboard && original) clipboard.writeText = original;
      document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      resolve(value || copied || "");
    };
    menu.click();
    window.setTimeout(() => {
      const nodes = document.querySelectorAll("[role='menuitem'], button, a, span");
      let item = null;
      for (const node of nodes) {
        const text = (node.innerText || node.textContent || "").replace(/\s+/g, " ").trim();
        if (/^copy link\b/i.test(text)) {
          item = node;
          break;
        }
      }
      if (!item) {
        finish("");
        return;
      }
      item.click();
      window.setTimeout(() => {
        const dialog = document.querySelector("div[role='dialog'] input, input[aria-label*='link' i]");
        finish((dialog && dialog.value) || copied || "");
      }, 600);
    }, 400);
  });
}

function copyLinkFromCard(token) {
  const card = document.querySelector('[data-deskpost-token="' + token + '"]');
  if (!card) return "";
  const menu = card.querySelector("[data-view-name='feed-control-menu'], button[aria-label*='control menu' i], button[aria-label*='More actions' i]");
  if (!menu) return "";
  return new Promise((resolve) => {
    let copied = "";
    const clipboard = navigator.clipboard;
    const original = clipboard && clipboard.writeText;
    if (clipboard && original) {
      clipboard.writeText = function (text) {
        copied = String(text || "");
        return original.call(clipboard, text);
      };
    }
    const onCopy = (event) => {
      try {
        const text = event.clipboardData && (event.clipboardData.getData("text/plain") || event.clipboardData.getData("text"));
        if (text) copied = text;
      } catch (error) {
        copied = copied || "";
      }
    };
    document.addEventListener("copy", onCopy, true);
    const finish = (value) => {
      document.removeEventListener("copy", onCopy, true);
      if (clipboard && original) clipboard.writeText = original;
      document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      resolve(value || copied || "");
    };
    menu.click();
    window.setTimeout(() => {
      const nodes = document.querySelectorAll("[role='menuitem'], button, a, span");
      let item = null;
      for (const node of nodes) {
        const text = (node.innerText || node.textContent || "").replace(/\s+/g, " ").trim();
        if (/^copy link( to post)?$/i.test(text)) {
          item = node;
          break;
        }
      }
      if (!item) {
        finish("");
        return;
      }
      item.click();
      window.setTimeout(() => {
        const dialog = document.querySelector("div[role='dialog'] input, input[aria-label*='link' i]");
        finish((dialog && dialog.value) || copied || "");
      }, 600);
    }, 400);
  });
}

function linkedInPostUrl(raw) {
  const match = String(raw || "").match(/https:\/\/(?:(?:www\.)?linkedin\.com|lnkd\.in)\/[^\s)"]+/i);
  if (!match) return "";
  try {
    const url = new URL(match[0]);
    const host = url.hostname.toLowerCase();
    const linkedin = host === "linkedin.com" || host === "www.linkedin.com" || host.endsWith(".linkedin.com");
    const shortener = host === "lnkd.in" || host.endsWith(".lnkd.in");
    if (!linkedin && !shortener) return "";
    return url.toString();
  } catch {
    return "";
  }
}

function savedItemUrl(raw) {
  const linkedin = linkedInPostUrl(raw);
  if (linkedin) {
    try {
      const path = new URL(linkedin).pathname.toLowerCase();
      if (path === "/" || path === "/feed" || path === "/feed/" || path.startsWith("/my-items") || path.startsWith("/login")) return "";
    } catch {
      return "";
    }
    return linkedin;
  }
  const match = String(raw || "").match(/https:\/\/[^\s)"]+/i);
  if (!match) return "";
  try {
    const url = new URL(match[0]);
    if (url.protocol !== "https:" || url.username || url.password) return "";
    return url.toString();
  } catch {
    return "";
  }
}

function clickControl(patternSource) {
  let pattern;
  try {
    pattern = new RegExp(patternSource, "i");
  } catch {
    return "";
  }
  const nodes = document.querySelectorAll("a, button, [role='link'], [role='button']");
  for (const node of nodes) {
    const text = (node.innerText || node.getAttribute("aria-label") || "").replace(/\s+/g, " ").trim();
    if (!text || text.length > 80 || !pattern.test(text)) continue;
    node.click();
    return text;
  }
  return "";
}

async function runClick(tabId, pattern) {
  const result = await chrome.scripting.executeScript({
    target: { tabId },
    func: clickControl,
    args: [pattern]
  });
  return (result && result[0] && result[0].result) || "";
}

async function openSavedTab() {
  const tab = await openUrl("https://www.linkedin.com/feed/");
  if (!tab || !tab.id) return tab;
  await waitForLoad(tab.id);
  await delay(1800);
  const notes = [];
  const saved = await runClick(tab.id, "^Saved items$");
  if (!saved) {
    notes.push("Saved items was not on the left pane. Opened the saved posts page directly.");
    await chrome.tabs.update(tab.id, { url: "https://www.linkedin.com/my-items/saved-posts/", active: true });
    await waitForLoad(tab.id);
    await delay(1500);
  } else {
    notes.push("Clicked " + saved + ".");
    await delay(2000);
  }
  let list = await runClick(tab.id, "^Saved posts and articles$");
  if (!list) list = await runClick(tab.id, "^Saved posts$");
  if (list) notes.push("Clicked " + list + ".");
  if (list && /articles/i.test(list)) stepArticlesDone = true;
  stepOpenNote = notes.join(" ");
  await delay(1500);
  return tab;
}

function focusPost(index) {
  const card = document.querySelector(`[data-deskpost-index="${index}"]`);
  if (!card) return false;
  card.scrollIntoView({ block: "center" });
  return true;
}

async function savePost(origin, token, postUrl, dataUrl, apiRoot) {
  const snapshot = typeof dataUrl === "string" && dataUrl.includes(",") ? dataUrl.split(",")[1] : "";
  const response = await fetch(origin + (apiRoot || "/api/feed"), {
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
    return "skip";
  }
  if (!response.ok) {
    const data = await response.json().catch(() => ({}));
    throw new Error(data.error || "LinkedinFeedpost refused a post.");
  }
  const data = await response.json().catch(() => ({}));
  return data.snapshotReady ? "saved" : "link";
}

function bytesToBase64(bytes) {
  let binary = "";
  for (let index = 0; index < bytes.length; index += 1) {
    binary += String.fromCharCode(bytes[index]);
  }
  return btoa(binary);
}

async function shrinkSnapshot(dataUrl) {
  const blob = await (await fetch(dataUrl)).blob();
  const bitmap = await createImageBitmap(blob);
  let width = bitmap.width;
  let height = bitmap.height;
  if (width > 960) {
    height = Math.max(1, Math.round(height * (960 / width)));
    width = 960;
  }
  const canvas = new OffscreenCanvas(width, height);
  canvas.getContext("2d").drawImage(bitmap, 0, 0, width, height);
  let out = await canvas.convertToBlob({ type: "image/png" });
  if (out.size > 1400000) {
    width = Math.max(1, Math.round(width * 0.6));
    height = Math.max(1, Math.round(height * 0.6));
    const smaller = new OffscreenCanvas(width, height);
    smaller.getContext("2d").drawImage(bitmap, 0, 0, width, height);
    out = await smaller.convertToBlob({ type: "image/png" });
  }
  bitmap.close();
  const bytes = new Uint8Array(await out.arrayBuffer());
  return "data:image/png;base64," + bytesToBase64(bytes);
}

async function capturePost(postUrl) {
  if (!stepWindowId) return "";
  try {
    await chrome.windows.update(stepWindowId, { focused: true });
  } catch {
    // The tab can still be captured when the window is already in front.
  }
  if (!stepSnapTabId) {
    const created = await chrome.tabs.create({ windowId: stepWindowId, url: postUrl, active: true });
    stepSnapTabId = created && created.id;
  } else {
    await chrome.tabs.update(stepSnapTabId, { url: postUrl, active: true });
  }
  if (!stepSnapTabId) return "";
  await waitForLoad(stepSnapTabId);
  await delay(1500);
  const shot = await chrome.tabs.captureVisibleTab(stepWindowId, { format: "png" });
  if (!shot) return "";
  return shrinkSnapshot(shot);
}

async function report(origin, token, message, apiRoot) {
  try {
    await fetch(origin + (apiRoot ? apiRoot + "/log" : "/api/feed/log"), {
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
  const savedPage = message && message.page === "saved";
  const apiRoot = savedPage ? "/api/saved" : "/api/feed";
  const parseUrl = savedPage ? savedItemUrl : linkedInPostUrl;
  const place = savedPage ? "Saved items" : "For you";
  if (message && message.first) {
    stepSeen = new Set();
    stepSaved = 0;
    stepNoted = "";
    stepSnapTabId = null;
    quietScrolls = 0;
    lastFeedHeight = 0;
    lastFeedCount = 0;
    stepMisses.clear();
    stepKind = savedPage ? "saved" : "feed";
    stepArticlesDone = false;
    stepOpenNote = "";
    stopCapture = false;
    await report(origin, token, savedPage
      ? "LinkedinFeedpost received Start capture for Saved items."
      : "LinkedinFeedpost received Start capture in this Chrome.", apiRoot);
    const tab = savedPage ? await openSavedTab() : await openFeedTab();
    stepTabId = tab && tab.id;
    stepWindowId = tab && tab.windowId;
    if (!stepTabId) {
      await report(origin, token, "LinkedinFeedpost could not open a " + place + " tab.", apiRoot);
      return { ok: false, error: "Could not open " + place + " in this Chrome." };
    }
    await report(origin, token, savedPage
      ? (stepOpenNote || "LinkedinFeedpost clicked Saved items, then Saved posts and articles.")
      : "LinkedinFeedpost opened For you in a tab and is waiting for it to load.", apiRoot);
    await waitForLoad(stepTabId);
    await delay(2000);
  }
  if (!stepTabId) {
    return { ok: false, error: "Click Start capture again. The " + place + " tab is not open." };
  }
  if (stopCapture) {
    const detail = `Stopped at ${stepSaved} copied posts.`;
    await report(origin, token, detail, apiRoot);
    return { ok: true, done: true, saved: stepSaved, added: 0, detail };
  }
  let page = null;
  for (let attempt = 0; attempt < 4; attempt++) {
    const read = await chrome.scripting.executeScript({
      target: { tabId: stepTabId },
      func: savedPage ? readSavedCards : readVisiblePosts
    });
    page = read && read[0] && read[0].result;
    if (!page) break;
    if (page.needsLogin || (page.items && page.items.length)) break;
    await delay(1000);
  }
  if (!page) {
    await report(origin, token, "LinkedinFeedpost could not read the " + place + " tab.", apiRoot);
    return { ok: false, error: "Could not read the " + place + " tab." };
  }
  const visible = (page.items && page.items.length) || 0;
  const where = (page.title || "LinkedIn") + " " + (page.url || "");
  const noteLine = savedPage
    ? "LinkedinFeedpost found " + visible + " saved items. Copied " + stepSaved + ". " + where
    : "LinkedinFeedpost found " + visible + " links in the feed. Saved " + stepSaved + ". " + where;
  if (noteLine !== stepNoted) {
    stepNoted = noteLine;
    await report(origin, token, noteLine, apiRoot);
  }
  if (page.needsLogin) {
    const detail = "Sign in on the LinkedIn tab in this Chrome. The password stays in Chrome. Then click Start capture.";
    await report(origin, token, detail, apiRoot);
    return { ok: true, done: true, saved: stepSaved, added: 0, detail };
  }
  let added = 0;
  let copies = 0;
  for (const item of page.items || []) {
    if (stopCapture || added >= 4) break;
    if (!item) continue;
    let postUrl = savedPage ? "" : parseUrl(item.url);
    if (!postUrl && item.token && !stepSeen.has("token:" + item.token)) {
      if (copies >= 4) continue;
      copies += 1;
      await chrome.tabs.update(stepTabId, { active: true });
      const copied = await chrome.scripting.executeScript({
        target: { tabId: stepTabId },
        world: "MAIN",
        func: savedPage ? copySavedLink : copyLinkFromCard,
        args: [item.token]
      });
      postUrl = parseUrl(copied && copied[0] && copied[0].result);
      if (!postUrl) {
        const key = "miss:" + item.token;
        const count = (stepMisses.get(key) || 0) + 1;
        stepMisses.set(key, count);
        await report(origin, token, savedPage
          ? "A saved item is on screen, and Copy link did not return a link."
          : "A post is on screen, and Copy link to post did not return a link.", apiRoot);
        if (count >= 6) stepSeen.add("token:" + item.token);
      }
    }
    if (!postUrl) postUrl = parseUrl(item.url);
    if (!postUrl || stepSeen.has(postUrl)) {
      if (postUrl && item.token) stepSeen.add("token:" + item.token);
      continue;
    }
    item.url = postUrl;
    let dataUrl = "";
    try {
      dataUrl = await capturePost(postUrl);
    } catch {
      dataUrl = "";
    }
    let outcome = await savePost(origin, token, item.url, dataUrl, apiRoot);
    if (outcome === "skip" && dataUrl) outcome = await savePost(origin, token, item.url, "", apiRoot);
    if (outcome === "duplicate" || outcome === "saved" || outcome === "link") {
      stepSeen.add(postUrl);
      if (item.token) stepSeen.add("token:" + item.token);
    }
    if (outcome === "saved" || outcome === "link") {
      stepSaved += 1;
      added += 1;
      await report(origin, token, outcome === "saved"
        ? "Saved " + item.url
        : "Saved the link. No snapshot. " + item.url, apiRoot);
    }
  }
  const waiting = (page.items || []).some((item) => {
    if (!item) return false;
    if (item.token && stepSeen.has("token:" + item.token)) return false;
    const url = parseUrl(item.url);
    if (url) return !stepSeen.has(url);
    return !!item.token;
  });
  if (waiting) {
    return {
      ok: true,
      done: false,
      saved: stepSaved,
      added,
      detail: savedPage
        ? `Copied ${stepSaved}. More saved items are still waiting.`
        : `Saved ${stepSaved}. More links from this feed are still waiting.`
    };
  }
  const height = page.height || 0;
  if (page.atEnd || (quietScrolls >= 5 && height > 0 && height === lastFeedHeight && visible === lastFeedCount)) {
    if (savedPage && !stepArticlesDone) {
      stepArticlesDone = true;
      const articles = await runClick(stepTabId, "^Saved articles$");
      if (articles) {
        quietScrolls = 0;
        lastFeedHeight = 0;
        lastFeedCount = -1;
        await report(origin, token, "Clicked " + articles + ".", apiRoot);
        await delay(2000);
        return {
          ok: true,
          done: false,
          saved: stepSaved,
          added,
          detail: `Copied ${stepSaved}. Opening saved articles.`
        };
      }
    }
    const detail = savedPage
      ? `Copied ${stepSaved} saved items. No further items loaded.`
      : `Copied ${stepSaved} posts. No further posts loaded.`;
    await report(origin, token, detail, apiRoot);
    return { ok: true, done: true, saved: stepSaved, added, detail };
  }
  if (height === lastFeedHeight && visible === lastFeedCount) quietScrolls += 1;
  else quietScrolls = 0;
  lastFeedHeight = height;
  lastFeedCount = visible;
  if (stepTabId) {
    try {
      await chrome.tabs.update(stepTabId, { active: true });
    } catch {
      // Scrolling still runs when the feed tab is already active.
    }
  }
  await chrome.scripting.executeScript({
    target: { tabId: stepTabId },
    func: () => {
      const cards = document.querySelectorAll("[data-view-name='feed-full-update'], [componentkey*='FeedType_MAIN_FEED'], div.feed-shared-update-v2");
      const last = cards[cards.length - 1];
      if (last && last.scrollIntoView) last.scrollIntoView({ block: "start" });
      const distance = Math.max(700, (window.innerHeight || 800) - 120);
      const boxes = [
        document.scrollingElement,
        document.querySelector("main"),
        document.querySelector(".scaffold-finite-scroll"),
        document.querySelector("[data-testid='mainFeed']")
      ];
      for (const box of boxes) {
        if (!box) continue;
        box.scrollTop = (box.scrollTop || 0) + distance;
      }
      window.scrollBy(0, distance);
    }
  });
  await delay(2000);
  return {
    ok: true,
    done: false,
    saved: stepSaved,
    added,
    detail: savedPage
      ? `Copied ${stepSaved}. Looking for the next saved items.`
      : `Saved ${stepSaved}. Looking for the next posts.`
  };
}

async function runCapture(message) {
  let last = null;
  for (let step = 0; !stopCapture; step++) {
    last = await captureStep(Object.assign({}, message, { first: step === 0 }));
    if (!last || last.ok !== true || last.done) return last;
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
