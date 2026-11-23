const token = document.querySelector('meta[name="deskpost-token"]').content;
const extensionId = document.querySelector('meta[name="deskpost-extension-id"]').content;
const FEED_URL = "https://www.linkedin.com/feed/foryou/";
const $ = (id) => document.getElementById(id);

const state = { rows: [], phase: "idle", attached: false };

function banner(message, kind) {
  const el = $("banner");
  if (!message) {
    el.hidden = true;
    el.textContent = "";
    return;
  }
  el.hidden = false;
  el.dataset.kind = kind || "info";
  el.textContent = message;
}

async function api(path, options = {}) {
  const headers = new Headers(options.headers || {});
  headers.set("X-Deskpost-Token", token);
  let body = options.body;
  if (options.json !== undefined) {
    headers.set("Content-Type", "application/json");
    body = JSON.stringify(options.json);
  }
  const response = await fetch(path, { method: options.method || "GET", headers, body });
  if (response.status === 204) return null;
  const type = response.headers.get("content-type") || "";
  if (!type.includes("json")) {
    const text = await response.text();
    if (!response.ok) throw new Error(text || "Request failed.");
    return text;
  }
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error || "Request failed.");
  return data;
}

function safePostLink(url) {
  try {
    const parsed = new URL(url);
    if (parsed.protocol !== "https:") return null;
    if (parsed.username || parsed.password) return null;
    const host = parsed.hostname.toLowerCase();
    const linkedin = host === "linkedin.com" || host.endsWith(".linkedin.com");
    const shortener = host === "lnkd.in" || host.endsWith(".lnkd.in");
    if (!linkedin && !shortener) return null;
    return parsed.href;
  } catch {
    return null;
  }
}

function checkedIds() {
  return [...document.querySelectorAll(".row-check:checked")].map((box) => Number(box.value));
}

function render(rows) {
  state.rows = rows;
  const body = $("feed-rows");
  body.replaceChildren();
  $("feed-empty").hidden = rows.length > 0;
  $("check-all").checked = false;
  for (const row of rows) {
    const tr = document.createElement("tr");
    const checkCell = document.createElement("td");
    const box = document.createElement("input");
    box.type = "checkbox";
    box.className = "row-check";
    box.value = String(row.id);
    box.setAttribute("aria-label", "Check this post");
    checkCell.append(box);

    const shotCell = document.createElement("td");
    if (row.snapshotReady) {
      const image = document.createElement("img");
      image.className = "shot";
      image.alt = "Snapshot of this post";
      image.src = `/api/feed/${row.id}/snapshot.png?v=${encodeURIComponent(row.copiedAt || "")}`;
      shotCell.append(image);
    } else {
      shotCell.textContent = "No snapshot";
    }

    const urlCell = document.createElement("td");
    const href = safePostLink(row.postUrl);
    if (href) {
      const link = document.createElement("a");
      link.href = href;
      link.textContent = href;
      link.rel = "noreferrer noopener";
      link.target = "_blank";
      urlCell.append(link);
    } else {
      urlCell.textContent = row.postUrl;
    }

    const dateCell = document.createElement("td");
    const when = new Date(row.copiedAt);
    dateCell.textContent = Number.isNaN(when.getTime()) ? row.copiedAt : when.toLocaleString();

    tr.append(checkCell, shotCell, urlCell, dateCell);
    body.append(tr);
  }
}

function targetValue() {
  return $("open-target").value === "client" ? "client" : "server";
}

function applyTarget() {
  const client = targetValue() === "client";
  try {
    localStorage.setItem("deskpost-open-target", client ? "client" : "server");
  } catch {
    // The choice still applies for this visit.
  }
  $("collect").textContent = client ? "Open in this browser" : "Open on server";
  $("open-help").textContent = client
    ? "Open adds a new tab in the Chrome you are using. A window is used only when Chrome is not already open."
    : "Open adds a new tab on the computer running Deskpost when Chrome is already open.";
  const busy = state.phase === "starting" || state.phase === "collecting";
  $("start-capture").disabled = busy;
  $("collect").disabled = busy;
  $("attach-status").textContent = state.attached
    ? "Extension attached to this Chrome."
    : "Extension is not attached. Download it and load it in this Chrome, then reopen the desk here.";
}

function renderStatus(status) {
  state.phase = status.phase;
  $("feed-status").textContent = `${status.detail} ${status.saved} saved, limit ${status.limit}.`;
  const busy = status.phase === "starting" || status.phase === "collecting";
  $("stop").hidden = !busy;
  $("continue").hidden = status.phase !== "needs-login";
  applyTarget();
}

function pingExtension() {
  const runtime = window.chrome && chrome.runtime;
  if (!extensionId || !runtime || !runtime.sendMessage) {
    state.attached = false;
    applyTarget();
    return;
  }
  let settled = false;
  const finish = (ok) => {
    if (settled) return;
    settled = true;
    state.attached = ok;
    applyTarget();
  };
  const timer = setTimeout(() => finish(false), 800);
  try {
    runtime.sendMessage(extensionId, { type: "ping" }, (response) => {
      clearTimeout(timer);
      const failed = runtime.lastError;
      finish(!failed && !!response && response.attached === true);
    });
  } catch {
    clearTimeout(timer);
    finish(false);
  }
}

function openTabHere() {
  const opened = window.open(FEED_URL, "_blank");
  if (opened) {
    opened.opener = null;
  }
  return opened;
}

function openInClient() {
  const runtime = window.chrome && chrome.runtime;
  if (state.attached && runtime && runtime.sendMessage) {
    runtime.sendMessage(extensionId, { type: "open-foryou" }, (response) => {
      const failed = runtime.lastError;
      if (failed || !response || response.ok !== true) {
        state.attached = false;
        applyTarget();
        const opened = openTabHere();
        banner(opened
          ? "The extension did not answer. For you opened in a new tab in this browser."
          : "This browser blocked the new tab. Allow popups for Deskpost, or reload after the extension is attached.",
          opened ? "info" : "error");
        return;
      }
      banner("Opened For you in a new tab. The extension is attached to this Chrome.", "info");
    });
    return;
  }
  const opened = openTabHere();
  banner(opened
    ? "For you opened in a new tab in this browser. Load the extension in this Chrome so it stays attached."
    : "This browser blocked the new tab. Allow popups for Deskpost, or load the extension in this Chrome.",
    opened ? "info" : "error");
}

async function refresh() {
  const [rows, status] = await Promise.all([api("/api/feed"), api("/api/feed/status")]);
  render(rows);
  renderStatus(status);
}

async function startCapture() {
  try {
    renderStatus(await api("/api/feed/collect", { method: "POST" }));
    banner("Capture started. Each post is snapshotted and its link is copied.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function openOnServer() {
  try {
    renderStatus(await api("/api/feed/open", { method: "POST" }));
    banner("Opening For you. If Chrome is already open, it uses a new tab.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function paste(event) {
  event.preventDefault();
  try {
    await api("/api/feed", { method: "POST", json: { postUrl: $("paste-url").value } });
    $("paste-url").value = "";
    await refresh();
    banner("Link added to the grid.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function removeSelected() {
  const ids = checkedIds();
  if (ids.length === 0) {
    banner("Check one or more rows to delete.", "error");
    return;
  }
  try {
    await api("/api/feed/delete", { method: "POST", json: { ids } });
    await refresh();
    banner("Checked rows deleted.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function excel() {
  const ids = checkedIds();
  if (ids.length === 0) {
    banner("Check one or more rows to copy to Excel.", "error");
    return;
  }
  const query = ids.map((id) => `id=${encodeURIComponent(id)}`).join("&");
  try {
    const csv = await api(`/api/feed/export.csv?${query}`);
    try {
      await navigator.clipboard.writeText(csv.replace(/^\uFEFF/, ""));
    } catch {
      // The file download still gives Excel the rows.
    }
    const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = "for-you.csv";
    link.click();
    URL.revokeObjectURL(url);
    banner("Excel file downloaded. The URL and date copied are also on the clipboard when the browser allows it.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

function bind() {
  try {
    const saved = localStorage.getItem("deskpost-open-target");
    if (saved === "client" || saved === "server") $("open-target").value = saved;
  } catch {
    // Keep the server choice shown in the page.
  }
  applyTarget();
  $("open-target").addEventListener("change", applyTarget);
  $("start-capture").addEventListener("click", startCapture);
  $("collect").addEventListener("click", () => {
    if (targetValue() === "client") openInClient();
    else openOnServer();
  });
  $("continue").addEventListener("click", startCapture);
  $("stop").addEventListener("click", () => {
    api("/api/feed/stop", { method: "POST" }).then(renderStatus).catch((error) => banner(error.message, "error"));
  });
  $("paste-form").addEventListener("submit", paste);
  $("delete-selected").addEventListener("click", removeSelected);
  $("excel").addEventListener("click", excel);
  $("check-all").addEventListener("change", () => {
    document.querySelectorAll(".row-check").forEach((box) => {
      box.checked = $("check-all").checked;
    });
  });
}

bind();
pingExtension();
refresh().catch((error) => banner(error.message, "error"));
setInterval(() => {
  if (state.phase === "starting" || state.phase === "collecting" || state.phase === "needs-login") {
    refresh().catch(() => {});
  }
}, 1500);
