const LIMIT = 3000;
const token = document.querySelector('meta[name="deskpost-token"]').content;

const state = {
  posts: [],
  capped: false,
  settings: { displayName: "You", headline: "Drafts that stay on this machine", updatedAt: null },
  selectedId: null,
  filter: "ALL",
  query: "",
  dirty: false,
  deleteArmed: false
};

const $ = (id) => document.getElementById(id);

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
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    throw new Error(data.error || "Request failed.");
  }
  return data;
}

function count(text) {
  return [...(text || "")].length;
}

function compose(hook, body, tags) {
  return [hook, body, tags].map((part) => (part || "").trim()).filter(Boolean).join("\n\n");
}

function formatCount(length) {
  return new Intl.NumberFormat("en-US").format(length);
}

function initials(name) {
  const parts = (name || "").trim().split(/\s+/).filter(Boolean);
  const letters = parts.slice(0, 2).map((part) => part[0].toUpperCase()).join("");
  return letters || "Y";
}

function safeLinkedIn(url) {
  try {
    const parsed = new URL(url);
    if (parsed.protocol !== "https:") return null;
    if (parsed.username || parsed.password) return null;
    const host = parsed.hostname.toLowerCase();
    if (host !== "linkedin.com" && !host.endsWith(".linkedin.com")) return null;
    return parsed.href;
  } catch {
    return null;
  }
}

function toLocalInput(iso) {
  if (!iso) return "";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "";
  const pad = (value) => String(value).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

function fromLocalInput(value) {
  if (!value) return null;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  return date.toISOString();
}

function sourceLabel(post) {
  const names = { MANUAL: "Written here", SAMPLE: "Sample", PDF: "PDF import", EXTENSION: "Chrome" };
  return names[post.source] || post.source;
}

function readForm() {
  return {
    title: $("field-title").value.trim(),
    hook: $("field-hook").value,
    body: $("field-body").value,
    hashtags: $("field-tags").value,
    status: $("field-status").value,
    scheduledAt: fromLocalInput($("field-schedule").value),
    source: "MANUAL"
  };
}

function currentComposed() {
  if ($("editor-form").hidden) return "";
  return compose($("field-hook").value, $("field-body").value, $("field-tags").value);
}

function renderMeter() {
  const length = count(currentComposed());
  const meter = $("meter");
  const ratio = Math.min(100, (length / LIMIT) * 100);
  $("meter-fill").style.width = ratio + "%";
  $("meter-label").textContent = `${formatCount(length)} / 3,000${length > LIMIT ? " · over the LinkedIn limit" : ""}`;
  meter.classList.toggle("warn", length > 2700 && length <= LIMIT);
  meter.classList.toggle("over", length > LIMIT);
  renderCard(currentComposed(), length);
}

function renderCard(text, length) {
  const card = $("live-card");
  card.querySelector(".avatar").textContent = initials(state.settings.displayName);
  card.querySelector(".name").textContent = state.settings.displayName || "You";
  card.querySelector(".headline").textContent = state.settings.headline || "";
  card.querySelector(".copy").textContent = text || "The preview appears as you write.";
  card.querySelector(".feed-foot span").textContent = `${formatCount(length)} / 3,000`;
  card.classList.toggle("over", length > LIMIT);
}

function renderHealth(health) {
  const pill = $("browser-pill");
  pill.dataset.state = health.browser || "starting";
  const labels = {
    ready: "Chrome snapshot ready",
    unavailable: "On-screen preview only",
    starting: "Checking Chrome"
  };
  $("browser-label").textContent = labels[health.browser] || "Checking Chrome";
  pill.title = health.detail || "";
  if (health.port) $("port-label").textContent = String(health.port);
}

function visiblePosts() {
  const query = state.query.trim().toLowerCase();
  return state.posts.filter((post) => {
    if (state.filter !== "ALL" && post.status !== state.filter) return false;
    if (!query) return true;
    const haystack = [post.title, post.hook, post.body, post.hashtags].join("\n").toLowerCase();
    return haystack.includes(query);
  });
}

function renderList() {
  const list = $("post-list");
  const posts = visiblePosts();
  list.replaceChildren();
  $("empty-list").hidden = posts.length > 0;
  if (state.posts.length === 0) {
    $("empty-list").textContent = "Nothing on the desk yet. Start a draft, drop a PDF, or save a post from Chrome.";
    $("empty-list").hidden = false;
  } else if (posts.length === 0) {
    $("empty-list").textContent = "No drafts match this filter.";
    $("empty-list").hidden = false;
  }
  for (const post of posts) {
    const item = document.createElement("li");
    const button = document.createElement("button");
    button.type = "button";
    button.className = "post-button";
    button.dataset.id = String(post.id);
    if (post.id === state.selectedId) button.setAttribute("aria-current", "true");
    const title = document.createElement("strong");
    title.textContent = post.title;
    const meta = document.createElement("span");
    const when = post.scheduledAt ? ` · ${new Date(post.scheduledAt).toLocaleString()}` : "";
    meta.textContent = `${post.status.charAt(0)}${post.status.slice(1).toLowerCase()} · ${formatCount(post.composedLength)} · ${sourceLabel(post)}${when}`;
    button.append(title, meta);
    button.addEventListener("click", () => selectPost(post.id));
    item.append(button);
    list.append(item);
  }
  $("cap-note").hidden = !state.capped;
}

function fillEditor(post) {
  $("editor-empty").hidden = true;
  $("editor-form").hidden = false;
  $("field-title").value = post.title;
  $("field-hook").value = post.hook || "";
  $("field-body").value = post.body || "";
  $("field-tags").value = post.hashtags || "";
  $("field-status").value = post.status;
  $("field-schedule").value = toLocalInput(post.scheduledAt);
  const line = $("source-line");
  line.replaceChildren();
  line.append(document.createTextNode(`${sourceLabel(post)}`));
  if (post.sourceLabel) {
    line.append(document.createTextNode(` · ${post.sourceLabel}`));
  }
  const href = safeLinkedIn(post.sourceUrl);
  if (href) {
    line.append(document.createTextNode(" · "));
    const link = document.createElement("a");
    link.href = href;
    link.textContent = "Open on LinkedIn";
    link.rel = "noreferrer noopener";
    link.target = "_blank";
    line.append(link);
  }
  state.dirty = false;
  state.deleteArmed = false;
  $("delete-post").textContent = "Delete";
  renderMeter();
  renderSnapshot(post);
  history.replaceState(null, "", `#post-${post.id}`);
}

function renderSnapshot(post) {
  const image = $("snapshot-img");
  const note = $("snapshot-note");
  if (!post || !post.previewReady) {
    image.hidden = true;
    image.removeAttribute("src");
    note.textContent = "No Chrome snapshot yet.";
    return;
  }
  image.hidden = false;
  image.src = `/api/posts/${post.id}/preview.png?v=${encodeURIComponent(post.previewAt || "")}`;
  const shot = new Date(post.previewAt).getTime();
  const edited = new Date(post.updatedAt).getTime();
  const voice = state.settings.updatedAt ? new Date(state.settings.updatedAt).getTime() : 0;
  note.textContent = edited > shot + 500 || voice > shot + 500
    ? "The draft changed after this snapshot."
    : "Snapshot from headless Chrome.";
}

function showEmptyEditor() {
  state.selectedId = null;
  state.dirty = false;
  $("editor-form").hidden = true;
  $("editor-empty").hidden = false;
  renderCard("", 0);
  $("snapshot-img").hidden = true;
  $("snapshot-note").textContent = "";
  history.replaceState(null, "", location.pathname);
}

function confirmDiscard() {
  if (!state.dirty) return true;
  return window.confirm("Discard unsaved edits?");
}

function selectPost(id) {
  if (id === state.selectedId) return;
  if (!confirmDiscard()) return;
  const post = state.posts.find((item) => item.id === id);
  if (!post) return;
  state.selectedId = id;
  fillEditor(post);
  renderList();
}

function fillVoice() {
  $("display-name").value = state.settings.displayName || "";
  $("headline").value = state.settings.headline || "";
  renderMeter();
}

async function loadAll() {
  const [library, settings, health] = await Promise.all([
    api("/api/posts"),
    api("/api/settings"),
    api("/api/health")
  ]);
  state.posts = library.posts || [];
  state.capped = Boolean(library.capped);
  state.settings = settings;
  renderHealth(health);
  fillVoice();
  renderList();
  const hash = /^#post-(\d+)$/.exec(location.hash);
  if (hash) {
    const id = Number(hash[1]);
    if (state.posts.some((post) => post.id === id)) {
      state.selectedId = id;
    }
  }
  if (state.selectedId == null && state.posts.length > 0) {
    state.selectedId = state.posts[0].id;
  }
  if (state.selectedId != null) {
    fillEditor(state.posts.find((post) => post.id === state.selectedId));
    renderList();
  }
}

function upsert(post) {
  const index = state.posts.findIndex((item) => item.id === post.id);
  if (index >= 0) state.posts[index] = post;
  else state.posts.unshift(post);
  state.posts.sort((a, b) => new Date(b.updatedAt) - new Date(a.updatedAt));
  state.selectedId = post.id;
  fillEditor(post);
  renderList();
}

async function savePost(event) {
  event.preventDefault();
  const payload = readForm();
  if (!payload.title || !payload.body.trim()) {
    banner("A title and a body are required.", "error");
    return;
  }
  try {
    const post = state.selectedId
      ? await api(`/api/posts/${state.selectedId}`, { method: "PUT", json: payload })
      : await api("/api/posts", { method: "POST", json: payload });
    upsert(post);
    banner("Draft saved.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function snapshot() {
  if ($("editor-form").hidden) {
    banner("Start a draft before taking a snapshot.", "error");
    return;
  }
  const payload = readForm();
  if (!payload.title || !payload.body.trim()) {
    banner("A title and a body are required.", "error");
    return;
  }
  $("snapshot-post").disabled = true;
  try {
    if (!state.selectedId || state.dirty) {
      const saved = state.selectedId
        ? await api(`/api/posts/${state.selectedId}`, { method: "PUT", json: payload })
        : await api("/api/posts", { method: "POST", json: payload });
      upsert(saved);
    }
    const post = await api(`/api/posts/${state.selectedId}/snapshot`, { method: "POST" });
    upsert(post);
    banner("Snapshot saved.", "info");
  } catch (error) {
    banner(error.message, "error");
  } finally {
    $("snapshot-post").disabled = false;
  }
}

async function copyText() {
  const text = currentComposed();
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
    banner("Copied the post text.", "info");
  } catch {
    banner("Could not reach the clipboard. Select the preview text and copy it.", "error");
  }
}

async function duplicate() {
  if (!state.selectedId || !confirmDiscard()) return;
  try {
    const post = await api(`/api/posts/${state.selectedId}/duplicate`, { method: "POST" });
    upsert(post);
    banner("Duplicate saved as a draft.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function remove() {
  if (!state.selectedId) return;
  const button = $("delete-post");
  if (!state.deleteArmed) {
    state.deleteArmed = true;
    button.textContent = "Confirm delete";
    window.setTimeout(() => {
      state.deleteArmed = false;
      button.textContent = "Delete";
    }, 4000);
    return;
  }
  try {
    await api(`/api/posts/${state.selectedId}`, { method: "DELETE" });
    state.posts = state.posts.filter((post) => post.id !== state.selectedId);
    showEmptyEditor();
    renderList();
    banner("Draft deleted.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

function startNew() {
  if (!confirmDiscard()) return;
  showEmptyEditor();
  $("editor-empty").hidden = true;
  $("editor-form").hidden = false;
  $("editor-form").reset();
  $("field-status").value = "DRAFT";
  $("source-line").textContent = "New draft";
  state.selectedId = null;
  state.dirty = false;
  renderMeter();
  renderList();
  $("field-title").focus();
}

async function insertSample() {
  if (!confirmDiscard()) return;
  try {
    const post = await api("/api/posts", {
      method: "POST",
      json: {
        title: "The first two lines do the work",
        hook: "Most posts die in the first two lines.",
        body: "Write the hook as if the reader will only see that. Then earn the rest.\n\nLinkedinFeedpost keeps the draft in a local database, counts toward LinkedIn's 3,000 characters, and can snapshot the card with headless Chrome. You still publish it yourself.",
        hashtags: "#writing #craft",
        status: "DRAFT",
        source: "SAMPLE"
      }
    });
    upsert(post);
    banner("Sample draft added. Edit it, or delete it.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function importPdf(file) {
  if (!file) return;
  if (!confirmDiscard()) return;
  const body = new FormData();
  body.append("file", file);
  try {
    const post = await api("/api/import/pdf", { method: "POST", body });
    upsert(post);
    banner("PDF imported as a draft.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function saveVoice(event) {
  event.preventDefault();
  try {
    state.settings = await api("/api/settings", {
      method: "PUT",
      json: {
        displayName: $("display-name").value.trim(),
        headline: $("headline").value.trim()
      }
    });
    fillVoice();
    const selected = state.posts.find((post) => post.id === state.selectedId);
    if (selected) renderSnapshot(selected);
    banner("Preview voice saved.", "info");
  } catch (error) {
    banner(error.message, "error");
  }
}

async function copyKey() {
  try {
    await navigator.clipboard.writeText(token);
    banner("Local key copied.", "info");
  } catch {
    banner("Select the key and copy it manually.", "error");
  }
}

async function watchBrowser() {
  for (let attempt = 0; attempt < 20; attempt += 1) {
    try {
      const health = await api("/api/health");
      renderHealth(health);
      if (health.browser !== "starting") return;
    } catch {
      return;
    }
    await new Promise((resolve) => setTimeout(resolve, 1500));
  }
}

function bind() {
  $("local-key").textContent = token;
  $("editor-form").addEventListener("submit", savePost);
  $("editor-form").addEventListener("input", () => {
    state.dirty = true;
    state.deleteArmed = false;
    $("delete-post").textContent = "Delete";
    renderMeter();
  });
  $("new-post").addEventListener("click", startNew);
  $("sample-post").addEventListener("click", insertSample);
  $("copy-post").addEventListener("click", copyText);
  $("snapshot-post").addEventListener("click", snapshot);
  $("duplicate-post").addEventListener("click", duplicate);
  $("delete-post").addEventListener("click", remove);
  $("copy-key").addEventListener("click", copyKey);
  $("voice-form").addEventListener("submit", saveVoice);
  $("search").addEventListener("input", (event) => {
    state.query = event.target.value;
    renderList();
  });
  document.querySelectorAll("[data-filter]").forEach((button) => {
    button.addEventListener("click", () => {
      state.filter = button.dataset.filter;
      document.querySelectorAll("[data-filter]").forEach((chip) => {
        chip.setAttribute("aria-pressed", chip === button ? "true" : "false");
      });
      renderList();
    });
  });
  $("pdf-input").addEventListener("change", (event) => {
    const file = event.target.files && event.target.files[0];
    importPdf(file);
    event.target.value = "";
  });
  const drop = $("pdf-drop");
  ["dragenter", "dragover"].forEach((name) => {
    drop.addEventListener(name, (event) => {
      event.preventDefault();
      drop.classList.add("hot");
    });
  });
  drop.addEventListener("dragleave", () => drop.classList.remove("hot"));
  drop.addEventListener("drop", (event) => {
    event.preventDefault();
    drop.classList.remove("hot");
    const file = event.dataTransfer.files && event.dataTransfer.files[0];
    importPdf(file);
  });
  document.addEventListener("keydown", (event) => {
    if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === "s") {
      event.preventDefault();
      if (!$("editor-form").hidden) $("editor-form").requestSubmit();
    }
  });
  window.addEventListener("beforeunload", (event) => {
    if (!state.dirty) return;
    event.preventDefault();
    event.returnValue = "";
  });
}

bind();
loadAll()
  .then(watchBrowser)
  .catch((error) => banner(error.message, "error"));
