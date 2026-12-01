const marker = document.querySelector('meta[name="linkedinfeedpost-extension-id"]');
if (marker && marker.content === chrome.runtime.id) {
  function announce() {
    window.postMessage({ source: "linkedinfeedpost", type: "attached" }, location.origin);
  }

  announce();
  setTimeout(announce, 400);
  setTimeout(announce, 1500);

  window.addEventListener("message", (event) => {
    if (event.source !== window || !event.data || event.data.source !== "linkedinfeedpost-page") return;
    const data = event.data;
    chrome.runtime.sendMessage({
      type: data.type,
      token: data.token,
      baseUrl: location.origin,
      page: data.page === "saved" ? "saved" : "feed",
      first: data.first === true
    }, (response) => {
      const failed = chrome.runtime.lastError;
      window.postMessage({
        source: "linkedinfeedpost",
        type: "response",
        requestId: data.requestId,
        response: failed
          ? { ok: false, error: failed.message || "The extension did not answer." }
          : (response || { ok: false, error: "The extension did not answer." })
      }, location.origin);
    });
  });
}
