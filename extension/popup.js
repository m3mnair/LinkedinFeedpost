function allowedBase(raw) {
  try {
    const url = new URL(raw || "http://127.0.0.1:8744");
    if (url.protocol !== "http:" && url.protocol !== "https:") return null;
    const host = url.hostname;
    const name = host.toLowerCase();
    if (name === "linkedin.com" || name === "www.linkedin.com" || name.endsWith(".linkedin.com")) return null;
    return url.origin;
  } catch {
    return null;
  }
}

function extractPost() {
  const selected = window.getSelection ? window.getSelection().toString().trim() : "";
  if (selected.length > 40) {
    return { body: selected, title: document.title || "" };
  }
  const selectors = [
    ".update-components-text",
    ".feed-shared-update-v2__description",
    ".feed-shared-inline-show-more-text",
    "article"
  ];
  for (const selector of selectors) {
    let best = "";
    document.querySelectorAll(selector).forEach((node) => {
      const text = (node.innerText || "").trim();
      if (text.length > best.length) best = text;
    });
    if (best.length > 40) {
      return { body: best, title: document.title || "" };
    }
  }
  return { body: "", title: document.title || "" };
}

function setStatus(message) {
  document.getElementById("status").textContent = message;
}

function showConnection(state) {
  const line = document.getElementById("connection");
  const connected = !!(state && state.connected);
  line.dataset.connected = connected ? "yes" : "no";
  line.textContent = state && state.detail
    ? state.detail
    : "Not connected. Start LinkedinFeedpost on this computer.";
}

chrome.runtime.sendMessage({ type: "connection" }).then(showConnection).catch(() => {
  showConnection({ connected: false, detail: "Not connected. Reload the extension and try again." });
});

async function save() {
  const stored = await chrome.storage.local.get(["baseUrl", "token"]);
  const origin = allowedBase(stored.baseUrl);
  if (!origin) {
    setStatus("Set the LinkedinFeedpost address to this computer in options.");
    return;
  }
  if (!stored.token) {
    setStatus("Paste the LinkedinFeedpost local key in options.");
    return;
  }
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  if (!tab || !tab.id || !tab.url) {
    setStatus("No active tab.");
    return;
  }
  let page;
  try {
    page = new URL(tab.url);
  } catch {
    setStatus("This tab has no usable URL.");
    return;
  }
  const host = page.hostname.toLowerCase();
  if (host !== "linkedin.com" && !host.endsWith(".linkedin.com")) {
    setStatus("Open a LinkedIn post first.");
    return;
  }
  let result;
  try {
    const injected = await chrome.scripting.executeScript({
      target: { tabId: tab.id },
      func: extractPost
    });
    result = injected && injected[0] && injected[0].result;
  } catch {
    setStatus("Could not read that tab. Refresh LinkedIn and try again.");
    return;
  }
  if (!result || !result.body) {
    setStatus("Could not find post text. Highlight the post and try again.");
    return;
  }
  const response = await fetch(origin + "/api/inbox", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Deskpost-Token": stored.token
    },
    body: JSON.stringify({
      title: (result.title || "LinkedIn post").slice(0, 180),
      body: result.body.slice(0, 20000),
      sourceUrl: page.href
    })
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    setStatus(data.error || "LinkedinFeedpost refused the save.");
    return;
  }
  setStatus("Saved draft " + data.id + " in LinkedinFeedpost.");
}

document.getElementById("save").addEventListener("click", () => {
  save().catch(() => setStatus("Could not reach LinkedinFeedpost on this computer."));
});
document.getElementById("options").addEventListener("click", (event) => {
  event.preventDefault();
  chrome.runtime.openOptionsPage();
});
