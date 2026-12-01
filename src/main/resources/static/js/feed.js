const tokenMeta = document.querySelector('meta[name="deskpost-token"]');
const extensionMeta = document.querySelector('meta[name="linkedinfeedpost-extension-id"]');
const token = tokenMeta ? tokenMeta.content : "";
const extensionId = extensionMeta ? extensionMeta.content : "";
const capturePage = (document.querySelector('meta[name="deskpost-capture"]') || {}).content === "saved" ? "saved" : "feed";
const apiRoot = capturePage === "saved" ? "/api/saved" : "/api/feed";
const placeName = capturePage === "saved" ? "Saved items" : "For you";
const FEED_URL = capturePage === "saved" ? "https://www.linkedin.com/feed/" : "https://www.linkedin.com/feed/foryou/";
const $ = (id) => document.getElementById(id);

const state = {
  rows: [],
  phase: "idle",
  attached: false,
  attachDetail: "",
  clientCapture: false,
  watching: false,
  detail: "",
  saved: 0,
  limit: 100
};

const pending = new Map();
let bridge = false;

function attachHelp() {
  return "The extension is not attached to this page. Download the extension from this page, click Reload on chrome://extensions, then reload this page. It attaches at " + location.host + ".";
}

window.addEventListener("message", (event) => {
  if (event.source !== window || !event.data || event.data.source !== "linkedinfeedpost") return;
  if (event.data.type === "attached") {
    bridge = true;
    state.attached = true;
    state.attachDetail = "";
    applyTarget();
    return;
  }
  if (event.data.type !== "response") return;
  const resolve = pending.get(event.data.requestId);
  if (!resolve) return;
  pending.delete(event.data.requestId);
  resolve(event.data.response);
});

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

function pastedPostLink(raw) {
  const text = String(raw || "").trim();
  const direct = safePostLink(text);
  if (direct) return direct;
  const match = text.match(/https:\/\/[^\s<>"]+/);
  if (!match) return null;
  let found = match[0];
  while (found.endsWith(".") || found.endsWith(",") || found.endsWith(")")) {
    found = found.slice(0, -1);
  }
  return safePostLink(found);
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
      image.src = `${apiRoot}/${row.id}/snapshot.png?v=${encodeURIComponent(row.copiedAt || "")}`;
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
    : "Open adds a new tab on the computer running LinkedinFeedpost when Chrome is already open.";
  const busy = state.clientCapture || state.phase === "starting" || state.phase === "collecting";
  $("start-capture").disabled = busy;
  $("collect").disabled = busy;
  const attach = $("attach-status");
  attach.dataset.connected = state.attached ? "yes" : "no";
  attach.textContent = state.attached
    ? "Connected. The extension is attached to this Chrome."
    : (state.attachDetail || attachHelp());
}

function renderStatus(status) {
  state.phase = status.phase;
  state.detail = status.detail;
  state.saved = status.saved;
  state.limit = status.limit;
  if (state.clientCapture) {
    $("feed-status").textContent = `Capturing in this Chrome. ${status.saved} saved.`;
    $("stop").hidden = false;
    $("continue").hidden = true;
    applyTarget();
    return;
  }
  $("feed-status").textContent = `${status.detail} ${status.saved} saved.`;
  const busy = status.phase === "starting" || status.phase === "collecting";
  $("stop").hidden = !busy;
  $("continue").hidden = status.phase !== "needs-login";
  applyTarget();
}

function showServerStatus() {
  const kind = state.phase === "failed" ? "error" : "info";
  banner(`${state.detail} ${state.saved} saved.`, kind);
}

function pingExtension() {
  if (bridge) {
    state.attached = true;
    state.attachDetail = "";
    applyTarget();
    return;
  }
  const runtime = window.chrome && chrome.runtime;
  if (!extensionId || !runtime || !runtime.sendMessage) {
    state.attached = false;
    state.attachDetail = attachHelp();
    applyTarget();
    return;
  }
  let settled = false;
  const finish = (ok, detail) => {
    if (settled || bridge) return;
    settled = true;
    state.attached = ok;
    state.attachDetail = ok ? "" : (detail || attachHelp());
    applyTarget();
  };
  const timer = setTimeout(() => finish(false, attachHelp()), 800);
  try {
    runtime.sendMessage(extensionId, { type: "ping" }, (response) => {
      clearTimeout(timer);
      const failed = runtime.lastError;
      const detail = failed && failed.message ? attachHelp() + " " + failed.message : attachHelp();
      finish(!failed && !!response && response.attached === true, detail);
    });
  } catch {
    clearTimeout(timer);
    finish(false, attachHelp());
  }
}

function askBridge(message) {
  return new Promise((resolve) => {
    const requestId = String(Date.now()) + "-" + Math.random();
    const timer = setTimeout(() => {
      pending.delete(requestId);
      resolve({ ok: false, error: attachHelp() });
    }, 90000);
    pending.set(requestId, (response) => {
      clearTimeout(timer);
      resolve(response || { ok: false, error: attachHelp() });
    });
    window.postMessage({
      source: "linkedinfeedpost-page",
      requestId,
      type: message.type,
      token: message.token || token,
      baseUrl: message.baseUrl || location.origin,
      page: capturePage,
      first: message.first === true
    }, location.origin);
  });
}

function openTabHere() {
  const opened = window.open(FEED_URL, "_blank");
  if (opened) {
    opened.opener = null;
  }
  return opened;
}

function openInClient() {
  if (state.attached) {
    askExtension({ type: capturePage === "saved" ? "open-saved" : "open-foryou", page: capturePage }).then((response) => {
      if (!response || response.ok !== true) {
        state.attached = false;
        state.attachDetail = attachHelp();
        applyTarget();
        const opened = openTabHere();
        banner(opened
          ? "The extension did not answer. " + placeName + " opened in a new tab in this browser."
          : "This browser blocked the new tab. Allow popups for LinkedinFeedpost, or reload after the extension is attached.",
          opened ? "info" : "error");
        return;
      }
      banner("Opened " + placeName + " in a new tab. The extension is attached to this Chrome.", "info");
    });
    return;
  }
  const opened = openTabHere();
  banner(opened
    ? placeName + " opened in a new tab in this browser. Load the extension in this Chrome so it stays attached."
    : "This browser blocked the new tab. Allow popups for LinkedinFeedpost, or load the extension in this Chrome.",
    opened ? "info" : "error");
}

async function refresh() {
  const [rows, status] = await Promise.all([api(apiRoot), api(apiRoot + "/status")]);
  render(rows);
  renderStatus(status);
}

async function note(message) {
  try {
    await api(apiRoot + "/log", { method: "POST", json: { message } });
  } catch {
    // The capture log still refreshes on the next poll when the desk can be reached.
  }
}

async function refreshLog() {
  const box = $("capture-log");
  if (!box) return;
  try {
    const data = await api(apiRoot + "/log");
    const lines = data.lines || [];
    box.textContent = lines.length ? lines.join("\n") : "No capture activity yet. Click Start capture.";
    box.scrollTop = box.scrollHeight;
  } catch (error) {
    box.textContent = "The capture log could not be read. " + error.message;
  }
}

async function captureOnServer() {
  try {
    state.watching = true;
    renderStatus(await api(apiRoot + "/collect", { method: "POST" }));
    showServerStatus();
  } catch (error) {
    state.watching = false;
    note(error.message);
    banner(error.message, "error");
  }
}

async function captureInThisBrowser() {
  if (!state.attached) {
    const message = attachHelp();
    await note(message);
    banner(message, "error");
    return;
  }
  state.clientCapture = true;
  applyTarget();
  $("feed-status").textContent = "Capturing posts in this Chrome.";
  banner(capturePage === "saved"
    ? "Capturing saved items in this Chrome. LinkedIn opens, Saved items is clicked, and each three-dot menu copies a link."
    : "Capturing posts in this Chrome. A new For you tab opens, and the grid fills as each link is copied.", "info");
  let saved = 0;
  try {
    for (let step = 0; state.clientCapture; step++) {
      const response = await askExtension({
        type: "capture-step",
        token,
        baseUrl: location.origin,
        page: capturePage,
        first: step === 0
      });
      if (!response || response.ok !== true) {
        banner((response && response.error) || "The extension could not capture. On chrome://extensions, click Reload on LinkedinFeedpost.", "error");
        break;
      }
      saved = response.saved || saved;
      banner(response.detail || `Saved ${saved}.`, response.done && !saved ? "error" : "info");
      await refresh().catch(() => {});
      if (response.done) break;
    }
  } finally {
    state.clientCapture = false;
    await refresh().catch(() => {});
  }
}

function askExtension(message) {
  if (bridge) return askBridge(message);
  const runtime = window.chrome && chrome.runtime;
  if (!runtime || !runtime.sendMessage) {
    return Promise.resolve({ ok: false, error: attachHelp() });
  }
  return new Promise((resolve) => {
    const timer = setTimeout(() => resolve({ ok: false, error: attachHelp() }), 90000);
    try {
      runtime.sendMessage(extensionId, message, (response) => {
        clearTimeout(timer);
        const failed = runtime.lastError;
        if (failed) resolve({ ok: false, error: failed.message || attachHelp() });
        else resolve(response || { ok: false, error: attachHelp() });
      });
    } catch {
      clearTimeout(timer);
      resolve({ ok: false, error: attachHelp() });
    }
  });
}

async function startCapture() {
  const where = targetValue() === "client" ? "this browser" : "the server";
  await note("Start capture clicked. Open Chrome in " + where + ".");
  await refreshLog();
  if (targetValue() === "client") await captureInThisBrowser();
  else await captureOnServer();
}

async function openOnServer() {
  try {
    renderStatus(await api(apiRoot + "/open", { method: "POST" }));
    banner("Opening " + placeName + ". If Chrome is already open, it uses a new tab.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function addManual(event) {
  if (event) event.preventDefault();
  const url = pastedPostLink($("paste-url").value);
  if (!url) {
    banner(capturePage === "saved"
      ? "Paste a copied https link into the field. A row is added only from that paste."
      : "Paste a copied LinkedIn post link into the field. A row is added only from that paste.", "error");
    return;
  }
  try {
    await api(apiRoot, { method: "POST", json: { postUrl: url } });
    $("paste-url").value = "";
    await refresh();
    banner("Pasted link added to the grid.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

function onManualPaste(event) {
  const text = event.clipboardData ? event.clipboardData.getData("text") : "";
  if (!text || !text.trim()) return;
  event.preventDefault();
  $("paste-url").value = text.trim();
  addManual();
}

async function removeSelected() {
  const ids = checkedIds();
  if (ids.length === 0) {
    banner("Check one or more rows to delete.", "error");
    return;
  }
  try {
    await api(apiRoot + "/delete", { method: "POST", json: { ids } });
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
    const csv = await api(`${apiRoot}/export.csv?${query}`);
    try {
      await navigator.clipboard.writeText(csv.replace(/^\uFEFF/, ""));
    } catch {
      // The file download still gives Excel the rows.
    }
    const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = capturePage === "saved" ? "saved-posts.csv" : "for-you.csv";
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
  $("continue").addEventListener("click", captureOnServer);
  $("stop").addEventListener("click", () => {
    if (state.clientCapture && (bridge || (window.chrome && chrome.runtime && chrome.runtime.sendMessage))) {
      askExtension({ type: "stop-capture" }).catch(() => {});
      state.clientCapture = false;
      return;
    }
    api(apiRoot + "/stop", { method: "POST" }).then(renderStatus).catch((error) => banner(error.message, "error"));
  });
  $("paste-form").addEventListener("submit", addManual);
  $("paste-url").addEventListener("paste", onManualPaste);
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
refreshLog();
setInterval(() => {
  refreshLog();
  pingExtension();
  const watch = state.watching
    || state.phase === "starting"
    || state.phase === "collecting"
    || state.phase === "needs-login";
  if (!watch || state.clientCapture) return;
  refresh()
    .then(() => {
      if (!state.watching) return;
      showServerStatus();
      if (state.phase !== "starting" && state.phase !== "collecting") state.watching = false;
    })
    .catch(() => {});
}, 1500);
