function allowedBase(raw) {
  try {
    const url = new URL(raw);
    if (url.protocol !== "http:" && url.protocol !== "https:") return null;
    if (url.hostname !== "127.0.0.1" && url.hostname !== "localhost") return null;
    return url.origin;
  } catch {
    return null;
  }
}

const form = document.getElementById("form");
const baseUrl = document.getElementById("base-url");
const token = document.getElementById("token");
const message = document.getElementById("message");

function showConnection(state) {
  const line = document.getElementById("connection");
  const connected = !!(state && state.connected);
  line.dataset.connected = connected ? "yes" : "no";
  line.textContent = state && state.detail
    ? state.detail
    : "Not connected. Start LinkedinFeedpost on this computer.";
}

function refreshConnection() {
  chrome.runtime.sendMessage({ type: "connection" }).then(showConnection).catch(() => {
    showConnection({ connected: false, detail: "Not connected. Reload the extension and try again." });
  });
}

chrome.storage.local.get(["baseUrl", "token"]).then((stored) => {
  if (stored.baseUrl) baseUrl.value = stored.baseUrl;
  if (stored.token) token.value = stored.token;
  refreshConnection();
});

form.addEventListener("submit", (event) => {
  event.preventDefault();
  const origin = allowedBase(baseUrl.value.trim());
  if (!origin) {
    message.textContent = "Use http://127.0.0.1:8744 or another loopback address.";
    return;
  }
  chrome.storage.local.set({ baseUrl: origin, token: token.value.trim() }).then(() => {
    message.textContent = "Saved. The line above says Connected when LinkedinFeedpost accepts this key.";
    refreshConnection();
  });
});
