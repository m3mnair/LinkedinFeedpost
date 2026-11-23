(function () {
  const seen = [];
  const known = new Set();

  function publish() {
    const parent = document.documentElement || document.head;
    if (!parent) return;
    let node = document.getElementById("deskpost-feed-urls");
    if (!node) {
      node = document.createElement("script");
      node.id = "deskpost-feed-urls";
      node.type = "application/json";
      parent.appendChild(node);
    }
    node.textContent = JSON.stringify(seen);
  }

  function remember(text) {
    if (!text || typeof text !== "string" || text.indexOf("urn:li:") === -1) return;
    const matches = text.match(/urn:li:(?:activity|share|ugcPost):\d{6,}/g) || [];
    let changed = false;
    for (const urn of matches) {
      const url = "https://www.linkedin.com/feed/update/" + urn + "/";
      if (known.has(url)) continue;
      known.add(url);
      seen.push(url);
      changed = true;
      if (seen.length > 150) seen.shift();
    }
    if (changed) publish();
  }

  const originalFetch = window.fetch;
  if (typeof originalFetch === "function") {
    window.fetch = function () {
      return originalFetch.apply(this, arguments).then((response) => {
        try {
          response.clone().text().then(remember).catch(() => {});
        } catch (error) {
          // The page still receives its own response.
        }
        return response;
      });
    };
  }

  const originalSend = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.send = function () {
    this.addEventListener("load", () => {
      try {
        remember(typeof this.responseText === "string" ? this.responseText : "");
      } catch (error) {
        // Reading this response is optional.
      }
    });
    return originalSend.apply(this, arguments);
  };

  document.addEventListener("DOMContentLoaded", publish);
})();
