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

chrome.storage.local.get(["baseUrl", "token"]).then((stored) => {
  if (stored.baseUrl) baseUrl.value = stored.baseUrl;
  if (stored.token) token.value = stored.token;
});

form.addEventListener("submit", (event) => {
  event.preventDefault();
  const origin = allowedBase(baseUrl.value.trim());
  if (!origin) {
    message.textContent = "Use http://127.0.0.1:8744 or another loopback address.";
    return;
  }
  chrome.storage.local.set({ baseUrl: origin, token: token.value.trim() }).then(() => {
    message.textContent = "Saved. Open a LinkedIn post and click the Deskpost icon.";
  });
});
