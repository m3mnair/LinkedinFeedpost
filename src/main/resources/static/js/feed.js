const token = document.querySelector('meta[name="deskpost-token"]').content;
const $ = (id) => document.getElementById(id);

const state = { rows: [], phase: "idle" };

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

function renderStatus(status) {
  state.phase = status.phase;
  $("feed-status").textContent = `${status.detail} ${status.saved} saved, limit ${status.limit}.`;
  const busy = status.phase === "starting" || status.phase === "collecting";
  $("stop").hidden = !busy;
  $("continue").hidden = status.phase !== "needs-login";
  $("collect").disabled = busy;
}

async function refresh() {
  const [rows, status] = await Promise.all([api("/api/feed"), api("/api/feed/status")]);
  render(rows);
  renderStatus(status);
}

async function collect() {
  try {
    renderStatus(await api("/api/feed/collect", { method: "POST" }));
    banner("Chrome is opening your For you feed.", "info");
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
  $("collect").addEventListener("click", collect);
  $("continue").addEventListener("click", collect);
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
refresh().catch((error) => banner(error.message, "error"));
setInterval(() => {
  if (state.phase === "starting" || state.phase === "collecting" || state.phase === "needs-login") {
    refresh().catch(() => {});
  }
}, 1500);
