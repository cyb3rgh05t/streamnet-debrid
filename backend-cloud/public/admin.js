const state = {
  token: sessionStorage.getItem("streamnet:admin-token"),
  selectedAccount: null,
  searchTimer: null,
  pendingRequests: 0,
  accounts: { limit: 10, offset: 0, total: 0 },
  onlineOnly: false,
  audits: { limit: 25, offset: 0, total: 0, category: "", q: "" },
  accountAudits: { limit: 10, offset: 0, total: 0 },
  history: { profile: "", limit: 12, continueOffset: 0 },
  global: null,
};

const byId = (id) => document.getElementById(id);

// Keeps the open page across a reload (same lifetime as the session token).
const navStorageKey = "streamnet:admin-nav";
const readNav = () => {
  try {
    return JSON.parse(sessionStorage.getItem(navStorageKey)) ?? {};
  } catch {
    return {};
  }
};
const saveNav = (patch) => sessionStorage.setItem(navStorageKey, JSON.stringify({ ...readNav(), ...patch }));

const metricIcons = {
  accounts:
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>',
  snapshots:
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="12 2 2 7 12 12 22 7 12 2"/><polyline points="2 17 12 22 22 17"/><polyline points="2 12 12 17 22 12"/></svg>',
  sessions:
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="22 12 18 12 15 21 9 3 6 12 2 12"/></svg>',
  events:
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/></svg>',
  history:
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><line x1="8" y1="6" x2="21" y2="6"/><line x1="8" y1="12" x2="21" y2="12"/><line x1="8" y1="18" x2="21" y2="18"/><line x1="3" y1="6" x2="3.01" y2="6"/><line x1="3" y1="12" x2="3.01" y2="12"/><line x1="3" y1="18" x2="3.01" y2="18"/></svg>',
  database:
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><ellipse cx="12" cy="5" rx="9" ry="3"/><path d="M21 12c0 1.66-4 3-9 3s-9-1.34-9-3"/><path d="M3 5v14c0 1.66 4 3 9 3s9-1.34 9-3V5"/></svg>',
  created:
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="18" rx="2"/><line x1="16" y1="2" x2="16" y2="6"/><line x1="8" y1="2" x2="8" y2="6"/><line x1="3" y1="10" x2="21" y2="10"/></svg>',
};

const svgParser = new DOMParser();
function svgIcon(markup) {
  const doc = svgParser.parseFromString(markup, "image/svg+xml");
  return document.importNode(doc.documentElement, true);
}

// Small line icons for the status tiles. Tiles pick one from their label, so each renderer needs no extra argument.
const tileIconPaths = {
  users: '<path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>',
  userPlus: '<path d="M16 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="8.5" cy="7" r="4"/><line x1="20" y1="8" x2="20" y2="14"/><line x1="23" y1="11" x2="17" y2="11"/>',
  activity: '<polyline points="22 12 18 12 15 21 9 3 6 12 2 12"/>',
  clock: '<circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/>',
  cloud: '<path d="M18 10h-1.26A8 8 0 1 0 9 20h9a5 5 0 0 0 0-10z"/>',
  upload: '<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" y1="3" x2="12" y2="15"/>',
  database: '<ellipse cx="12" cy="5" rx="9" ry="3"/><path d="M21 12c0 1.66-4 3-9 3s-9-1.34-9-3"/><path d="M3 5v14c0 1.66 4 3 9 3s9-1.34 9-3V5"/>',
  alert: '<path d="M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z"/><line x1="12" y1="9" x2="12" y2="13"/><line x1="12" y1="17" x2="12.01" y2="17"/>',
  check: '<path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/><polyline points="22 4 12 14.01 9 11.01"/>',
  help: '<circle cx="12" cy="12" r="10"/><path d="M9.09 9a3 3 0 0 1 5.83 1c0 2-3 3-3 3"/><line x1="12" y1="17" x2="12.01" y2="17"/>',
  tag: '<path d="M20.59 13.41l-7.17 7.17a2 2 0 0 1-2.83 0L2 12V2h10l8.59 8.59a2 2 0 0 1 0 2.82z"/><line x1="7" y1="7" x2="7.01" y2="7"/>',
  pie: '<path d="M21.21 15.89A10 10 0 1 1 8 2.83"/><path d="M22 12A10 10 0 0 0 12 2v10z"/>',
  minus: '<circle cx="12" cy="12" r="10"/><line x1="8" y1="12" x2="16" y2="12"/>',
  key: '<path d="M21 2l-2 2m-7.61 7.61a5.5 5.5 0 1 1-7.78 7.78 5.5 5.5 0 0 1 7.78-7.78zm0 0L15.5 7.5m0 0l3 3L22 7l-3-3m-3.5 3.5L19 4"/>',
  link: '<path d="M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71"/><path d="M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"/>',
  mail: '<path d="M4 4h16c1.1 0 2 .9 2 2v12c0 1.1-.9 2-2 2H4c-1.1 0-2-.9-2-2V6c0-1.1.9-2 2-2z"/><polyline points="22,6 12,13 2,6"/>',
  inbox: '<polyline points="22 12 16 12 14 15 10 15 8 12 2 12"/><path d="M5.45 5.11L2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.45-6.89A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z"/>',
  trophy: '<path d="M6 9H4.5a2.5 2.5 0 0 1 0-5H6"/><path d="M18 9h1.5a2.5 2.5 0 0 0 0-5H18"/><path d="M4 22h16"/><path d="M10 14.66V17c0 .55-.47.98-.97 1.21C7.85 18.75 7 20.24 7 22"/><path d="M14 14.66V17c0 .55.47.98.97 1.21C16.15 18.75 17 20.24 17 22"/><path d="M18 2H6v7a6 6 0 0 0 12 0V2z"/>',
  trend: '<polyline points="23 6 13.5 15.5 8.5 10.5 1 18"/><polyline points="17 6 23 6 23 12"/>',
  zap: '<polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"/>',
  tv: '<rect x="2" y="7" width="20" height="15" rx="2"/><polyline points="17 2 12 7 7 2"/>',
  film: '<rect x="2" y="2" width="20" height="20" rx="2.18"/><line x1="7" y1="2" x2="7" y2="22"/><line x1="17" y1="2" x2="17" y2="22"/><line x1="2" y1="12" x2="22" y2="12"/><line x1="2" y1="7" x2="7" y2="7"/><line x1="2" y1="17" x2="7" y2="17"/><line x1="17" y1="17" x2="22" y2="17"/><line x1="17" y1="7" x2="22" y2="7"/>',
  series: '<rect x="2" y="3" width="20" height="14" rx="2"/><polygon points="10 7 15 10 10 13 10 7"/><line x1="8" y1="21" x2="16" y2="21"/><line x1="12" y1="17" x2="12" y2="21"/>',
  phone: '<rect x="5" y="2" width="14" height="20" rx="2"/><line x1="12" y1="18" x2="12.01" y2="18"/>',
  monitor: '<rect x="2" y="3" width="20" height="14" rx="2"/><line x1="8" y1="21" x2="16" y2="21"/><line x1="12" y1="17" x2="12" y2="21"/>',
  grid: '<rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="14" y="14" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/>',
  globe: '<circle cx="12" cy="12" r="10"/><line x1="2" y1="12" x2="22" y2="12"/><path d="M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10z"/>',
  ban: '<circle cx="12" cy="12" r="10"/><line x1="4.93" y1="4.93" x2="19.07" y2="19.07"/>',
  layers: '<polygon points="12 2 2 7 12 12 22 7 12 2"/><polyline points="2 17 12 22 22 17"/><polyline points="2 12 12 17 22 12"/>',
  server: '<rect x="2" y="2" width="20" height="8" rx="2"/><rect x="2" y="14" width="20" height="8" rx="2"/><line x1="6" y1="6" x2="6.01" y2="6"/><line x1="6" y1="18" x2="6.01" y2="18"/>',
  hash: '<line x1="4" y1="9" x2="20" y2="9"/><line x1="4" y1="15" x2="20" y2="15"/><line x1="10" y1="3" x2="8" y2="21"/><line x1="16" y1="3" x2="14" y2="21"/>',
};

// First match wins, so the specific wordings come before the general ones.
const tileIconRules = [
  [/ohne änderung/, "minus"],
  [/konflikt|nicht gesendet|fehlgeschlagen|abgelehnt|spam|unterdrückt|veraltet|unbekannte adresse|abgelaufen|verzögert/, "alert"],
  [/version unbekannt|unbekannt/, "help"],
  [/version bekannt|davon auf aktueller|zugestellt|gesendet|passwort gesetzt/, "check"],
  [/aktuelle version/, "tag"],
  [/anteil/, "pie"],
  [/passwort/, "key"],
  [/link/, "link"],
  [/mail/, "mail"],
  [/anfragen/, "inbox"],
  [/^accounts/, "users"],
  [/rekord|gesamt gleichzeitig/, "trophy"],
  [/spitze/, "trend"],
  [/push|upload/, "upload"],
  [/geräte mit|geräte online|geräte/, "monitor"],
  [/über die streamnet-app|app/, "phone"],
  [/andere programme/, "grid"],
  [/web-player|browser|web/, "globe"],
  [/filme|vod/, "film"],
  [/serien/, "series"],
  [/^live/, "tv"],
  [/verbindungen|leitungen/, "zap"],
  [/nie synchron/, "cloud"],
  [/unbestätigt|offen|pending/, "clock"],
  [/^neu/, "userPlus"],
  [/online|aktiv/, "activity"],
  [/snapshot/, "layers"],
  [/datenbank|größe|speicher/, "database"],
  [/server|backend/, "server"],
  [/accounts|konten|nutzer/, "users"],
];

function tileIconNode(label) {
  const text = String(label ?? "").toLowerCase();
  const name = tileIconRules.find(([pattern]) => pattern.test(text))?.[1] ?? "hash";
  const node = document.createElement("span");
  node.className = "stat-tile-icon";
  node.append(
    svgIcon(
      `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${tileIconPaths[name]}</svg>`,
    ),
  );
  return node;
}

const chevronIconMarkup =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9l6 6 6-6"/></svg>';

// Skins a native <select> with an accent-themed dropdown while keeping the
// original element as the source of truth for value/change events.
function enhanceSelect(select) {
  if (select.dataset.enhanced) return;
  select.dataset.enhanced = "true";

  const wrapper = document.createElement("div");
  wrapper.className = "custom-select";
  select.parentNode.insertBefore(wrapper, select);
  select.classList.add("native-select");
  wrapper.append(select);

  const trigger = document.createElement("button");
  trigger.type = "button";
  trigger.className = "custom-select-trigger";
  const label = document.createElement("span");
  trigger.append(label, svgIcon(chevronIconMarkup));
  wrapper.append(trigger);

  const listbox = document.createElement("div");
  listbox.className = "custom-select-list hidden";
  wrapper.append(listbox);

  function syncTrigger() {
    const option = select.options[select.selectedIndex];
    label.textContent = option ? option.textContent : "";
    trigger.disabled = select.disabled;
  }

  function buildOptions() {
    listbox.replaceChildren();
    [...select.options].forEach((option, index) => {
      const item = document.createElement("button");
      item.type = "button";
      item.className = "custom-select-option";
      item.textContent = option.textContent;
      item.disabled = option.disabled;
      if (index === select.selectedIndex) item.classList.add("selected");
      item.addEventListener("click", () => {
        select.selectedIndex = index;
        select.dispatchEvent(new Event("change", { bubbles: true }));
        closeList();
      });
      listbox.append(item);
    });
  }

  function openList() {
    if (select.disabled) return;
    buildOptions();
    listbox.classList.remove("hidden");
    trigger.classList.add("open");
  }

  function closeList() {
    listbox.classList.add("hidden");
    trigger.classList.remove("open");
    syncTrigger();
  }

  trigger.addEventListener("click", () => {
    if (listbox.classList.contains("hidden")) openList();
    else closeList();
  });
  trigger.addEventListener("keydown", (event) => {
    if (["ArrowDown", "ArrowUp", "Enter", " "].includes(event.key)) {
      event.preventDefault();
      openList();
      listbox.querySelector(".custom-select-option:not(:disabled)")?.focus();
    }
  });
  listbox.addEventListener("keydown", (event) => {
    const options = [
      ...listbox.querySelectorAll(".custom-select-option:not(:disabled)"),
    ];
    const currentIndex = options.indexOf(document.activeElement);
    if (event.key === "ArrowDown") {
      event.preventDefault();
      options[(currentIndex + 1) % options.length]?.focus();
    } else if (event.key === "ArrowUp") {
      event.preventDefault();
      options[(currentIndex - 1 + options.length) % options.length]?.focus();
    } else if (event.key === "Escape") {
      closeList();
      trigger.focus();
    }
  });
  // Lists are re-rendered often; drop the listener once its dropdown has left the page.
  const closeOnOutsideClick = (event) => {
    if (!wrapper.isConnected) {
      document.removeEventListener("click", closeOnOutsideClick);
      return;
    }
    if (!wrapper.contains(event.target)) closeList();
  };
  document.addEventListener("click", closeOnOutsideClick);

  new MutationObserver(syncTrigger).observe(select, {
    childList: true,
    subtree: true,
    attributes: true,
    attributeFilter: ["disabled"],
  });
  syncTrigger();
}

function setLoading(active) {
  state.pendingRequests += active ? 1 : -1;
  if (state.pendingRequests < 0) state.pendingRequests = 0;
  byId("page-loading").classList.toggle("active", state.pendingRequests > 0);
}

async function api(path, options = {}) {
  setLoading(true);
  try {
    const hasBody = options.body !== undefined && options.body !== null;
    const response = await fetch(path, {
      ...options,
      headers: {
        ...(hasBody ? { "content-type": "application/json" } : {}),
        ...(state.token ? { authorization: `Bearer ${state.token}` } : {}),
        ...(options.headers || {}),
      },
    });
    const body = await response.json().catch(() => ({}));
    if (response.status === 401 && path !== "/admin-api/login") {
      logout();
      throw new Error("Admin-Sitzung abgelaufen");
    }
    if (!response.ok) {
      const error = new Error(
        body.error || body.reason || `HTTP ${response.status}`,
      );
      error.status = response.status;
      error.body = body;
      throw error;
    }
    return body;
  } finally {
    setLoading(false);
  }
}

function showDashboard() {
  byId("login-view").classList.add("hidden");
  byId("dashboard-view").classList.remove("hidden");
  loadBackendVersion();
}

// The copyright line of the login page counts on by itself.
byId("login-year").textContent = String(new Date().getFullYear());

// The eye button in the password field shows or hides the password.
byId("login-password-toggle").addEventListener("click", (event) => {
  const input = byId("login-password");
  const show = input.type === "password";
  input.type = show ? "text" : "password";
  event.currentTarget.setAttribute("aria-pressed", String(show));
  event.currentTarget.setAttribute("aria-label", show ? "Passwort verbergen" : "Passwort anzeigen");
});

// The sidebar badge shows the running backend, not whatever was written into the page.
async function loadBackendVersion() {
  const token = state.token;
  try {
    const { version } = await api("/admin-api/info");
    if (token !== state.token) return;
    document.querySelector(".version-badge").textContent = `Version ${version}`;
  } catch {
    // The badge keeps its placeholder; the dashboard shows real errors.
  }
}

function logout() {
  setMobileMenuOpen(false);
  state.token = null;
  state.selectedAccount = null;
  state.global = null;
  sessionStorage.removeItem("streamnet:admin-token");
  sessionStorage.removeItem("streamnet:admin-username");
  sessionStorage.removeItem(navStorageKey);
  byId("dashboard-view").classList.add("hidden");
  byId("login-view").classList.remove("hidden");
  byId("login-password").value = "";
}

function textCell(value, className) {
  const cell = document.createElement("td");
  cell.textContent = value ?? "—";
  if (className) cell.className = className;
  return cell;
}

// A table row that opens an account, like the rows of the account list: click, or Enter / Space on the focused row.
// The look (pointer, hover, focus ring) comes from the tbody tr[data-account-id] rules in admin.css.
function makeAccountRow(row, accountId) {
  row.dataset.accountId = accountId;
  row.tabIndex = 0;
  const open = () => openAccount(accountId).catch((error) => showToast(error.message, "error"));
  row.addEventListener("click", open);
  row.addEventListener("keydown", (event) => {
    if (event.target !== row) return;
    if (event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      open();
    }
  });
  return row;
}

function formatDate(value) {
  if (!value) return "—";
  return new Intl.DateTimeFormat("de-DE", {
    dateStyle: "medium",
    timeStyle: "short",
  }).format(new Date(value));
}

// The "Stand HH:MM:SS" pill in the header of a page (next to "Aktualisieren"): when its data was loaded last.
function markStand(viewId) {
  const pill = document.querySelector(`#${viewId} [data-stand]`);
  if (!pill) return;
  pill.textContent = `Stand ${new Intl.DateTimeFormat("de-DE", { hour: "2-digit", minute: "2-digit", second: "2-digit" }).format(new Date())}`;
  pill.hidden = false;
}

function formatBytes(value) {
  const bytes = Number(value || 0);
  const units = ["B", "KB", "MB", "GB", "TB"];
  let amount = bytes;
  let unit = 0;
  while (amount >= 1024 && unit < units.length - 1) {
    amount /= 1024;
    unit += 1;
  }
  return `${amount.toLocaleString("de-DE", { maximumFractionDigits: 1 })} ${units[unit]}`;
}

function jsonItemTitle(value) {
  if (!value || typeof value !== "object" || Array.isArray(value)) return "";
  const text = (key) => {
    const item = value[key];
    return typeof item === "string" || typeof item === "number"
      ? String(item).trim()
      : "";
  };
  const primary =
    ["name", "title", "label", "displayName", "id", "key"]
      .map(text)
      .find(Boolean) || "";
  const secondary =
    ["type", "sourceType", "kind", "version"]
      .map(text)
      .find((item) => item && item !== primary) || "";
  return [primary, secondary].filter(Boolean).join(" · ");
}

function jsonContainerSummary(value) {
  if (Array.isArray(value)) {
    return value.length === 1 ? "1 Eintrag" : `${value.length} Einträge`;
  }
  const count = Object.keys(value).length;
  return count === 1 ? "1 Feld" : `${count} Felder`;
}

function jsonSnapshotSections(payload) {
  if (!payload || typeof payload !== "object") return [];
  return Object.entries(payload).map(([key, value]) => ({
    key,
    count:
      value && typeof value === "object" ? Object.keys(value).length : null,
  }));
}

function jsonQueryMatches(key, value, query) {
  const needle = String(query || "").toLowerCase();
  if (!needle) return false;
  if (String(key).toLowerCase().includes(needle)) return true;
  return value === null || typeof value !== "object"
    ? String(value).toLowerCase().includes(needle)
    : false;
}

const snapshotViewer = {
  payload: undefined,
  query: "",
  openDepth: 1,
  raw: false,
  searchTimer: null,
};
const SNAPSHOT_LONG_STRING = 160;

function appendHighlighted(parent, text, query) {
  const needle = query.toLowerCase();
  const haystack = text.toLowerCase();
  let start = 0;
  let index = needle ? haystack.indexOf(needle) : -1;
  while (index !== -1) {
    if (index > start) parent.append(text.slice(start, index));
    const mark = document.createElement("mark");
    mark.textContent = text.slice(index, index + needle.length);
    parent.append(mark);
    start = index + needle.length;
    index = haystack.indexOf(needle, start);
  }
  if (start < text.length) parent.append(text.slice(start));
}

function snapshotKeyLabel(key, isIndex, query) {
  const label = document.createElement("span");
  label.className = isIndex ? "json-key json-index" : "json-key";
  appendHighlighted(label, isIndex ? `[${key}]` : String(key), query);
  return label;
}

function buildSnapshotLeaf(key, value, isIndex, query) {
  const row = document.createElement("div");
  row.className = "json-row";
  const valueNode = document.createElement("span");
  const type = value === null ? "null" : typeof value;
  valueNode.className = `json-value json-${type}`;
  if (value === "[REDACTED]") {
    valueNode.className = "json-value json-redacted";
    valueNode.textContent = "REDACTED";
    valueNode.title = "Wert wird im Admin-Bereich maskiert";
  } else if (type === "string") {
    const full = value;
    const collapsed = full.length > SNAPSHOT_LONG_STRING;
    const render = (expanded) => {
      valueNode.replaceChildren();
      const shown = collapsed && !expanded
        ? `${full.slice(0, SNAPSHOT_LONG_STRING)}…`
        : full;
      valueNode.append('"');
      appendHighlighted(valueNode, shown, query);
      valueNode.append('"');
      if (collapsed) {
        const toggle = document.createElement("button");
        toggle.type = "button";
        toggle.className = "json-more";
        toggle.textContent = expanded ? "weniger" : `mehr (${full.length})`;
        toggle.addEventListener("click", () => render(!expanded));
        valueNode.append(" ", toggle);
      }
    };
    render(false);
  } else {
    appendHighlighted(valueNode, String(value), query);
  }
  row.append(snapshotKeyLabel(key, isIndex, query), ": ", valueNode);
  return row;
}

function buildSnapshotChildren(container, query, stats, depth, path) {
  const fragment = document.createDocumentFragment();
  const isArray = Array.isArray(container);
  for (const [key, value] of Object.entries(container)) {
    const node = buildSnapshotNode(key, value, isArray, query, stats, depth, `${path}/${key}`);
    if (node) fragment.append(node);
  }
  return fragment;
}

function buildSnapshotNode(key, value, isIndex, query, stats, depth, path) {
  const keyMatches = Boolean(query) && String(key).toLowerCase().includes(query.toLowerCase());
  if (value === null || typeof value !== "object") {
    if (query && !jsonQueryMatches(key, value, query)) return null;
    if (query) stats.matches += 1;
    return buildSnapshotLeaf(key, value, isIndex, query);
  }

  const details = document.createElement("details");
  details.className = "json-node";
  details.dataset.path = path;
  const summary = document.createElement("summary");
  summary.append(snapshotKeyLabel(key, isIndex, query));
  const title = isIndex ? jsonItemTitle(value) : "";
  if (title) {
    const titleNode = document.createElement("span");
    titleNode.className = "json-title";
    appendHighlighted(titleNode, title, query);
    summary.append(titleNode);
  }
  const count = document.createElement("span");
  count.className = "json-count";
  count.textContent = jsonContainerSummary(value);
  summary.append(count);
  details.append(summary);

  const body = document.createElement("div");
  body.className = "json-children";
  details.append(body);

  let rendered = false;
  const renderBody = (childQuery) => {
    if (rendered) return;
    rendered = true;
    body.append(buildSnapshotChildren(value, childQuery, stats, depth + 1, path));
  };

  if (query && keyMatches) {
    // The key itself is the hit: keep the branch collapsed and render it on demand.
    stats.matches += 1;
    details.addEventListener("toggle", () => {
      if (details.open) renderBody("");
    });
  } else if (query) {
    // Filtered view: only branches that contain a hit are rendered, already opened.
    renderBody(query);
    if (!body.childElementCount) return null;
    details.open = true;
  } else if (depth < snapshotViewer.openDepth) {
    renderBody("");
    details.open = true;
  } else {
    details.addEventListener("toggle", () => {
      if (details.open) renderBody("");
    });
  }
  return details;
}

function renderSnapshotTree() {
  const tree = byId("snapshot-tree");
  const status = byId("snapshot-search-status");
  const payload = snapshotViewer.payload;
  const query = snapshotViewer.query.trim();
  tree.replaceChildren();
  status.textContent = "";
  if (payload === undefined) {
    const empty = document.createElement("p");
    empty.className = "snapshot-empty";
    empty.textContent = "Kein Cloud-Snapshot vorhanden.";
    tree.append(empty);
    return;
  }
  if (payload === null || typeof payload !== "object") {
    tree.append(buildSnapshotLeaf("snapshot", payload, false, ""));
    return;
  }
  const stats = { matches: 0 };
  tree.append(buildSnapshotChildren(payload, query, stats, 0, ""));
  if (query) {
    status.textContent =
      stats.matches === 0
        ? "Keine Treffer"
        : stats.matches === 1
          ? "1 Treffer"
          : `${stats.matches} Treffer`;
    if (stats.matches === 0) {
      const empty = document.createElement("p");
      empty.className = "snapshot-empty";
      empty.textContent = `Nichts gefunden für „${query}“.`;
      tree.append(empty);
    }
  }
}

function renderSnapshotSections() {
  const nav = byId("snapshot-sections");
  nav.replaceChildren();
  for (const section of jsonSnapshotSections(snapshotViewer.payload)) {
    const chip = document.createElement("button");
    chip.type = "button";
    chip.className = "snapshot-chip";
    chip.append(section.key);
    if (section.count !== null) {
      const badge = document.createElement("span");
      badge.textContent = String(section.count);
      chip.append(badge);
    }
    chip.addEventListener("click", () => jumpToSnapshotSection(section.key));
    nav.append(chip);
  }
  nav.classList.toggle("hidden", nav.childElementCount === 0);
}

function jumpToSnapshotSection(key) {
  if (snapshotViewer.query) {
    snapshotViewer.query = "";
    byId("snapshot-search").value = "";
    renderSnapshotTree();
  }
  const tree = byId("snapshot-tree");
  const node = [...tree.querySelectorAll(":scope > details")].find(
    (item) => item.dataset.path === `/${key}`,
  );
  if (!node) return;
  node.open = true;
  tree.scrollTo({ top: node.offsetTop - tree.offsetTop, behavior: "smooth" });
}

function applySnapshotViewMode() {
  const raw = snapshotViewer.raw;
  byId("payload-json").classList.toggle("hidden", !raw);
  byId("snapshot-tree").classList.toggle("hidden", raw);
  byId("snapshot-sections").classList.toggle(
    "hidden",
    raw || byId("snapshot-sections").childElementCount === 0,
  );
  for (const id of ["snapshot-search", "snapshot-search-status", "snapshot-expand-all", "snapshot-collapse-all"]) {
    byId(id).classList.toggle("hidden", raw);
  }
  byId("snapshot-view-toggle").textContent = raw ? "Baumansicht" : "Rohes JSON";
}

function renderSnapshotViewer(payload) {
  snapshotViewer.payload = payload;
  snapshotViewer.query = "";
  snapshotViewer.openDepth = 1;
  snapshotViewer.raw = false;
  byId("snapshot-search").value = "";
  renderSnapshotSections();
  renderSnapshotTree();
  applySnapshotViewMode();
}

function formatAuditOperation(operation) {
  const labels = {
    upsert_addon: "Add-on hinzugefügt / aktualisiert",
    delete_addon: "Add-on entfernt",
    upsert_playlist: "Playlist hinzugefügt / aktualisiert",
    delete_playlist: "Playlist entfernt",
    delete_profile: "Profil entfernt",
    cleanup_orphan_profiles: "Verwaiste Profildaten entfernt",
    set_profile_field: "Profileinstellung geändert",
    edit_payload: "Cloud-Daten bearbeitet",
    change_streamnet_host: "StreamNet-TV-Server geändert",
    clear_streamnet_host_override: "StreamNet-TV-Server zurückgesetzt",
    revoke_sessions: "Alle Logins widerrufen",
    delete_account: "Account gelöscht",
    add_playlist: "Playlist hinzugefügt / aktualisiert",
    edit_playlist: "Playlist bearbeitet",
    clear_playlists: "Alle Playlists entfernt",
    change_xtream_host: "Xtream-/StreamNet-TV-Server geändert",
    add_addon: "Add-on hinzugefügt / aktualisiert",
    edit_addon: "Add-on bearbeitet",
    clear_addons: "Alle Add-ons entfernt",
    add_catalog: "Katalog verteilt / aktualisiert",
    rename_catalog: "Katalog-Titel geändert",
    set_catalog_enabled: "Katalog ein- / ausgeblendet",
    delete_catalog: "Katalog gelöscht / ausgeblendet",
    set_catalog_source: "Home-Reihe: MDBList-Liste ausgetauscht",
    set_catalog_slug: "Collection: MDBList-Liste ausgetauscht",
    set_catalog_addon: "Collection: Addon-Quelle ausgetauscht",
    clear_catalog_source: "Ausgetauschte Listen zurückgesetzt",
    remove_obsolete_catalogs: "Veraltete Kataloge bereinigt",
    add_catalog_item: "Franchise: Titel ergänzt",
    remove_catalog_item: "Franchise: Titel entfernt",
    catalog_franchise_save: "Franchise gespeichert",
    catalog_franchise_reset: "Franchise auf eingebaute Listen zurückgesetzt",
    catalog_franchise_delete: "Franchise gelöscht",
    catalog_overrides_save: "Default-Listen gespeichert",
    set_app_settings: "App-Einstellungen gesetzt",
    app_defaults_save: "App-Einstellungen: Default für neue Accounts gespeichert",
    maintenance_run: "Wartung: Aufräumen",
    maintenance_vacuum: "Wartung: VACUUM",
    maintenance_backup: "Wartung: Backup heruntergeladen",
    maintenance_automatic: "Wartung: Automatik umgeschaltet",
    catalog_iptv_panel_save: "IPTV-Panel: Einstellungen gespeichert",
    catalog_iptv_panel_clear: "IPTV-Panel: Zugang entfernt",
    catalog_server_settings_save: "Server-Einstellungen gespeichert",
    catalog_app_policy_save: "Mindestversion (Android) geändert",
    catalog_outdated_mail_send: "Mail an alte Apps gesendet",
    catalog_outdated_mail_test: "Mail an alte Apps: Testmail",
    remove_devices: "Geräte entfernt",
    remove_superseded_devices: "Ersetzte Geräte entfernt",
    remove_offline_devices: "Offline-Geräte entfernt",
    remove_orphan_history: "Reste gelöschter Profile (Wiedergabe) entfernt",
    cleanup_device_events: "Alte Geräte-Ereignisse bereinigt",
  };
  const global = typeof operation === "string" && operation.startsWith("global_");
  const key = global ? operation.slice(7) : operation;
  const label = Object.hasOwn(labels, key) ? labels[key] : null;
  return label ? `${global ? "Global: " : ""}${label}` : operation;
}

// One toast system for the whole panel. `kind` is "success", "warning" or "error" ("info" is only for neutral hints).
const TOAST_KINDS = {
  success: { icon: "✓", ms: 5000 },
  info: { icon: "i", ms: 7000 },
  warning: { icon: "!", ms: 9000 },
  error: { icon: "✕", ms: 12000 },
};
const TOAST_MAX = 4;

function dismissToast(toast) {
  if (toast.dataset.leaving) return;
  toast.dataset.leaving = "1";
  window.clearTimeout(toast.timer);
  toast.classList.add("leaving");
  window.setTimeout(() => toast.remove(), 220);
}

function armToast(toast, ms) {
  window.clearTimeout(toast.timer);
  toast.remaining = ms;
  toast.armedAt = Date.now();
  toast.timer = window.setTimeout(() => dismissToast(toast), ms);
}

function showToast(message, kind = "success") {
  const text = String(message ?? "").trim();
  if (!text) return;
  const type = Object.hasOwn(TOAST_KINDS, kind) ? kind : "info";
  const stack = byId("toast-stack");
  const live = [...stack.children].filter((node) => !node.dataset.leaving);

  // The same message again only bumps a counter instead of stacking duplicates.
  const duplicate = live.find((node) => node.dataset.kind === type && node.dataset.text === text);
  if (duplicate) {
    const count = Number(duplicate.dataset.count) + 1;
    duplicate.dataset.count = String(count);
    duplicate.querySelector(".toast-count").textContent = `×${count}`;
    duplicate.querySelector(".toast-count").hidden = false;
    armToast(duplicate, TOAST_KINDS[type].ms);
    return;
  }

  const toast = document.createElement("div");
  toast.className = `toast ${type}`;
  toast.dataset.kind = type;
  toast.dataset.text = text;
  toast.dataset.count = "1";
  toast.setAttribute("role", type === "error" ? "alert" : "status");

  const icon = document.createElement("span");
  icon.className = "toast-icon";
  icon.setAttribute("aria-hidden", "true");
  icon.textContent = TOAST_KINDS[type].icon;
  const body = document.createElement("p");
  body.className = "toast-text";
  body.append(text);
  const count = document.createElement("span");
  count.className = "toast-count";
  count.hidden = true;
  body.append(count);
  const close = document.createElement("button");
  close.type = "button";
  close.className = "toast-close";
  close.setAttribute("aria-label", "Meldung schließen");
  close.textContent = "×";
  close.addEventListener("click", () => dismissToast(toast));
  toast.append(icon, body, close);

  // Hovering or focusing a toast keeps it open so it can be read in peace.
  const pause = () => {
    window.clearTimeout(toast.timer);
    toast.remaining = Math.max(1500, toast.remaining - (Date.now() - toast.armedAt));
  };
  const resume = () => armToast(toast, toast.remaining);
  toast.addEventListener("mouseenter", pause);
  toast.addEventListener("mouseleave", resume);
  toast.addEventListener("focusin", pause);
  toast.addEventListener("focusout", resume);

  stack.append(toast);
  live.slice(0, Math.max(0, live.length + 1 - TOAST_MAX)).forEach(dismissToast);
  armToast(toast, TOAST_KINDS[type].ms);
}

// Result of an action: shown as a toast, and the inline message next to the form is cleared.
function reportResult(node, text, kind = "success") {
  if (node) setMessage(node, "");
  showToast(text, kind);
}

// A 409 means someone else changed the data first: a warning with advice, not a failure.
function showApiError(error, conflictText = error.message) {
  if (error.status === 409) showToast(conflictText, "warning");
  else showToast(error.message, "error");
}

function setMessage(node, text, type = "info") {
  node.className = `message ${type}`;
  node.textContent = text;
  if (text) node.scrollIntoView({ block: "nearest", behavior: "smooth" });
}

function openAdminDialog(options) {
  return new Promise((resolve) => {
    const backdrop = byId("admin-dialog");
    const panel = backdrop.querySelector(".dialog-panel");
    const title = byId("dialog-title");
    const eyebrow = byId("dialog-eyebrow");
    const message = byId("dialog-message");
    const inputWrap = byId("dialog-input-wrap");
    const inputLabel = byId("dialog-input-label");
    const input = byId("dialog-input");
    const error = byId("dialog-error");
    const cancel = byId("dialog-cancel");
    const confirm = byId("dialog-confirm");
    const needsInput = options.input !== false;

    panel.classList.toggle("danger", options.danger === true);
    title.textContent = options.title || "Aktion bestätigen";
    eyebrow.textContent = options.eyebrow || "BESTÄTIGUNG";
    message.textContent = options.message || "";
    inputWrap.classList.toggle("hidden", !needsInput);
    inputLabel.textContent = options.inputLabel || "Eingabe";
    input.type = options.inputType || "text";
    input.value = "";
    input.placeholder = options.placeholder || "";
    error.textContent = "";
    confirm.textContent = options.confirmLabel || "Bestätigen";
    cancel.textContent = options.cancelLabel || "Abbrechen";
    backdrop.classList.remove("hidden");

    const cleanup = (value) => {
      backdrop.classList.add("hidden");
      confirm.removeEventListener("click", onConfirm);
      cancel.removeEventListener("click", onCancel);
      backdrop.removeEventListener("click", onBackdropClick);
      document.removeEventListener("keydown", onKeyDown);
      resolve(value);
    };
    const validate = () => {
      if (!needsInput) return true;
      const value = input.value.trim();
      if (
        options.requiredText !== undefined &&
        value !== options.requiredText
      ) {
        error.textContent =
          options.requiredTextError || "Die Eingabe stimmt nicht überein.";
        return false;
      }
      if (options.minLength && value.length < options.minLength) {
        error.textContent = `Bitte mindestens ${options.minLength} Zeichen eingeben.`;
        return false;
      }
      if (options.maxLength && value.length > options.maxLength) {
        error.textContent = `Bitte maximal ${options.maxLength} Zeichen eingeben.`;
        return false;
      }
      return true;
    };
    function onConfirm() {
      if (!validate()) return;
      cleanup(needsInput ? input.value.trim() : true);
    }
    function onCancel() {
      cleanup(null);
    }
    function onBackdropClick(event) {
      if (event.target === backdrop) onCancel();
    }
    function onKeyDown(event) {
      if (event.key === "Escape") onCancel();
      if (event.key === "Enter" && document.activeElement === input)
        onConfirm();
    }

    confirm.addEventListener("click", onConfirm);
    cancel.addEventListener("click", onCancel);
    backdrop.addEventListener("click", onBackdropClick);
    document.addEventListener("keydown", onKeyDown);
    window.setTimeout(() => (needsInput ? input : confirm).focus(), 0);
  });
}

async function promptReason(message, danger = false) {
  return openAdminDialog({
    title: "Änderungsgrund",
    eyebrow: "PROTOKOLL",
    message,
    inputLabel: "Grund",
    placeholder: "Kurz beschreiben, warum diese Änderung nötig ist",
    minLength: 3,
    maxLength: 500,
    confirmLabel: "Weiter",
    danger,
  });
}

async function confirmAction({ title, message, confirmLabel, danger = false, eyebrow }) {
  return openAdminDialog({
    title,
    eyebrow,
    message,
    confirmLabel,
    danger,
    input: false,
  });
}

// Every deletion is asked twice: no typed text and no mandatory comment, just two clear dialogs.
async function confirmDeletion({ title, message, confirmLabel = "Endgültig löschen" }) {
  const first = await confirmAction({ title, eyebrow: "GEFÄHRLICH", message, confirmLabel: "Ja, weiter", danger: true });
  if (!first) return false;
  const second = await confirmAction({
    title: "Wirklich löschen?",
    eyebrow: "LETZTE RÜCKFRAGE",
    message: `${title}: Das lässt sich nicht rückgängig machen. Jetzt wirklich fortfahren?`,
    confirmLabel,
    danger: true,
  });
  return Boolean(second);
}

function normalizeStremioManifestUrl(value) {
  let clean = String(value || "").trim();
  if (!clean) return "";
  if (clean.startsWith("stremio://")) {
    const payload = clean.slice("stremio://".length).trim();
    clean = /^https?:\/\//i.test(payload) ? payload : `https://${payload}`;
  }
  if (!/^https?:\/\//i.test(clean)) clean = `https://${clean}`;
  clean = clean.split("#", 1)[0].trim();
  clean = clean.replace(/\/manifest\.json[^/?]*(?=\?|$)/i, "/manifest.json");
  const [base, query = ""] = clean.split("?", 2);
  const manifestBase = base.replace(/\/+$/, "").endsWith("/manifest.json")
    ? base.replace(/\/+$/, "")
    : `${base.replace(/\/+$/, "")}/manifest.json`;
  return query ? `${manifestBase}?${query}` : manifestBase;
}

function normalizeAddonLinkField() {
  const input = byId("addon-url");
  const normalized = normalizeStremioManifestUrl(input.value);
  if (!normalized) return;
  input.value = normalized;
}

function renderMetrics(metrics) {
  const definitions = [
    ["accounts", "Accounts", metrics.accounts, undefined, "info"],
    ["snapshots", "Snapshots", metrics.snapshots, undefined, "violet"],
    ["sessions", "Geräte online", metrics.online_devices, "online-filter", "ok"],
    ["sessions", "Gültige Logins", metrics.active_sessions, "sessions-info", "teal"],
    ["events", "Events · 24 h", metrics.events_24h, undefined, "orange"],
    ["database", "Datenbank", formatBytes(metrics.database_bytes), undefined, "pink"],
  ];
  const container = byId("metrics");
  container.replaceChildren();
  definitions.forEach(([icon, label, value, action, tone], index) => {
    const item = document.createElement(action ? "button" : "div");
    item.className = `metric is-${tone}`;
    if (action) {
      item.type = "button";
      item.classList.add("metric-action");
      item.dataset.action = action;
    }
    if (action === "online-filter" && state.onlineOnly)
      item.classList.add("active");
    item.style.animationDelay = `${index * 35}ms`;
    const iconNode = document.createElement("span");
    iconNode.className = "metric-icon";
    if (metricIcons[icon]) iconNode.append(svgIcon(metricIcons[icon]));
    const body = document.createElement("div");
    body.className = "metric-body";
    const labelNode = document.createElement("span");
    labelNode.className = "metric-label";
    labelNode.textContent = label;
    const valueNode = document.createElement("strong");
    valueNode.className = "metric-value";
    valueNode.textContent = value ?? 0;
    body.append(labelNode, valueNode);
    item.append(iconNode, body);
    if (action === "online-filter") {
      item.title = "Nur Accounts mit aktuell online gesehenen Geräten anzeigen";
      item.addEventListener("click", () => {
        state.onlineOnly = true;
        clearAccountSearch();
        selectView("accounts");
      });
    } else if (action === "sessions-info") {
      item.title =
        "Gültige Logins sind aktive Refresh-Sessions. Ein Gerät kann mehrere Logins haben; Geräte online basiert auf authentifizierten Heartbeats der letzten 90 Sekunden.";
      item.addEventListener("click", () =>
        showToast(
          "Gültige Logins = aktive Refresh-Sessions. Revisionen = Cloud-Snapshot-Versionen; jede gespeicherte Account-/Profiländerung erhöht sie um 1.",
          "info",
        ),
      );
    }
    container.append(item);
  });
}

async function loadDashboard() {
  const started = performance.now();
  let metrics;
  try {
    metrics = await api("/admin-api/overview");
  } catch (error) {
    byId("dashboard-system").replaceChildren();
    renderDashboardFacts("dashboard-system", [["Backend / Datenbank", "Prüfung fehlgeschlagen"], ["Fehler", error.message]]);
    throw error;
  }
  const responseMs = Math.round(performance.now() - started);
  renderMetrics(metrics);
  const system = metrics.system;
  const hours = Math.floor(system.uptime_seconds / 3600);
  renderDashboardFacts("dashboard-system", [
    ["Admin API", `Erreichbar · ${responseMs} ms`],
    ["Datenbank", system.database_connected ? `Verbunden · Abfrage ${system.database_query_ms} ms` : "Nicht verbunden"],
    ["Laufzeit", `${Math.floor(hours / 24)} Tage · ${hours % 24} Std. · ${Math.floor(system.uptime_seconds / 60) % 60} Min.`],
    ["Node.js", system.node_version],
    ["Plattform", system.platform],
    ["Messzeitpunkt", formatDate(system.checked_at)],
  ]);
  renderDashboardFacts("dashboard-cloud", [
    ["Profile", metrics.profiles],
    ["Weiterschauen-Einträge (Server-Tabelle)", metrics.watch_history_items],
    ["Gesehen-Markierungen", metrics.watch_state_items],
    ["Neue Accounts · 24 h", metrics.new_accounts_24h],
    ["Neue Accounts · 7 Tage", metrics.new_accounts_7d],
    ["Snapshots aktualisiert · 24 h", metrics.syncs_24h],
  ]);
  renderDashboardFacts("dashboard-resources", [
    ["Datenbankgröße", formatBytes(metrics.database_bytes)],
    ["Prozess-RAM (RSS)", formatBytes(system.memory_rss_bytes)],
    ["JS-Heap belegt / reserviert", `${formatBytes(system.heap_used_bytes)} / ${formatBytes(system.heap_total_bytes)}`],
    ["Host-RAM frei / gesamt", `${formatBytes(system.host_memory_free_bytes)} / ${formatBytes(system.host_memory_total_bytes)}`],
    ["Prozess-CPU · Ø seit Start", `${system.cpu_average_percent.toLocaleString("de-DE")} %`],
  ]);
  byId("dashboard-backend-version").textContent = metrics.versions.backend;
  byId("dashboard-backend-release").href = versionReleaseUrl("backend", metrics.versions.backend);
  renderDashboardActivity("dashboard-recent-accounts", metrics.recent_accounts.map(account => ({
    title: account.email, detail: `Registriert · ${formatDate(account.created_at)}`,
  })), "Noch keine Accounts vorhanden.");
  renderDashboardActivity("dashboard-recent-audits", metrics.recent_audits.map(audit => ({
    title: formatAuditOperation(audit.operation),
    detail: `${auditAccountLabel(audit, "Account entfernt")} · ${formatDate(audit.created_at)}${audit.reason ? ` · ${audit.reason}` : ""}`,
  })), "Noch keine Änderungen protokolliert.");
  markStand("dashboard-home-view");
  await Promise.all([loadLiveVersions(), loadDeviceActivity(), loadSyncAlerts(), loadVersionSummary()]);
}

// Which accounts push the most; the data comes from the push log, so it starts with migration 015/016.
// Short form for the table chips: most devices are Android, so only other platforms are named.
const syncSectionLabels = {
  catalogsByProfile: "Kataloge",
  catalogsUpdatedAtByProfile: "Katalog-Zeitstempel",
  iptvByProfile: "IPTV",
  addonsByProfile: "Addons",
  watchlistByProfile: "Merkliste",
  watchlistUpdatedAtByProfile: "Merkliste-Zeitstempel",
  watchlistRemovedByProfile: "Merkliste entfernt",
  localContinueWatchingByProfile: "Weiterschauen",
  dismissedContinueWatchingByProfile: "Weiterschauen entfernt",
  localWatchedMoviesByProfile: "Gesehene Filme",
  localWatchedEpisodesByProfile: "Gesehene Folgen",
  localWatchedMovieChangesByProfile: "Filme gesehen (Änderung)",
  localWatchedEpisodeChangesByProfile: "Folgen gesehen (Änderung)",
  mdbListSyncByProfile: "MDBList",
  fieldUpdatedAt: "Änderungszeiten",
  activeProfileId: "Aktives Profil",
  userId: "Konto-Id",
};

function syncSectionLabel(name) {
  // "iptvByProfile.tvSession": a field inside a per-profile section.
  const [section, field] = name.split(".");
  if (field !== undefined) return `${syncSectionLabel(section)}: ${field === "*" ? "Profil neu/entfernt" : field}`;
  return syncSectionLabels[name] ?? name.replace(/ByProfile$/, "");
}

function deviceChipLabel(platform, deviceType) {
  if (platform === "android") return { tv: "TV", phone: "Handy", mobile: "Handy", tablet: "Tablet" }[deviceType] || "Android";
  return deviceMixLabel(platform, deviceType);
}

// Cloud-sync traffic of the last day. The full table lives in "Sync Stats"; the dashboard only shows the accounts
// rated "hoch" or "sehr hoch". The data comes from the push log, so it starts with migration 015/016.
const syncViewIds = { status: "sync-health-status", facts: "sync-health-facts", table: "sync-health-table", body: "sync-health-body" };
const syncAlertIds = { status: "sync-alert-status", table: "sync-alert-table", body: "sync-alert-body" };

const loadSyncHealth = () => renderSyncHealth(syncViewIds, false);
const loadSyncAlerts = () => renderSyncHealth(syncAlertIds, true);

// Load level of an account's busiest hour: label and badge class, shared by the dashboard and the maintenance table.
const syncLevels = {
  ok: ["normal", "count-badge is-ok"],
  high: ["hoch", "changed-badge"],
  flood: ["sehr hoch", "count-badge is-danger"],
};

async function renderSyncHealth(ids, onlyConspicuous) {
  const status = byId(ids.status);
  const facts = ids.facts ? byId(ids.facts) : null;
  const table = byId(ids.table);
  const token = state.token;
  let health;
  try {
    health = await api("/admin-api/sync-health");
  } catch (error) {
    if (token !== state.token) return;
    facts?.replaceChildren();
    table.classList.add("hidden");
    status.textContent = `Sync-Gesundheit konnte nicht geladen werden: ${error.message}`;
    return;
  }
  if (token !== state.token) return;
  facts?.replaceChildren();
  byId(ids.body).replaceChildren();
  if (!health.available) {
    table.classList.add("hidden");
    status.textContent = "Noch keine Messdaten: Die Migrationen 015 und 016 (Push-Log) müssen auf dem Server gelaufen sein.";
    return;
  }
  const demoNote = health.demo ? "Demo-Daten · simulierte Pushes" : "";
  const { totals } = health;
  const percent = (value) => `${(value * 100).toLocaleString("de-DE", { maximumFractionDigits: 0 })} %`;
  if (facts) {
    facts.replaceChildren(
      statTile("Pushes", totals.pushes.toLocaleString("de-DE"), { tone: "accent", hint: "So oft haben Geräte in den letzten 24 Stunden ihren Stand in die Cloud hochgeladen." }),
      statTile("Davon ohne Änderung", totals.unchanged.toLocaleString("de-DE"), {
        sub: totals.pushes ? percent(totals.unchanged / totals.pushes) : "",
        tone: totals.pushes && totals.unchanged / totals.pushes >= 0.4 ? "warn" : "ok",
        hint: "Uploads, die nichts Neues enthielten. Sie kosten Datenverkehr, ändern aber nichts.",
      }),
      statTile("Konflikte (409)", totals.conflicts.toLocaleString("de-DE"), {
        tone: !totals.conflicts ? "ok" : totals.pushes && totals.conflicts / totals.pushes >= 0.05 ? "danger" : "info",
        hint: "Ein Gerät wollte auf einen veralteten Stand aufbauen und wurde abgewiesen. Einzelne sind normal.",
      }),
      statTile("Upload gesamt", formatBytes(totals.bytes), { tone: "violet", hint: "Alle hochgeladenen Daten der letzten 24 Stunden." }),
      statTile("Accounts mit Pushes", totals.accounts.toLocaleString("de-DE"), { tone: "teal", hint: "Wie viele Accounts in den letzten 24 Stunden hochgeladen haben." }),
      statTile("Anteil der 10 häufigsten", totals.pushes ? percent(totals.topShare) : "—", { tone: "info", hint: "Wie viel der Pushes von den zehn Accounts mit den meisten Pushes kommt." }),
    );
  }
  const levels = syncLevels;
  const accounts = onlyConspicuous ? health.accounts.filter((account) => account.level !== "ok") : health.accounts;
  const rows = accounts.map((account) => {
    const row = document.createElement("tr");
    const [levelLabel, levelClass] = levels[account.level] ?? levels.ok;
    const badge = document.createElement("span");
    badge.className = levelClass;
    badge.textContent = levelLabel;
    const level = document.createElement("td");
    level.append(badge);
    const devices = document.createElement("div");
    devices.className = "sync-devices";
    const shown = new Set();
    for (const device of account.appVersions) {
      const label = deviceChipLabel(device.platform, device.deviceType);
      // Web reports itself as "web" or "phone"; both look the same here.
      if (shown.has(`${label}|${device.version}`)) continue;
      shown.add(`${label}|${device.version}`);
      const chip = document.createElement("span");
      chip.className = "sync-device";
      const kind = document.createElement("span");
      kind.className = `sync-device-kind${deviceKindToneByLabel[label] ? ` tone-${deviceKindToneByLabel[label]}` : ""}`;
      kind.textContent = label;
      const version = document.createElement("span");
      version.className = "sync-device-version";
      version.textContent = device.version || "?";
      chip.append(kind, version);
      devices.append(chip);
    }
    if (account.liveTvPushLoop) {
      const chip = document.createElement("span");
      chip.className = "sync-device is-old";
      chip.textContent = "Alte App: Live-TV-Stand alle 21 s";
      chip.title = "Android-Apps vor 2.6.040 laden nach jedem Senderwechsel hoch, bis zu alle 21 Sekunden. Hilft nur ein App-Update.";
      devices.append(chip);
    }
    // What the pushes of this account changed (names of snapshot sections): a device that keeps overwriting another one
    // shows up as the same section over and over.
    const sections = document.createElement("div");
    sections.className = "sync-sections";
    for (const section of account.changedSections || []) {
      const chip = document.createElement("span");
      chip.className = "sync-section";
      const name = document.createElement("span");
      name.className = "sync-section-name";
      name.textContent = syncSectionLabel(section.name);
      const count = document.createElement("span");
      count.className = "sync-section-count";
      count.textContent = `×${section.pushes.toLocaleString("de-DE")}`;
      chip.append(name, count);
      chip.title = `${section.pushes} Pushes der letzten 24 Stunden haben den Abschnitt „${section.name}“ des Snapshots verändert. Steht derselbe Abschnitt bei sehr vielen Pushes, überschreiben sich zwei Geräte gegenseitig.`;
      sections.append(chip);
    }
    if (account.withoutDevice) {
      const chip = document.createElement("span");
      chip.className = "sync-device is-anonymous";
      chip.textContent = `${account.withoutDevice.toLocaleString("de-DE")} Pushes ohne Geräte-Id`;
      chip.title = "Stammt vom Web-Player oder einer sehr alten App";
      devices.append(chip);
    }
    if (!devices.hasChildNodes()) devices.textContent = "—";
    const devicesCell = document.createElement("td");
    devicesCell.append(devices);
    const sectionsCell = document.createElement("td");
    if (sections.hasChildNodes()) sectionsCell.append(sections);
    else sectionsCell.textContent = "—";
    // Numbers are right-aligned; a zero is dimmed and the figures that matter get a colour.
    const figure = (value, text, tone = "") => textCell(text, `num${value ? "" : " is-zero"}${tone ? ` ${tone}` : ""}`);
    // The peak hour, with how many hours reached the "high" mark: one busy hour alone is not rated.
    const peakFigure = (item) => {
      const cell = figure(item.peakPerHour, item.peakPerHour.toLocaleString("de-DE"), item.level !== "ok" ? "is-hot" : "");
      if (item.busyHours) cell.title = `${item.busyHours} ${item.busyHours === 1 ? "Stunde" : "Stunden"} mit mindestens ${health.thresholds.high} Pushes in den letzten 24 Stunden`;
      return cell;
    };
    row.append(
      textCell(account.email || account.accountId, "account-primary"),
      level,
      figure(account.pushes, account.pushes.toLocaleString("de-DE")),
      peakFigure(account),
      figure(account.unchanged, account.unchanged.toLocaleString("de-DE")),
      figure(account.conflicts, account.conflicts.toLocaleString("de-DE"), account.conflicts ? "is-hot" : ""),
      figure(account.bytes, formatBytes(account.bytes)),
      devicesCell,
      sectionsCell,
    );
    return makeAccountRow(row, account.accountId);
  });
  byId(ids.body).replaceChildren(...rows);
  table.classList.toggle("hidden", rows.length === 0);
  let message;
  if (!health.accounts.length) message = "In den letzten 24 Stunden gab es keine Pushes.";
  else if (onlyConspicuous) {
    message = rows.length
      ? `${rows.length} von ${health.accounts.length} Accounts mit den meisten Pushes sind auffällig (ab ${health.thresholds.high} Pushes pro Stunde in mindestens ${health.thresholds.sustainedHours} Stunden, oder ab ${health.thresholds.flood} in einer).`
      : `Keine auffälligen Accounts: Keiner der ${health.accounts.length} Accounts mit den meisten Pushes hält ${health.thresholds.high} Pushes pro Stunde über ${health.thresholds.sustainedHours} Stunden.`;
  } else message = "";
  status.textContent = [demoNote, message].filter(Boolean).join(" · ");
}
const versionStatusState = { view: "outdated", data: null };

const versionChipLimit = 6;

// Identical devices (same type and version) collapse into one chip with a count; long lists are cut off.
function versionChipsFor(devices) {
  const groups = new Map();
  for (const device of devices) {
    const label = deviceChipLabel(device.platform, device.deviceType);
    const key = `${label}|${device.version || ""}`;
    const group = groups.get(key);
    if (group) {
      group.count += 1;
      if (new Date(device.lastSeen) > new Date(group.lastSeen)) group.lastSeen = device.lastSeen;
    } else {
      groups.set(key, { label, version: device.version, behind: device.behind, distribution: device.distribution, lastSeen: device.lastSeen, count: 1 });
    }
  }
  const all = [...groups.values()];
  const shown = all.slice(0, versionChipLimit);
  const hidden = all.slice(versionChipLimit);
  const wrap = document.createElement("div");
  wrap.className = "sync-devices";
  for (const group of shown) {
    const chip = document.createElement("span");
    chip.className = "sync-device";
    const kind = document.createElement("span");
    kind.className = `sync-device-kind${deviceKindToneByLabel[group.label] ? ` tone-${deviceKindToneByLabel[group.label]}` : ""}`;
    kind.textContent = group.label;
    const version = document.createElement("span");
    version.className = "sync-device-version";
    version.textContent = group.version || "?";
    chip.append(kind, version);
    if (group.behind) {
      const behind = document.createElement("span");
      behind.className = "sync-device-behind";
      behind.textContent = `−${group.behind}`;
      chip.append(behind);
    }
    if (group.count > 1) {
      const count = document.createElement("span");
      count.className = "sync-device-count";
      count.textContent = `×${group.count}`;
      chip.append(count);
    }
    chip.title = [
      `Zuletzt gesehen ${formatDate(group.lastSeen)}`,
      group.behind ? `${group.behind} ${group.behind === 1 ? "Version" : "Versionen"} hinter dem Release` : null,
      group.distribution ? `Variante: ${group.distribution}` : null,
      group.count > 1 ? `${group.count} Geräte` : null,
    ].filter(Boolean).join(" · ");
    wrap.append(chip);
  }
  if (hidden.length) {
    const more = document.createElement("span");
    more.className = "sync-device is-anonymous";
    more.textContent = `+${hidden.length} weitere`;
    more.title = hidden.map((group) => `${group.label} ${group.version || "?"}${group.count > 1 ? ` ×${group.count}` : ""}`).join(" · ");
    wrap.append(more);
  }
  return wrap;
}
function renderVersionStatusTables() {
  const data = versionStatusState.data;
  const outdatedTable = byId("version-outdated-table");
  const noneTable = byId("version-none-table");
  document.querySelectorAll("[data-version-view]").forEach((button) =>
    button.setAttribute("aria-pressed", String(button.dataset.versionView === versionStatusState.view)));
  if (!data?.available) {
    outdatedTable.classList.add("hidden");
    noneTable.classList.add("hidden");
    return;
  }
  const outdatedRows = data.accounts.map((account) => {
    const row = document.createElement("tr");
    const devices = document.createElement("td");
    devices.append(versionChipsFor(account.devices));
    row.append(
      textCell(account.email || account.accountId, "account-primary"),
      devices,
      textCell(formatDate(account.lastSeen)),
    );
    return makeAccountRow(row, account.accountId);
  });
  const noneRows = data.withoutDevice.map((account) => {
    const row = document.createElement("tr");
    row.append(
      textCell(account.email || account.accountId, "account-primary"),
      textCell(account.lastSync ? formatDate(account.lastSync) : "Nie synchronisiert"),
    );
    return makeAccountRow(row, account.accountId);
  });
  byId("version-outdated-body").replaceChildren(...outdatedRows);
  byId("version-none-body").replaceChildren(...noneRows);
  const showOutdated = versionStatusState.view === "outdated";
  outdatedTable.classList.toggle("hidden", !showOutdated || !outdatedRows.length);
  noneTable.classList.toggle("hidden", showOutdated || !noneRows.length);
}

const versionPlatformNames = { android: "Android", web: "Web" };

// Tiles and the spread of versions: shown on the dashboard and above the lists in "Version Stats".
function renderVersionOverview(data, ids) {
  const status = byId(ids.status);
  const tiles = byId(ids.tiles);
  const spreadNode = byId(ids.spread);
  tiles.replaceChildren();
  spreadNode.replaceChildren();
  if (!data.available) {
    status.textContent = "Noch keine Messdaten: Die Geräteliste (Live-Status) ist auf dem Server nicht vorhanden.";
    return;
  }
  const { totals, latest, lookupErrors = {} } = data;
  const lookupFailed = Object.keys(lookupErrors);
  status.textContent = [
    data.demo ? "Demo-Daten · simulierter Versionsstand" : "",
    lookupFailed.length
      ? `Aktuelle Version nicht abrufbar für ${lookupFailed.map((name) => versionPlatformNames[name] || name).join(", ")}; diese Geräte zählen als „unbekannt“.`
      : "",
  ].filter(Boolean).join(" · ");

  const share = (value) => (totals.devices ? `${Math.round(value / totals.devices * 100)} %` : "—");
  const number = (value) => value.toLocaleString("de-DE");
  const accountsTotal = totals.accountsTotal ?? totals.accounts + totals.accountsWithoutDevice;
  // Top row counts accounts (all 136, say), bottom row counts devices of the accounts whose version is known.
  const tileData = [
    {
      label: "Aktuelle Version",
      tone: "accent",
      lines: ["android", "web"].map((name) => `${versionPlatformNames[name]} ${latest[name] ?? "—"}`),
    },
    { label: "Accounts gesamt", tone: "info", hint: "Alle registrierten Konten.", value: number(accountsTotal) },
    { label: "Version bekannt", tone: "teal", hint: `Accounts, von denen sich in den letzten ${data.windowDays} Tagen ein Gerät mit der App-Version gemeldet hat.`, value: number(totals.accounts), sub: accountsTotal ? `${Math.round(totals.accounts / accountsTotal * 100)} %` : "" },
    {
      label: "Version unbekannt",
      tone: "violet",
      hint: "Accounts ohne Gerätemeldung: Dort läuft eine sehr alte App, oder das Gerät wurde entfernt und meldet sich beim nächsten App-Start wieder.",
      value: number(totals.accountsWithoutDevice),
      sub: accountsTotal ? `${Math.round(totals.accountsWithoutDevice / accountsTotal * 100)} %` : "",
    },
    { label: "Geräte mit bekannter Version", tone: "pink", hint: `Geräte in der Geräteliste, die sich in den letzten ${data.windowDays} Tagen gemeldet haben.`, value: number(totals.devices) },
    { label: "Davon auf aktueller Version", value: number(totals.current), sub: share(totals.current), tone: "ok" },
    { label: "Davon veraltet", value: number(totals.outdated), sub: share(totals.outdated), tone: totals.outdated ? "warn" : "ok" },
    { label: "Accounts mit veralteten Geräten", hint: "Gezählt unter den Accounts mit bekannter Version.", value: number(totals.accountsOutdated), sub: `von ${number(totals.accounts)}`, tone: totals.accountsOutdated ? "warn" : "ok" },
  ];
  const extras = [
    totals.unknown ? `${number(totals.unknown)} Geräte mit unbekannter Version` : "",
    totals.ahead ? `${number(totals.ahead)} ${totals.ahead === 1 ? "Gerät" : "Geräte"} neuer als das Release` : "",
    totals.staleDevices ? `${number(totals.staleDevices)} ${totals.staleDevices === 1 ? "Gerät" : "Geräte"} in der Liste, aber seit über ${data.windowDays} Tagen still` : "",
    totals.supersededDevices ? `${number(totals.supersededDevices)} ersetzte ${totals.supersededDevices === 1 ? "Gerät" : "Geräte"} nicht mitgezählt` : "",
  ].filter(Boolean);
  if (extras.length) status.textContent = [status.textContent, `Zusätzlich: ${extras.join(", ")}.`].filter(Boolean).join(" · ");
  for (const tile of tileData) {
    const node = document.createElement("div");
    node.className = `stat-tile${tile.tone ? ` is-${tile.tone}` : ""}`;
    const label = document.createElement("span");
    label.className = "stat-tile-label";
    label.textContent = tile.label;
    label.prepend(tileIconNode(tile.label));
    if (tile.hint) label.append(infoTip(tile.hint));
    node.append(label);
    if (tile.lines) {
      const lines = document.createElement("div");
      lines.className = "stat-tile-lines";
      for (const text of tile.lines) {
        const line = document.createElement("strong");
        line.textContent = text;
        lines.append(line);
      }
      node.append(lines);
    } else {
      const value = document.createElement("strong");
      value.className = "stat-tile-value";
      value.textContent = tile.value;
      node.append(value);
      if (tile.sub) {
        const sub = document.createElement("small");
        sub.className = "stat-tile-sub";
        sub.textContent = tile.sub;
        value.append(sub);
      }
    }
    tiles.append(node);
  }

  const statusLabels = { current: "aktuell", outdated: "veraltet", ahead: "neuer", unknown: "unbekannt" };
  const platforms = Object.keys(data.spread).sort((a, b) => {
    const order = ["android", "web"];
    const left = order.indexOf(a) < 0 ? order.length : order.indexOf(a);
    const right = order.indexOf(b) < 0 ? order.length : order.indexOf(b);
    return left - right || a.localeCompare(b);
  });
  for (const platform of platforms) {
    const line = document.createElement("div");
    line.className = "version-spread-row";
    const name = document.createElement("span");
    name.className = "version-spread-name";
    name.textContent = versionPlatformNames[platform] || platform;
    const chips = document.createElement("div");
    chips.className = "version-spread-chips";
    for (const entry of data.spread[platform]) {
      const chip = document.createElement("span");
      chip.className = `version-chip is-${entry.status}`;
      chip.title = `${statusLabels[entry.status]} · ${entry.devices} ${entry.devices === 1 ? "Gerät" : "Geräte"}`;
      const label = document.createElement("span");
      label.textContent = entry.version || "ohne Angabe";
      const count = document.createElement("strong");
      count.textContent = `×${entry.devices.toLocaleString("de-DE")}`;
      chip.append(label, count);
      chips.append(chip);
    }
    line.append(name, chips);
    spreadNode.append(line);
  }
}

// Use of the web player as a whole. A "browser profile" is what the web player calls a device: the id lives in the
// browser, so a private window or cleared site data creates a new one.
function renderWebUsage(data) {
  const tiles = byId("web-usage-tiles");
  const spread = byId("web-usage-spread");
  tiles.replaceChildren();
  spread.replaceChildren();
  const web = data.available ? data.web : null;
  byId("web-usage-note").textContent = web
    ? "Gezählt werden Browser-Profile, nicht Personen und nicht Geräte: Die Kennung liegt im Browser, ein privates Fenster, gelöschte Browserdaten oder ein zweiter Browser erzeugen eine neue. " +
      "Die Zahlen kommen aus dem Aktivitätsverlauf (bleibt auch nach dem Aufräumen der Geräteliste erhalten); „heute“ zählt ab Mitternacht. " +
      "Die Versionen sind die, die die Browser zuletzt gemeldet haben. Ein Browser lädt beim nächsten Besuch von selbst die neueste Version, deshalb steht der Web-Player nicht in „Veraltet“ und nicht in der Geräteliste der Accounts."
    : "";
  if (!web) return;
  const number = (value) => value.toLocaleString("de-DE");
  const items = [
    { label: "Aktiv heute", tone: "ok", value: number(web.activeToday) },
    { label: "Aktiv in 7 Tagen", tone: "teal", value: number(web.active7Days) },
    { label: "Aktiv in 30 Tagen", tone: "info", value: number(web.active30Days), sub: `${number(web.accounts30Days)} ${web.accounts30Days === 1 ? "Account" : "Accounts"}` },
    { label: "Accounts nur mit Web-Player", tone: "orange", value: number(data.totals.accountsWebOnly ?? 0) },
  ];
  for (const item of items) {
    const node = document.createElement("div");
    node.className = `stat-tile is-${item.tone}`;
    const label = document.createElement("span");
    label.className = "stat-tile-label";
    label.textContent = item.label;
    label.prepend(tileIconNode(item.label));
    const value = document.createElement("strong");
    value.className = "stat-tile-value";
    value.textContent = item.value;
    if (item.sub) {
      const sub = document.createElement("small");
      sub.className = "stat-tile-sub";
      sub.textContent = item.sub;
      value.append(sub);
    }
    node.append(label, value);
    tiles.append(node);
  }
  if (web.versions.length) {
    const line = document.createElement("div");
    line.className = "version-spread-row";
    const name = document.createElement("span");
    name.className = "version-spread-name";
    name.textContent = "Versionen";
    const chips = document.createElement("div");
    chips.className = "version-spread-chips";
    for (const entry of web.versions) {
      const chip = document.createElement("span");
      chip.className = `version-chip is-${entry.status}`;
      chip.title = `${entry.status === "current" ? "aktuell" : entry.status === "outdated" ? "ältere Version" : "unbekannt"} · ${entry.profiles} ${entry.profiles === 1 ? "Browser-Profil" : "Browser-Profile"}`;
      const label = document.createElement("span");
      label.textContent = entry.version || "ohne Angabe";
      const count = document.createElement("strong");
      count.textContent = `×${number(entry.profiles)}`;
      chip.append(label, count);
      chips.append(chip);
    }
    line.append(name, chips);
    spread.append(line);
  }
}

const versionSummaryIds = { status: "version-summary-status", tiles: "version-summary-tiles", spread: "version-summary-spread" };
const versionViewIds = { status: "version-status-status", tiles: "version-status-tiles", spread: "version-spread" };

async function loadVersionSummary() {
  const token = state.token;
  try {
    const data = await api("/admin-api/version-status");
    if (token !== state.token) return;
    renderVersionOverview(data, versionSummaryIds);
  } catch (error) {
    if (token !== state.token) return;
    byId(versionSummaryIds.tiles).replaceChildren();
    byId(versionSummaryIds.spread).replaceChildren();
    byId(versionSummaryIds.status).textContent = `Versionsstand konnte nicht geladen werden: ${error.message}`;
  }
}

async function loadVersionStatus() {
  const token = state.token;
  let data;
  try {
    data = await api("/admin-api/version-status");
  } catch (error) {
    if (token !== state.token) return;
    versionStatusState.data = null;
    renderWebUsage({ available: false });
    byId(versionViewIds.tiles).replaceChildren();
    byId(versionViewIds.spread).replaceChildren();
    renderVersionStatusTables();
    byId(versionViewIds.status).textContent = `Versionsstand konnte nicht geladen werden: ${error.message}`;
    return;
  }
  if (token !== state.token) return;
  versionStatusState.data = data;
  byId("version-count-outdated").textContent = "";
  byId("version-count-none").textContent = "";
  renderVersionOverview(data, versionViewIds);
  renderWebUsage(data);
  if (!data.available) {
    renderVersionStatusTables();
    return;
  }
  const { totals } = data;
  byId("version-count-outdated").textContent = totals.accountsOutdated.toLocaleString("de-DE");
  byId("version-count-none").textContent = totals.accountsWithoutDevice.toLocaleString("de-DE");
  byId("version-status-note").textContent =
    "So lesen sich die Karten: Die obere Reihe zählt Accounts, die untere Geräte. " +
    `Die Version eines Geräts kennt das Panel nur aus dessen Live-Status (Meldung alle 30 Sekunden, solange die App offen ist). ` +
    `„Version bekannt“ sind Accounts, von denen sich in den letzten ${data.windowDays} Tagen ein Gerät gemeldet hat; die Geräte darunter sind genau deren Geräte. ` +
    "„Version unbekannt“ sind alle übrigen Accounts: entweder läuft dort eine sehr alte App (Live-Status gibt es ab App 2.5.084) oder ihr Eintrag wurde entfernt (Offline-Geräte entfernen, Wartung) und kommt beim nächsten App-Start von selbst zurück. Diese Accounts sind nicht inaktiv. " +
    `Ersetzte Geräte zählen nicht mit: Meldet sich ein Gerät seit ${data.supersededDays ?? 3} Tagen nicht mehr, obwohl ein neueres Gerät desselben Accounts, derselben Plattform und Art aktiv ist, gilt es als ersetzt (zum Beispiel nach einer Neuinstallation, die eine neue Geräte-Id anlegt). Unter Wartung lassen sich solche Einträge entfernen. ` +
    "Der Web-Player ist hier nicht mitgezählt (siehe „Nutzung des Web-Players“). " +
    "Aktuell heißt: gleiche Version wie das veröffentlichte APK-Release; " +
    "Entwicklungs-Builds mit Zusatz wie „-debug“ zählen nach ihrer Versionsnummer. " +
    "Das Diagramm „Aktive Geräte pro Tag“ im Dashboard behält entfernte Geräte, deshalb ist dessen Zahl größer." +
    (data.accountsTruncated ? ` Angezeigt werden die ersten ${data.accounts.length} Accounts.` : "");
  if (versionStatusState.view === "none" && !totals.accountsWithoutDevice) versionStatusState.view = "outdated";
  renderVersionStatusTables();
}
document.querySelectorAll("[data-version-view]").forEach((button) => {
  button.addEventListener("click", () => {
    versionStatusState.view = button.dataset.versionView;
    renderVersionStatusTables();
  });
});

let deviceActivityDays = 7;
let deviceActivityRequest = 0;
async function loadDeviceActivity() {
  const request = ++deviceActivityRequest;
  const token = state.token;
  const chart = byId("device-activity-chart");
  const status = byId("device-activity-status");
  // The previous chart stays until the new data is ready, so a refresh does not collapse the panel.
  if (!chart.hasChildNodes()) status.textContent = "Geräteaktivität wird geladen…";
  try {
    const result = await api(`/admin-api/device-activity?days=${deviceActivityDays}`);
    if (request !== deviceActivityRequest || token !== state.token) return;
    const columns = [];
    const peak = Math.max(1, ...result.days.map(day => day.devices));
    const total = result.days.reduce((sum, day) => sum + day.devices, 0);
    status.textContent = result.demo ? "Demo-Daten · simulierte Geräteaktivität" :
      total === 0 ? "Noch keine Aktivität im gewählten Zeitraum erfasst. Frühere Tage werden nicht nachträglich rekonstruiert." : "";
    chart.style.setProperty("--activity-days", result.days.length);
    // Long ranges get thin bars without numbers; only every few days carries a date.
    const dense = result.days.length > 31;
    const labelStep = Math.ceil(result.days.length / 12);
    chart.classList.toggle("is-dense", dense);
    result.days.forEach((day, index) => {
      const date = new Date(`${day.date}T00:00:00Z`);
      const label = new Intl.DateTimeFormat("de-DE", { day: "2-digit", month: "2-digit", timeZone: "UTC" }).format(date);
      const column = document.createElement("div");
      column.className = "device-activity-column";
      column.tabIndex = 0;
      column.title = `${label} (UTC): ${day.devices} ${day.devices === 1 ? "Gerät" : "Geräte"} an diesem Tag aktiv`;
      column.setAttribute("aria-label", column.title);
      const value = document.createElement("span");
      value.className = "device-activity-value";
      value.textContent = day.devices;
      const track = document.createElement("div");
      track.className = "device-activity-track";
      const bar = document.createElement("div");
      bar.className = "device-activity-bar";
      bar.style.height = `${day.devices / peak * 100}%`;
      track.append(bar);
      const caption = document.createElement("span");
      caption.className = "device-activity-date";
      caption.textContent = !dense || index % labelStep === 0 ? label : "";
      column.append(value, track, caption);
      columns.push(column);
    });
    chart.replaceChildren(...columns);
    const dayCount = result.days.length;
    renderDeviceMix(
      result.mix || [],
      deviceActivityDays === "all"
        ? `seit Beginn der Aufzeichnung (${dayCount} ${dayCount === 1 ? "Tag" : "Tage"})`
        : `in den letzten ${dayCount} Tagen`,
    );
    const distinct = (result.mix || []).reduce((sum, row) => sum + row.devices, 0);
    byId("device-activity-note").textContent = total
      ? `Jeder Balken zählt die Geräte, die an diesem Tag aktiv waren; ein Gerät, das an mehreren Tagen läuft, steht in jedem dieser Balken (Summe der Balken: ${total.toLocaleString("de-DE")}). ` +
        `Der Kreis rechts zählt jedes Gerät nur einmal im ganzen Zeitraum (${distinct.toLocaleString("de-DE")}). ` +
        "Beides stammt aus dem Aktivitätsverlauf und enthält auch Geräte, die später aus der Geräteliste entfernt wurden. Der heutige Tag ist noch nicht vorbei."
      : "";
  } catch (error) {
    if (request !== deviceActivityRequest || token !== state.token) return;
    chart.replaceChildren();
    byId("device-mix-donut").replaceChildren();
    byId("device-mix-legend").replaceChildren();
    byId("device-mix-note").textContent = "";
    byId("device-activity-note").textContent = "";
    status.textContent = `Geräteaktivität konnte nicht geladen werden: ${error.message}`;
    showToast(error.message, "error");
  }
}

const deviceMixColors = ["#e5a209", "#68d89b", "#5aa9ff", "#ff8778", "#b58cff", "#4fd1c5", "#9c8f7f"];

function deviceMixLabel(platform, deviceType) {
  if (!platform && !deviceType) return "Unbekannt";
  if (platform === "web") return "Web";
  const type = { tv: "TV", phone: "Handy", mobile: "Handy", tablet: "Tablet" }[deviceType] || deviceType;
  const name = platform === "android" ? "Android" : platform;
  return [name, type].filter(Boolean).join(" ");
}

function renderDeviceMix(rows, periodText) {
  const donut = byId("device-mix-donut");
  const legend = byId("device-mix-legend");
  const note = byId("device-mix-note");
  const groups = new Map();
  for (const row of rows) {
    const label = deviceMixLabel(row.platform, row.device_type);
    groups.set(label, (groups.get(label) || 0) + row.devices);
  }
  const entries = [...groups].sort((a, b) => b[1] - a[1]);
  const total = entries.reduce((sum, [, count]) => sum + count, 0);
  donut.replaceChildren();
  legend.replaceChildren();
  if (!total) {
    note.textContent = "Noch keine Geräte im Zeitraum.";
    return;
  }
  note.textContent = `${total.toLocaleString("de-DE")} verschiedene Geräte ${periodText}, jedes nur einmal gezählt.`;
  const ns = "http://www.w3.org/2000/svg";
  const radius = 15.915; // circumference 100, so dash lengths are percentages
  const svg = document.createElementNS(ns, "svg");
  svg.setAttribute("viewBox", "0 0 42 42");
  svg.setAttribute("role", "img");
  svg.setAttribute("aria-label", "Verteilung der genutzten Geräte");
  let offset = 25; // start at 12 o'clock
  entries.forEach(([label, count], index) => {
    const share = count / total * 100;
    const color = deviceMixColors[Math.min(index, deviceMixColors.length - 1)];
    const ring = document.createElementNS(ns, "circle");
    ring.setAttribute("cx", "21");
    ring.setAttribute("cy", "21");
    ring.setAttribute("r", String(radius));
    ring.setAttribute("fill", "none");
    ring.setAttribute("stroke", color);
    ring.setAttribute("stroke-width", "6");
    ring.setAttribute("stroke-dasharray", `${share} ${100 - share}`);
    ring.setAttribute("stroke-dashoffset", String(offset));
    const tip = document.createElementNS(ns, "title");
    tip.textContent = `${label}: ${count} (${share.toFixed(1)} %)`;
    ring.append(tip);
    svg.append(ring);
    offset -= share;

    const item = document.createElement("li");
    const dot = document.createElement("span");
    dot.className = "device-mix-dot";
    dot.style.background = color;
    const name = document.createElement("span");
    name.className = "device-mix-name";
    name.textContent = label;
    const count_ = document.createElement("strong");
    count_.className = "device-mix-count";
    count_.textContent = count.toLocaleString("de-DE");
    const percent = document.createElement("span");
    percent.className = "device-mix-percent";
    percent.textContent = `${Math.round(share)} %`;
    const bar = document.createElement("span");
    bar.className = "device-mix-bar";
    const fill = document.createElement("span");
    fill.style.width = `${share}%`;
    fill.style.background = color;
    bar.append(fill);
    item.append(dot, name, count_, percent, bar);
    legend.append(item);
  });
  const center = document.createElement("div");
  center.className = "device-mix-center";
  const number = document.createElement("strong");
  number.textContent = total.toLocaleString("de-DE");
  const caption = document.createElement("small");
  caption.textContent = "Geräte";
  center.append(number, caption);
  donut.append(svg, center);
}

document.querySelectorAll("[data-activity-days]").forEach(button => {
  button.addEventListener("click", () => {
    deviceActivityDays = button.dataset.activityDays === "all" ? "all" : Number(button.dataset.activityDays);
    document.querySelectorAll("[data-activity-days]").forEach(item =>
      item.setAttribute("aria-pressed", String(item === button)));
    loadDeviceActivity();
  });
});

function renderDashboardFacts(id, entries) {
  const container = byId(id);
  container.replaceChildren();
  for (const [label, value] of entries) {
    const row = document.createElement("div");
    const term = document.createElement("dt");
    term.textContent = label;
    const description = document.createElement("dd");
    if (id === "dashboard-system" && ["Admin API", "Datenbank"].includes(label)) {
      if (String(value).startsWith("Erreichbar") || String(value).startsWith("Verbunden")) {
        description.classList.add("dashboard-fact-success");
      }
    }
    description.textContent = typeof value === "number" ? value.toLocaleString("de-DE") : value;
    row.append(term, description);
    container.append(row);
  }
}

function renderDashboardActivity(id, entries, emptyLabel) {
  const container = byId(id);
  container.replaceChildren();
  for (const entry of entries) {
    const item = document.createElement("li");
    const title = document.createElement("strong");
    title.textContent = entry.title;
    const detail = document.createElement("span");
    detail.textContent = entry.detail;
    item.append(title, detail);
    container.append(item);
  }
  if (!entries.length) {
    const item = document.createElement("li");
    item.textContent = emptyLabel;
    container.append(item);
  }
}

function versionReleaseUrl(component, version) {
  const repository = "https://github.com/cyb3rgh05t/streamnet-debrid";
  if (component === "android") return `${repository}/releases/tag/${encodeURIComponent(version)}`;
  const label = component === "backend" ? "Backend" : "Web";
  return `${repository}/blob/main/CHANGELOG.md#:~:text=${encodeURIComponent(`[${label} ${version}]`)}`;
}

async function loadLiveVersions() {
  // Keep the last known versions visible while the check runs; only a first load shows placeholders.
  for (const component of ["web", "android"]) {
    const versionNode = byId(`dashboard-${component}-version`);
    if (!versionNode.textContent.trim()) versionNode.textContent = "—";
    const link = byId(`dashboard-${component}-release`);
    if (!link.getAttribute("href")) {
      link.href = component === "android"
        ? "https://github.com/cyb3rgh05t/streamnet-debrid/releases"
        : "https://github.com/cyb3rgh05t/streamnet-debrid/blob/main/CHANGELOG.md";
    }
  }
  if (!byId("dashboard-web-source").textContent.trim()) byId("dashboard-web-source").textContent = "web.streamnet.live · Wird geprüft...";
  if (!byId("dashboard-android-build").textContent.trim()) byId("dashboard-android-build").textContent = "Veröffentlichtes APK-Release · Wird geprüft...";
  try {
    const result = await api("/admin-api/versions");
    for (const component of result.components) {
      let detail;
      if (component.error) {
        detail = `Prüfung fehlgeschlagen: ${component.error}`;
      } else {
        byId(`dashboard-${component.component}-version`).textContent = component.version;
        byId(`dashboard-${component.component}-release`).href = versionReleaseUrl(component.component, component.version);
        detail = component.source;
        if (component.component === "web" && component.build) detail += ` · Build ${component.build}`;
        if (component.component === "android") detail += ` · Veröffentlicht ${formatDate(component.published_at)}`;
      }
      if (component.component === "web") byId("dashboard-web-source").textContent = detail;
      if (component.component === "android") byId("dashboard-android-build").textContent = detail;
    }
  } catch (error) {
    const message = `Versionsprüfung fehlgeschlagen: ${error.message}`;
    byId("dashboard-web-source").textContent = message;
    byId("dashboard-android-build").textContent = message;
    showToast(error.message, "error");
  }
}

let accountsRequestId = 0;

// The tiles above the account list. They count all accounts, whatever is typed in the search.
async function loadAccountStats() {
  const token = state.token;
  const stats = await api("/admin-api/account-stats");
  if (token !== state.token) return;
  const number = (value) => value.toLocaleString("de-DE");
  const share = (part) => (stats.total ? `${Math.round((part / stats.total) * 100)} %` : "");
  const tiles = [
    statTile("Accounts", number(stats.total), { tone: "accent", hint: "Alle Cloud-Konten." }),
    statTile("Neu", number(stats.new7d), { sub: `${number(stats.new24h)} in 24 Std.`, tone: "teal", hint: "Konten, die in den letzten 7 Tagen angelegt wurden (kleine Zahl: davon in den letzten 24 Stunden)." }),
    statTile("Online jetzt", number(stats.online), { tone: stats.online ? "ok" : "", hint: "Accounts mit mindestens einem Gerät, das sich in den letzten 90 Sekunden gemeldet hat. Nur neuere App-Versionen melden das." }),
    statTile("Aktiv 24 Std.", number(stats.active24h), { sub: share(stats.active24h), tone: "info", hint: "Accounts, die in den letzten 24 Stunden synchronisiert haben oder deren Gerät sich gemeldet hat." }),
    statTile("Aktiv 7 Tage", number(stats.active7d), { sub: share(stats.active7d), tone: "violet", hint: "Wie oben, für die letzten 7 Tage." }),
    statTile("Nie synchronisiert", number(stats.neverSynced), { sub: share(stats.neverSynced), tone: stats.neverSynced ? "warn" : "ok", hint: "Konten ohne Cloud-Stand: angelegt, aber nie ein Gerät synchronisiert." }),
  ];
  if (stats.pendingSignups !== null) {
    tiles.push(statTile("Unbestätigt", number(stats.pendingSignups), { tone: stats.pendingSignups ? "pink" : "", hint: "Registrierungen, deren Bestätigungslink noch gilt. Das sind noch keine Konten und zählen oben nicht mit." }));
  }
  if (stats.passwordResets7d !== null) {
    tiles.push(statTile("Passwort-Resets", number(stats.passwordResets7d), { sub: "7 Tage", hint: "Angefragte Passwort-Resets der letzten 7 Tage. Einzelheiten unter E-Mails." }));
  }
  byId("accounts-stats").replaceChildren(...tiles);
}
const loadAccountsPage = () => Promise.all([loadAccounts(), loadAccountStats()]).then(() => markStand("accounts-view"));
async function loadAccounts() {
  const requestId = ++accountsRequestId;
  const token = state.token;
  const search = byId("account-search").value;
  const { limit, offset } = state.accounts;
  const onlineOnly = state.onlineOnly;
  const accountResult = await api(
    `/admin-api/accounts?q=${encodeURIComponent(search)}&limit=${limit}&offset=${offset}&online_only=${onlineOnly ? "1" : "0"}`,
  );
  if (requestId !== accountsRequestId || token !== state.token ||
      search !== byId("account-search").value || onlineOnly !== state.onlineOnly ||
      limit !== state.accounts.limit || offset !== state.accounts.offset) return;
  state.accounts.total = accountResult.total;
  state.accounts.limit = accountResult.limit;
  state.accounts.offset = accountResult.offset;
  byId("accounts-filter-note").classList.toggle("hidden", !state.onlineOnly);
  renderAccounts(accountResult.accounts);
  renderPagination("accounts-pagination", state.accounts, (offset) => {
    state.accounts.offset = offset;
    loadAccounts().catch((error) => showToast(error.message, "error"));
  });
}

function clearAccountSearch() {
  window.clearTimeout(state.searchTimer);
  byId("account-search").value = "";
  state.accounts.offset = 0;
}

// Search text and the "devices online" filter only serve one visit to the list; leaving it (opening an account,
// switching to another section) starts the next visit unfiltered.
function resetAccountFilters() {
  clearAccountSearch();
  state.onlineOnly = false;
}

function renderAccounts(accounts) {
  const body = byId("accounts-body");
  body.replaceChildren();
  byId("accounts-empty").classList.toggle("hidden", accounts.length !== 0);
  for (const account of accounts) {
    const row = document.createElement("tr");
    row.dataset.accountId = account.id;
    row.tabIndex = 0;
    const accountCell = document.createElement("td");
    const email = document.createElement("div");
    email.className = "account-primary";
    email.textContent = account.email;
    const id = document.createElement("div");
    id.className = "account-secondary";
    id.textContent = account.id;
    accountCell.append(email, id);
    row.append(
      accountCell,
      textCell(account.profile_count),
      textCell(account.online_device_count || 0),
      textCell(account.revision),
      textCell(formatDate(account.snapshot_updated_at)),
    );
    const open = () => {
      openAccount(account.id);
    };
    row.addEventListener("click", open);
    row.addEventListener("keydown", (event) => {
      if (event.key === "Enter" || event.key === " ") {
        event.preventDefault();
        open();
      }
    });
    body.append(row);
  }
}

const metricNodeTones = { sessions: "teal", history: "pink", snapshots: "violet", created: "info" };

function metricNode(icon, label, value, tip = "") {
  const node = document.createElement("div");
  node.className = `metric is-${metricNodeTones[icon] ?? "accent"}`;
  const iconNode = document.createElement("span");
  iconNode.className = "metric-icon";
  if (metricIcons[icon]) iconNode.append(svgIcon(metricIcons[icon]));
  const body = document.createElement("div");
  body.className = "metric-body";
  const labelNode = document.createElement("span");
  labelNode.className = "metric-label";
  labelNode.textContent = label;
  if (tip) labelNode.append(infoTip(tip));
  const valueNode = document.createElement("strong");
  valueNode.className = "metric-value";
  valueNode.textContent = value ?? 0;
  body.append(labelNode, valueNode);
  node.append(iconNode, body);
  return node;
}

const deviceTypeLabels = {
  phone: "Mobile",
  tablet: "Tablet",
  tv: "TV",
  web: "Web",
};

function renderPagination(containerId, page, onPage) {
  const container = byId(containerId);
  container.replaceChildren();
  const total = Number(page.total || 0);
  const limit = Number(page.limit || 10);
  const offset = Number(page.offset || 0);
  if (total <= limit && offset === 0) {
    container.classList.add("hidden");
    return;
  }
  container.classList.remove("hidden");
  const start = total === 0 ? 0 : offset + 1;
  const end = Math.min(offset + limit, total);
  const label = document.createElement("span");
  label.textContent = `${start}-${end} von ${total}`;
  const previous = document.createElement("button");
  previous.type = "button";
  previous.className = "button secondary";
  previous.textContent = "Zurück";
  previous.disabled = offset <= 0;
  previous.addEventListener("click", () => onPage(Math.max(0, offset - limit)));
  const next = document.createElement("button");
  next.type = "button";
  next.className = "button secondary";
  next.textContent = "Weiter";
  next.disabled = offset + limit >= total;
  next.addEventListener("click", () => onPage(offset + limit));
  container.append(label, previous, next);
}

function latestDeviceEntries(devices) {
  const seen = new Set();
  return [...devices].sort((a, b) => Date.parse(b.last_seen) - Date.parse(a.last_seen))
    .map(device => {
      const key = JSON.stringify([device.kind, device.platform || "", device.device_type || ""]);
      const older = seen.has(key);
      seen.add(key);
      return { device, older };
    });
}

function formatDeviceEvent(event) {
  const labels = {
    heartbeat: "Live-Status gemeldet",
    app_open: "App gestartet",
    active_session: "Login erstellt",
  };
  return Object.hasOwn(labels, event) ? labels[event] : event || "—";
}

function liveDeviceEntries(devices) {
  return devices.filter(device => device.kind !== "session" && device.event_name === "heartbeat");
}

// The devices ticked in the list of the open account. The list is redrawn every 15 seconds, so the choice is kept here.
const deviceSelection = { accountId: null, ids: new Set() };

function updateDeviceSelectionUi() {
  const count = deviceSelection.ids.size;
  const button = byId("account-devices-remove-selected");
  button.disabled = count === 0;
  button.textContent = count ? `Ausgewählte entfernen (${count})` : "Ausgewählte entfernen";
  const boxes = [...byId("account-devices-body").querySelectorAll("input[data-install-id]")].filter((box) => !box.closest("tr").classList.contains("hidden"));
  const all = byId("account-devices-select-all");
  all.checked = boxes.length > 0 && boxes.every((box) => box.checked);
  all.indeterminate = !all.checked && boxes.some((box) => box.checked);
}

async function removeDevicesWithConfirmation({ title, message, confirmLabel, button, request, successText }) {
  const confirmed = await confirmDeletion({ title, message, confirmLabel });
  if (!confirmed) return;
  setButtonBusy(button, true, "Wird entfernt…");
  try {
    const result = await request();
    showToast(successText(result));
    deviceSelection.ids.clear();
    await openAccount(state.selectedAccount.account.id);
  } catch (error) {
    showToast(error.message, "error");
  } finally {
    setButtonBusy(button, false);
  }
}

function describeDeviceForDialog(device) {
  return `${deviceTypeLabels[device.device_type] || device.device_type || "Gerät"} ${device.app_version || "ohne Version"} (zuletzt ${formatDate(device.last_seen)})`;
}

function renderDeviceBadges(devices, preserveExpansion = false, web = null) {
  const liveDevices = liveDeviceEntries(devices);
  const accountId = state.selectedAccount?.account?.id ?? null;
  if (deviceSelection.accountId !== accountId) {
    deviceSelection.accountId = accountId;
    deviceSelection.ids.clear();
  }
  // Devices that are gone from the list lose their tick.
  const present = new Set(liveDevices.map((device) => device.install_id));
  for (const id of [...deviceSelection.ids]) if (!present.has(id)) deviceSelection.ids.delete(id);
  byId("account-device-actions").classList.toggle("hidden", liveDevices.length === 0);
  const webLine = byId("account-web-summary");
  webLine.classList.toggle("hidden", !web?.profiles);
  webLine.textContent = web?.profiles
    ? `Web-Player: ${web.profiles.toLocaleString("de-DE")} ${web.profiles === 1 ? "Browser-Profil" : "Browser-Profile"} gemeldet${web.online ? ", eines davon online" : ""}, zuletzt gesehen ${formatDate(web.last_seen)}.`
    : "";
  const container = byId("account-devices");
  const body = byId("account-devices-body");
  body.replaceChildren();
  container.classList.toggle("hidden", liveDevices.length === 0);
  byId("account-devices-empty").classList.toggle("hidden", liveDevices.length !== 0);
  const profileNames = new Map(
    (state.selectedAccount?.snapshot?.profiles || []).map((profile) => [
      profile.id,
      profile.name || profile.id,
    ]),
  );
  const entries = latestDeviceEntries(liveDevices);
  const olderCount = entries.filter(entry => entry.older).length;
  const toggle = byId("account-devices-toggle");
  const expanded = preserveExpansion && toggle.getAttribute("aria-expanded") === "true";
  toggle.classList.toggle("hidden", olderCount === 0);
  toggle.setAttribute("aria-expanded", String(expanded));
  toggle.textContent = expanded ? "Ältere Einträge ausblenden" : `Ältere Einträge anzeigen (${olderCount})`;
  toggle.onclick = () => {
    const expanded = toggle.getAttribute("aria-expanded") !== "true";
    toggle.setAttribute("aria-expanded", String(expanded));
    toggle.textContent = expanded ? "Ältere Einträge ausblenden" : `Ältere Einträge anzeigen (${olderCount})`;
    body.querySelectorAll("[data-older-device]").forEach(row => row.classList.toggle("hidden", !expanded));
    updateDeviceSelectionUi();
  };
  for (const { device, older } of entries) {
    const row = document.createElement("tr");
    if (older) {
      row.dataset.olderDevice = "true";
      row.classList.toggle("hidden", !expanded);
    }
    const status = document.createElement("span");
    status.className = `device-status${device.online ? " online" : ""}${device.kind === "session" ? " session" : ""}`;
    status.textContent =
      device.status_label || (device.online ? "Online" : "Offline");
    const deviceCell = document.createElement("td");
    const deviceType = badgeNode(
      deviceTypeLabels[device.device_type] || device.device_type || "Unbekannt",
      deviceKindTones[device.device_type] || "",
    );
    deviceType.classList.add("device-type-badge");
    const deviceMeta = document.createElement("div");
    deviceMeta.className = "device-meta";
    deviceMeta.append(deviceType);
    if (device.platform) {
      deviceMeta.append(badgeNode(
        device.platform === "android" ? "Android" : device.platform === "web" ? "Web" : device.platform,
        device.platform === "android" ? "ok" : device.platform === "web" ? "orange" : "",
      ));
    }
    if (device.kind === "session") deviceMeta.append(badgeNode("Session", "pink"));
    deviceCell.append(deviceMeta);
    const profileName = device.profile_id
      ? profileNames.get(device.profile_id) || device.profile_id
      : "—";
    const appCell = document.createElement("td");
    const appBadges = document.createElement("div");
    appBadges.className = "device-meta";
    if (device.app_version) {
      const versionBadge = badgeNode(device.app_version);
      versionBadge.classList.add("device-version-badge");
      appBadges.append(versionBadge);
    }
    if (device.app_version_code)
      appBadges.append(badgeNode(`Build ${device.app_version_code}`));
    if (device.distribution) appBadges.append(badgeNode(device.distribution, "violet"));
    if (!appBadges.childNodes.length) appBadges.textContent = "—";
    appCell.append(appBadges);
    const statusCell = document.createElement("td");
    statusCell.append(status);
    const profileCell = document.createElement("td");
    profileCell.append(badgeNode(profileName, device.profile_id ? "pink" : ""));
    const eventCell = document.createElement("td");
    const eventBadge = badgeNode(formatDeviceEvent(device.event_name), "teal");
    eventBadge.classList.add("device-event-badge");
    eventCell.append(eventBadge);
    const selectCell = document.createElement("td");
    selectCell.className = "device-select-cell";
    const box = document.createElement("input");
    box.type = "checkbox";
    box.dataset.installId = device.install_id;
    box.checked = deviceSelection.ids.has(device.install_id);
    box.setAttribute("aria-label", `Gerät auswählen: ${deviceTypeLabels[device.device_type] || device.device_type || "Gerät"} ${device.app_version || ""}`.trim());
    box.addEventListener("change", () => {
      if (box.checked) deviceSelection.ids.add(device.install_id);
      else deviceSelection.ids.delete(device.install_id);
      updateDeviceSelectionUi();
    });
    selectCell.append(box);
    const actionCell = document.createElement("td");
    const remove = document.createElement("button");
    remove.type = "button";
    remove.className = "button secondary device-remove-button";
    remove.textContent = "Entfernen";
    remove.addEventListener("click", () => {
      removeDevicesWithConfirmation({
        title: "Gerät entfernen",
        message: `${describeDeviceForDialog(device)} wird aus der Geräteliste gelöscht, samt seiner Start-Ereignisse. Logins, Profile und Verlauf bleiben. Läuft das Gerät noch, erscheint es beim nächsten Start der App wieder.`,
        confirmLabel: "Gerät entfernen",
        button: remove,
        request: () => api(`/admin-api/accounts/${encodeURIComponent(accountId)}/devices/${encodeURIComponent(device.install_id)}`, { method: "DELETE" }),
        successText: () => "Gerät entfernt.",
      });
    });
    actionCell.append(remove);
    row.append(
      selectCell,
      statusCell,
      deviceCell,
      profileCell,
      appCell,
      eventCell,
      textCell(formatDate(device.last_seen)),
      actionCell,
    );
    body.append(row);
  }
  updateDeviceSelectionUi();
}

byId("account-devices-select-all").addEventListener("change", (event) => {
  byId("account-devices-body").querySelectorAll("input[data-install-id]").forEach((box) => {
    if (box.closest("tr").classList.contains("hidden")) return;
    box.checked = event.target.checked;
    if (box.checked) deviceSelection.ids.add(box.dataset.installId);
    else deviceSelection.ids.delete(box.dataset.installId);
  });
  updateDeviceSelectionUi();
});

byId("account-devices-remove-selected").addEventListener("click", (event) => {
  const ids = [...deviceSelection.ids];
  if (!ids.length) return;
  const accountId = state.selectedAccount.account.id;
  removeDevicesWithConfirmation({
    title: "Ausgewählte Geräte entfernen",
    message: `${ids.length} ${ids.length === 1 ? "Gerät wird" : "Geräte werden"} aus der Geräteliste gelöscht, samt der Start-Ereignisse. Logins, Profile und Verlauf bleiben. Läuft ein Gerät noch, erscheint es beim nächsten Start der App wieder.`,
    confirmLabel: "Entfernen",
    button: event.currentTarget,
    request: () => api(`/admin-api/accounts/${encodeURIComponent(accountId)}/devices/remove`, { method: "POST", body: JSON.stringify({ install_ids: ids }) }),
    successText: (result) => `${result.removed_devices ?? ids.length} ${result.removed_devices === 1 ? "Gerät" : "Geräte"} entfernt.`,
  });
});

byId("account-devices-remove-superseded").addEventListener("click", async (event) => {
  const button = event.currentTarget;
  const accountId = state.selectedAccount.account.id;
  const url = `/admin-api/accounts/${encodeURIComponent(accountId)}/devices/superseded`;
  setButtonBusy(button, true, "Wird geprüft…");
  let preview;
  try {
    preview = await api(url, { method: "POST", body: JSON.stringify({ dry_run: true }) });
  } catch (error) {
    showToast(error.message, "error");
    return;
  } finally {
    setButtonBusy(button, false);
  }
  if (!preview.devices.length) {
    showToast("Keine ersetzten Geräte gefunden.");
    return;
  }
  removeDevicesWithConfirmation({
    title: "Ersetzte Geräte entfernen",
    message:
      `Es wird ${preview.devices.length === 1 ? "1 Gerät" : `${preview.devices.length} Geräte`} entfernt, das sich seit ${preview.days} Tagen nicht gemeldet hat, obwohl ein neueres Gerät derselben Art aktiv ist: ` +
      `${preview.devices.map(describeDeviceForDialog).join("; ")}. Läuft eines davon noch, erscheint es beim nächsten Start der App wieder.`,
    confirmLabel: "Ersetzte entfernen",
    button,
    request: () => api(url, { method: "POST", body: JSON.stringify({}) }),
    successText: (result) => `${result.removed_devices ?? 0} ersetzte Geräte entfernt.`,
  });
});

let presenceRefreshPending = false;
let presenceRefreshFailed = false;
async function refreshVisiblePresence() {
  if (!state.token || document.visibilityState !== "visible" || presenceRefreshPending || state.pendingRequests) return;
  const accountId = !byId("account-view").classList.contains("hidden")
    ? state.selectedAccount?.account.id : null;
  const dashboardVisible = !byId("dashboard-home-view").classList.contains("hidden");
  const accountsVisible = !byId("accounts-view").classList.contains("hidden");
  if (!accountId && !dashboardVisible && !accountsVisible) return;
  presenceRefreshPending = true;
  try {
    if (accountId) {
      const result = await api(`/admin-api/accounts/${encodeURIComponent(accountId)}`);
      if (state.selectedAccount?.account.id === accountId && !byId("account-view").classList.contains("hidden")) {
        renderDeviceBadges(result.account.devices, true, result.account.web);
      }
    } else if (dashboardVisible) {
      const result = await api("/admin-api/overview");
      if (!byId("dashboard-home-view").classList.contains("hidden")) {
        byId("metrics").querySelector('[data-action="online-filter"] .metric-value').textContent = result.online_devices;
      }
    } else if (accountsVisible) {
      await loadAccountsPage();
    }
    presenceRefreshFailed = false;
  } catch (error) {
    byId("account-devices-body").querySelectorAll(".device-status.online").forEach(status => {
      status.classList.remove("online");
      status.textContent = "Status unbekannt";
    });
    const onlineMetric = byId("metrics").querySelector('[data-action="online-filter"] .metric-value');
    if (onlineMetric) onlineMetric.textContent = "—";
    byId("accounts-body").querySelectorAll("tr").forEach(row => {
      if (row.children[2]) row.children[2].textContent = "—";
    });
    if (!presenceRefreshFailed) showToast(`Live-Status konnte nicht aktualisiert werden: ${error.message}`, "warning");
    presenceRefreshFailed = true;
  } finally {
    presenceRefreshPending = false;
  }
}
window.setInterval(refreshVisiblePresence, 15_000);
document.addEventListener("visibilitychange", () => {
  if (document.visibilityState === "visible") void refreshVisiblePresence();
});

function badgeNode(label, tone = "") {
  const badge = document.createElement("span");
  badge.className = `device-badge${tone ? ` tone-${tone}` : ""}`;
  badge.textContent = label;
  return badge;
}

// One colour per kind of device, used for the badges in the device list and the chips in Sync Stats.
const deviceKindTones = { tv: "info", phone: "teal", mobile: "teal", tablet: "violet", web: "orange" };
const deviceKindToneByLabel = { TV: "info", Handy: "teal", Tablet: "violet", Web: "orange", Android: "ok" };

async function openAccount(accountId) {
  const data = await api(
    `/admin-api/accounts/${encodeURIComponent(accountId)}`,
  );
  const sameAccount = state.selectedAccount?.account.id === data.account.id;
  state.selectedAccount = data;
  resetAccountFilters();
  saveNav({ view: "accounts", accountId: data.account.id });
  // Also reachable from the dashboard, so the dashboard has to give way and the navigation shows "Accounts".
  document.querySelectorAll(".nav-item").forEach((item) => {
    item.classList.toggle("active", item.dataset.view === "accounts");
  });
  byId("dashboard-header-actions").classList.add("hidden");
  byId("dashboard-home-view").classList.add("hidden");
  byId("accounts-view").classList.add("hidden");
  byId("global-view").classList.add("hidden");
  byId("audits-view").classList.add("hidden");
  byId("sync-stats-view").classList.add("hidden");
  byId("version-stats-view").classList.add("hidden");
  byId("account-view").classList.remove("hidden");
  byId("page-title").textContent = "Account-Details";

  const heading = byId("account-heading");
  heading.replaceChildren();
  const headingText = document.createElement("div");
  const title = document.createElement("h2");
  title.textContent = data.account.email;
  const id = document.createElement("p");
  id.className = "account-secondary";
  id.textContent = data.account.id;
  headingText.append(title, id);
  heading.append(headingText);

  renderDeviceBadges(data.account.devices || [], false, data.account.web);

  const stats = byId("account-stats");
  stats.replaceChildren(
    metricNode("sessions", "Gültige Logins", data.account.active_sessions),
    metricNode(
      "history",
      "Merkliste",
      (data.snapshot?.profiles ?? []).reduce((sum, profile) => sum + (profile.watchlistCount || 0), 0),
      "Titel auf der Merkliste, über alle Profile des Accounts (aus dem Cloud-Snapshot). Die Weiterschauen-Liste und die Gesehen-Markierungen stehen im Tab „Wiedergabe“.",
    ),
    metricNode(
      "snapshots",
      "Snapshot aktualisiert",
      formatDate(data.snapshot?.updated_at),
    ),
    metricNode("created", "Erstellt", formatDate(data.account.created_at)),
  );
  // The revision belongs to the snapshot card.
  const revisionPill = document.createElement("span");
  revisionPill.id = "snapshot-revision";
  revisionPill.className = "revision-pill";
  stats.children[2].querySelector(".metric-body").append(revisionPill);

  const snapshot = data.snapshot;
  byId("snapshot-revision").textContent = snapshot
    ? `Revision ${snapshot.revision}`
    : "Kein Snapshot";
  byId("payload-json").textContent = snapshot
    ? JSON.stringify(snapshot.payload, null, 2)
    : "Kein Cloud-Snapshot vorhanden.";
  renderSnapshotViewer(snapshot ? snapshot.payload : undefined);
  byId("payload-viewer").classList.remove("hidden");
  byId("payload-edit-form").classList.add("hidden");
  byId("edit-payload-button").classList.toggle("hidden", !snapshot);
  renderProfiles(snapshot?.profiles || []);
  byId("mutation-form").classList.toggle("hidden", !snapshot);
  document.querySelectorAll("[data-needs-snapshot]").forEach((button) => button.classList.toggle("hidden", !snapshot));
  if (snapshot) updateOperationFields();
  // A refresh after an action keeps the tab; opening another account starts on the overview.
  renderOrphanProfiles(snapshot?.orphanProfiles || []);
  selectAccountTab(sameAccount && (snapshot || !accountTabNeedsSnapshot(state.accountTab)) ? state.accountTab : "overview");
  state.accountAudits.offset = 0;
  if (!sameAccount) state.history = { profile: "", limit: 12, continueOffset: 0 };
  await loadAccountAudits(data.account.id);
}

function renderOrphanProfiles(orphans) {
  byId("orphan-profiles").classList.toggle("hidden", !orphans.length);
  if (!orphans.length) return;
  const total = orphans.reduce((sum, orphan) => sum + orphan.items, 0);
  const rows = orphans.reduce((sum, orphan) => sum + (orphan.historyRows || 0), 0);
  const parts = [];
  if (total) parts.push(`${total} ${total === 1 ? "Datenbereich" : "Datenbereiche"} im Cloud-Snapshot (z. B. Weiterschauen, Einstellungen, Zeitstempel)`);
  if (rows) parts.push(`${rows} ${rows === 1 ? "Eintrag" : "Einträge"} in der Server-Tabelle der Wiedergabe`);
  byId("orphan-profiles-text").textContent =
    `Von ${orphans.length} gelöschten ${orphans.length === 1 ? "Profil" : "Profilen"} liegen noch Daten vor: ${parts.join(" und ")}. ` +
    `Entfernen räumt beides auf und blendet diese Einträge aus der Verlaufsansicht aus. Bestehende Profile bleiben unverändert.`;
}

async function cleanupOrphanProfiles() {
  const confirmed = await confirmAction({
    title: "Verwaiste Profildaten entfernen",
    message: "Die Daten gelöschter Profile werden aus dem Snapshot und aus der Server-Tabelle der Wiedergabe entfernt. Bestehende Profile bleiben unverändert.",
    confirmLabel: "Daten entfernen",
    danger: true,
  });
  if (!confirmed) return;
  const accountId = state.selectedAccount.account.id;
  const orphans = state.selectedAccount.snapshot?.orphanProfiles || [];
  try {
    if (orphans.some((orphan) => orphan.items > 0)) {
      await api(`/admin-api/accounts/${encodeURIComponent(accountId)}/snapshot`, {
        method: "PATCH",
        body: JSON.stringify({
          operation: "cleanup_orphan_profiles",
          data: {},
          expectedRevision: state.selectedAccount.snapshot.revision,
        }),
      });
    }
    // Rows that only the table still has (the snapshot operation above already took those of its own orphans).
    if (orphans.some((orphan) => orphan.historyRows > 0)) {
      await api(`/admin-api/accounts/${encodeURIComponent(accountId)}/watch-history/remove-orphans`, { method: "POST", body: "{}" });
    }
    showToast("Verwaiste Profildaten entfernt.");
    await openAccount(accountId);
  } catch (error) {
    showApiError(error, "Der Snapshot wurde inzwischen geändert. Bitte erneut versuchen.");
    if (error.status === 409) await openAccount(accountId);
  }
}

async function deleteProfile(profileId, profileName) {
  const confirmed = await confirmDeletion({
    title: "Profil löschen",
    message: `Das Profil "${profileName}" wird unwiderruflich gelöscht.`,
    confirmLabel: "Profil endgültig löschen",
  });
  if (!confirmed) return;
  try {
    await api(
      `/admin-api/accounts/${encodeURIComponent(state.selectedAccount.account.id)}/snapshot`,
      {
        method: "PATCH",
        body: JSON.stringify({
          operation: "delete_profile",
          profileId,
          data: {},
          expectedRevision: state.selectedAccount.snapshot.revision,
        }),
      },
    );
    showToast(`Profil "${profileName}" gelöscht.`);
    await openAccount(state.selectedAccount.account.id);
  } catch (error) {
    showApiError(error, "Der Snapshot wurde inzwischen geändert. Bitte erneut versuchen.");
    if (error.status === 409)
      await openAccount(state.selectedAccount.account.id);
  }
}

function renderProfiles(profiles) {
  const grid = byId("profiles-grid");
  const select = byId("mutation-profile");
  grid.replaceChildren();
  select.replaceChildren();
  for (const profile of profiles) {
    const row = document.createElement("article");
    row.className = "profile-row";
    const title = document.createElement("strong");
    title.textContent = profile.name;
    const id = document.createElement("div");
    id.className = "account-secondary";
    id.textContent = profile.id;
    const counts = document.createElement("div");
    counts.className = "profile-counts";
    for (const [label, value] of [
      ["Add-ons", profile.addonCount],
      ["Playlists", profile.playlistCount],
      ["Kataloge", profile.catalogCount],
      ["Merkliste", profile.watchlistCount],
    ]) {
      const badge = document.createElement("span");
      badge.className = "count-badge";
      const number = document.createElement("b");
      number.textContent = value;
      badge.append(number, document.createTextNode(` ${label}`));
      counts.append(badge);
    }
    const deleteButton = document.createElement("button");
    deleteButton.type = "button";
    deleteButton.className = "text-button";
    deleteButton.textContent = "Profil löschen";
    if (profiles.length <= 1) {
      deleteButton.disabled = true;
      deleteButton.title = "Das letzte Profil kann nicht gelöscht werden.";
    } else {
      deleteButton.addEventListener("click", () =>
        deleteProfile(profile.id, profile.name),
      );
    }
    row.append(title, id, counts, deleteButton);
    grid.append(row);

    const option = document.createElement("option");
    option.value = profile.id;
    option.textContent = profile.name;
    select.append(option);
  }
}

const operationFields = [
  "upsert_addon",
  "delete_addon",
  "upsert_playlist",
  "delete_playlist",
  "change_streamnet_host",
];

const operationWarnings = {
  upsert_addon:
    "URL einfügen reicht. Das Manifest wird geladen und das Add-on accountweit für alle Profile gespeichert.",
  delete_addon:
    "Das Add-on wird aus allen Profilen entfernt, in denen es installiert ist.",
  upsert_playlist:
    "Diese Änderung gilt nur für das gewählte Profil und erzeugt sofort eine neue Cloud-Revision.",
  delete_playlist: "Die Playlist wird nur aus dem gewählten Profil entfernt.",
  change_streamnet_host:
    "Gilt nur für diesen Account und erzeugt sofort eine neue Cloud-Revision. Ohne Profilauswahl werden alle Profile mit StreamNet TV umgestellt.",
  clear_streamnet_host_override:
    "Entfernt nur das Feld streamNetHostOverride (Zugangsdaten und Optionen bleiben). Die App setzt StreamNet TV danach beim nächsten Laden auf ihren eingebauten Server zurück. Gilt nur für diesen Account; ohne Profilauswahl für alle Profile.",
};

function populateAddonSelect() {
  const select = byId("delete-addon-select");
  select.replaceChildren();
  const addons = state.selectedAccount?.snapshot?.addons || [];
  if (!addons.length) {
    const option = document.createElement("option");
    option.value = "";
    option.textContent = "Keine Add-ons vorhanden";
    select.append(option);
    select.disabled = true;
    return;
  }
  select.disabled = false;
  for (const addon of addons) {
    const option = document.createElement("option");
    option.value = addon.id;
    option.textContent = addon.name;
    select.append(option);
  }
}

function populatePlaylistSelect() {
  const select = byId("delete-playlist-select");
  select.replaceChildren();
  const profileId = byId("mutation-profile").value;
  const profile = state.selectedAccount?.snapshot?.profiles?.find(
    (candidate) => candidate.id === profileId,
  );
  const playlists = profile?.playlists || [];
  if (!playlists.length) {
    const option = document.createElement("option");
    option.value = "";
    option.textContent = "Keine Playlists vorhanden";
    select.append(option);
    select.disabled = true;
    return;
  }
  select.disabled = false;
  for (const playlist of playlists) {
    const option = document.createElement("option");
    option.value = playlist.id;
    option.textContent = playlist.enabled
      ? playlist.name
      : `${playlist.name} (deaktiviert)`;
    select.append(option);
  }
}

const accountOperationOptions = [...byId("mutation-operation").options].map(option => option.cloneNode(true));

// Account page tabs: playlists and add-ons share one action form, the others each have a panel of their own.
const accountTabPanels = { overview: "overview", devices: "devices", playlists: "config", addons: "config", history: "history", settings: "settings", snapshot: "snapshot", audit: "audit", danger: "danger" };
const accountTabNeedsSnapshot = (tab) => ["playlists", "addons", "settings", "snapshot"].includes(tab);

function selectAccountTab(tab) {
  state.accountTab = tab;
  saveNav({ accountTab: tab });
  document.querySelectorAll("[data-acc-tab]").forEach((button) => {
    button.setAttribute("aria-pressed", String(button.dataset.accTab === tab));
  });
  document.querySelectorAll("[data-acc-panel]").forEach((panel) => {
    panel.classList.toggle("hidden", panel.dataset.accPanel !== accountTabPanels[tab]);
  });
  if (tab === "playlists" || tab === "addons") {
    selectAccountCategory(tab);
    // The action form opens from a card button, not by itself.
    byId("mutation-form").classList.add("hidden");
    renderAccountInventory(tab);
  }
  if (tab === "settings") renderAccountSettings();
  if (tab === "history") renderHistoryTab().catch((error) => showToast(error.message, "error"));
}

// Remote app settings: one control per setting, saved straight away as a per-profile field change.
function settingOptionIndex(definition, value) {
  const index = (definition.options || []).findIndex((option) => option.value === value);
  return index >= 0 ? index : (definition.options || []).findIndex((option) => option.value === definition.default);
}

function settingValueLabel(definition, value) {
  if (definition.type === "boolean") return value ? "An" : "Aus";
  return definition.options?.[settingOptionIndex(definition, value)]?.label ?? String(value);
}

// Mirrors the app's isEnabledVodStreamingAddon: the IPTV-only options only change with a streaming add-on.
function profileHasVodAddon(payload, profileId) {
  const list = Array.isArray(payload?.addonsByProfile?.[profileId])
    ? payload.addonsByProfile[profileId]
    : Array.isArray(payload?.addons) ? payload.addons : [];
  return list.some((addon) => {
    if (!addon || addon.isInstalled === false || addon.isEnabled === false) return false;
    if (addon.type === "SUBTITLE" || addon.type === "METADATA") return false;
    const resources = Array.isArray(addon.manifest?.resources) ? addon.manifest.resources : [];
    return resources.some((resource) => {
      const name = String(resource?.name ?? "").toLowerCase();
      if (name !== "stream" && name !== "streams") return false;
      const types = Array.isArray(resource.types) ? resource.types : [];
      return !types.length || types.some((type) => ["movie", "series", "anime"].includes(String(type).toLowerCase()));
    });
  });
}

async function saveProfileSetting(definition, value, control, row) {
  const snapshot = state.selectedAccount.snapshot;
  const accountWide = definition.scope === "account";
  const profileId = state.settingsProfileId;
  const accountId = state.selectedAccount.account.id;
  const rootKey = definition.root || "profileSettingsById";
  const settings = accountWide ? snapshot.payload : ((snapshot.payload[rootKey] ??= {})[profileId] ??= {});
  const previous = Object.hasOwn(settings, definition.field) ? settings[definition.field] : definition.default;
  control.disabled = true;
  try {
    const result = await api(`/admin-api/accounts/${encodeURIComponent(accountId)}/snapshot`, {
      method: "PATCH",
      body: JSON.stringify(
        accountWide
          ? { operation: "set_account_setting", field: definition.field, data: value, expectedRevision: snapshot.revision }
          : {
            operation: "set_profile_field",
            profileId,
            rootKey,
            field: definition.field,
            data: value,
            expectedRevision: snapshot.revision,
          },
      ),
    });
    snapshot.revision = result.revision;
    settings[definition.field] = value;
    byId("snapshot-revision").textContent = `Revision ${result.revision}`;
    row.classList.remove("is-default");
    row.classList.add("is-saved");
    setTimeout(() => row.classList.remove("is-saved"), 1500);
    showToast(`${definition.label}: ${settingValueLabel(definition, value)}`);
  } catch (error) {
    // Put the control back to what is stored.
    if (definition.type === "boolean") control.checked = Boolean(previous);
    else control.value = String(settingOptionIndex(definition, previous));
    showApiError(error, "Der Snapshot wurde inzwischen geändert. Die Ansicht wird neu geladen.");
    if (error.status === 409) await openAccount(accountId);
  } finally {
    control.disabled = false;
  }
}

// `onChange` and `onReset` let a page other than an account's own settings reuse the cards: the central
// defaults edit a draft instead of saving each change straight into one snapshot. `isLocked` returns a reason
// when a setting cannot be changed (shown instead of the hint, the switch stays on like in the app).
function settingsCard(group, values, { onChange = saveProfileSetting, onReset = null, isLocked = () => null } = {}) {
  const card = rcElement("div", null, "rc-inv-card settings-group");
  card.append(rcElement("strong", group.title, "settings-group-title"));
  for (const base of group.settings) {
    const definition = { ...base, scope: group.scope || "profile", root: group.root || "profileSettingsById" };
    const lockedReason = isLocked(definition);
    const stored = Object.hasOwn(values, definition.field);
    const current = lockedReason ? true : stored ? values[definition.field] : definition.default;
    const row = rcElement("div", null, `setting-row${stored ? "" : " is-default"}${lockedReason ? " is-locked" : ""}`);
    const text = rcElement("div", null, "setting-text");
    const label = rcElement("strong", definition.label);
    label.append(rcElement("span", "Default", "default-badge setting-default-tag"));
    if (onReset) label.append(rcElement("span", "Gesetzt", "changed-badge setting-set-tag"));
    text.append(label);
    const hint = lockedReason || (onReset && definition.needsVodAddon
      ? `${definition.hint} Wird nur bei Profilen mit aktivem Streaming-Add-on ausgeschaltet; ohne Add-on bleibt es an.`
      : definition.hint);
    if (hint) text.append(rcElement("small", hint));
    let control;
    if (definition.type === "boolean") {
      control = document.createElement("input");
      control.type = "checkbox";
      control.className = "rc-switch";
      control.checked = Boolean(current);
      control.setAttribute("aria-label", definition.label);
      control.addEventListener("change", () => onChange(definition, control.checked, control, row));
    } else {
      control = document.createElement("select");
      control.className = "setting-select";
      control.setAttribute("aria-label", definition.label);
      definition.options.forEach((option, index) => {
        const element = document.createElement("option");
        element.value = String(index);
        element.textContent = option.label;
        control.append(element);
      });
      control.value = String(settingOptionIndex(definition, current));
      control.addEventListener("change", () =>
        onChange(definition, definition.options[Number(control.value)].value, control, row));
    }
    row.append(text);
    if (onReset) {
      const reset = rcElement("button", "Zurücksetzen", "text-button setting-reset");
      reset.type = "button";
      reset.addEventListener("click", () => onReset(definition));
      row.append(reset);
    }
    row.append(control);
    if (lockedReason) control.disabled = true;
    if (control.tagName === "SELECT") enhanceSelect(control);
    card.append(row);
  }
  return card;
}

function renderAccountSettings() {
  const data = state.selectedAccount;
  const snapshot = data?.snapshot;
  const groupsBox = byId("account-settings-groups");
  byId("account-settings-profiles").replaceChildren();
  if (!snapshot) {
    groupsBox.replaceChildren();
    return;
  }
  if (!data.settingsCatalog?.length) {
    groupsBox.replaceChildren(rcElement("p", "Die Einstellungsliste fehlt in der Server-Antwort. Das Backend ist vermutlich älter als diese Oberfläche und muss aktualisiert werden.", "rc-hint"));
    return;
  }
  const profiles = snapshot.profiles || [];
  if (!profiles.some((profile) => profile.id === state.settingsProfileId)) state.settingsProfileId = profiles[0]?.id ?? null;
  const sectionHead = (title, hint) => {
    const head = rcElement("div", null, "settings-section-head");
    head.append(rcElement("h3", title, "rc-heading"));
    if (hint) head.append(rcElement("p", hint, "rc-hint"));
    return head;
  };
  const nodes = [];
  const accountGroups = data.settingsCatalog.filter((group) => group.scope === "account");
  if (accountGroups.length) {
    nodes.push(sectionHead("Für den ganzen Account", "Netzwerk- und Gerätewerte, die nicht zu einem einzelnen Profil gehören. Sie gelten für den ganzen Account und alle Geräte."));
    nodes.push(...accountGroups.map((group) => settingsCard(group, snapshot.payload || {})));
  }
  const profileGroups = data.settingsCatalog.filter((group) => group.scope !== "account");
  const head = sectionHead("Pro Profil", profiles.length > 1 ? "Profil wählen:" : "");
  if (profiles.length > 1) {
    const switcher = rcElement("div", null, "rc-tab-switch");
    for (const profile of profiles) {
      const button = rcElement("button", profile.name, "button secondary");
      button.type = "button";
      button.setAttribute("aria-pressed", String(profile.id === state.settingsProfileId));
      button.addEventListener("click", () => {
        state.settingsProfileId = profile.id;
        renderAccountSettings();
      });
      switcher.append(button);
    }
    head.append(switcher);
  }
  nodes.push(head);
  if (!state.settingsProfileId) {
    nodes.push(rcElement("p", "Dieser Account hat kein Profil in der Cloud.", "rc-hint"));
  } else {
    const values = snapshot.payload?.profileSettingsById?.[state.settingsProfileId] || {};
    const iptvValues = snapshot.payload?.iptvByProfile?.[state.settingsProfileId] || {};
    const hasVodAddon = profileHasVodAddon(snapshot.payload, state.settingsProfileId);
    const options = {
      isLocked: (definition) => definition.needsVodAddon && !hasVodAddon
        ? "Installiere oder aktiviere ein Streaming-Add-on, um diese Einstellung zu ändern."
        : null,
    };
    nodes.push(...profileGroups.map((group) =>
      settingsCard(group, group.root === "iptvByProfile" ? iptvValues : values, options)));
  }
  groupsBox.replaceChildren(...nodes);
}

function formatClock(seconds) {
  const total = Math.max(0, Math.round(Number(seconds) || 0));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const pad = (value) => String(value).padStart(2, "0");
  return h ? `${h}:${pad(m)}:${pad(s)}` : `${m}:${pad(s)}`;
}

// Android stores a full image URL, the web and the database a bare TMDB path; show both as a small poster.
function tmdbPosterUrl(value) {
  if (typeof value !== "string") return null;
  const match = /^(?:https:\/\/image\.tmdb\.org\/t\/p\/(?:w\d+|original))?(\/[\w.-]+)$/.exec(value.trim());
  return match ? `https://image.tmdb.org/t/p/w154${match[1]}` : null;
}

function historyRow({ title, subtitle, posterPath, percent, position, duration, updatedAt, chips = [] }) {
  const row = rcElement("div", null, "history-row");
  const poster = document.createElement("img");
  poster.className = "history-poster";
  poster.alt = "";
  poster.loading = "lazy";
  const posterUrl = tmdbPosterUrl(posterPath);
  if (posterUrl) {
    poster.src = posterUrl;
    poster.addEventListener("error", () => poster.classList.add("is-empty"), { once: true });
  } else poster.classList.add("is-empty");
  const body = rcElement("div", null, "history-body");
  const head = rcElement("div", null, "history-head");
  head.append(rcElement("strong", title || "Unbekannter Titel"));
  for (const chip of chips) head.append(accountChip(chip, chip === "Film" || chip === "Serie" ? "is-accent" : ""));
  body.append(head);
  if (subtitle) body.append(rcElement("small", subtitle));
  const clamped = Math.max(0, Math.min(100, Math.round(percent ?? 0)));
  const bar = document.createElement("progress");
  bar.max = 100;
  bar.value = clamped;
  bar.setAttribute("aria-label", `${clamped} Prozent gesehen`);
  const times = [`${clamped} %`];
  if (position && duration) times.push(`${formatClock(position)} von ${formatClock(duration)}`);
  else if (duration) times.push(`Dauer ${formatClock(duration)}`);
  body.append(bar, rcElement("small", `${times.join(" · ")} · zuletzt ${formatDate(updatedAt)}`));
  row.append(poster, body);
  return row;
}

function episodeLabel(season, episode) {
  if (season === null || season === undefined || episode === null || episode === undefined) return "";
  return `S${String(season).padStart(2, "0")}E${String(episode).padStart(2, "0")}`;
}

// A finished title: poster, title and when it was last marked watched. No progress bar.
function watchedRow({ title, subtitle, posterPath, changedAt, chips = [] }) {
  const row = rcElement("div", null, "history-row");
  const poster = document.createElement("img");
  poster.className = "history-poster";
  poster.alt = "";
  poster.loading = "lazy";
  const posterUrl = tmdbPosterUrl(posterPath);
  if (posterUrl) {
    poster.src = posterUrl;
    poster.addEventListener("error", () => poster.classList.add("is-empty"), { once: true });
  } else poster.classList.add("is-empty");
  const body = rcElement("div", null, "history-body");
  const head = rcElement("div", null, "history-head");
  head.append(rcElement("strong", title));
  for (const chip of chips) head.append(accountChip(chip, chip === "Film" || chip === "Serie" ? "is-accent" : ""));
  body.append(head);
  if (subtitle) body.append(rcElement("small", subtitle));
  if (changedAt) body.append(rcElement("small", `zuletzt gesehen ${formatDate(changedAt)}`));
  row.append(poster, body);
  return row;
}

// The rows of the server table watch_history as Continue Watching entries (progress there is 0..1, in the snapshot 0..100).
async function loadServerContinueWatching(accountId, history) {
  const cached = history.server;
  if (cached && cached.accountId === accountId && cached.profile === history.profile && Date.now() - cached.at < 20_000) return cached.items;
  let items = [];
  try {
    const query = new URLSearchParams({ limit: "100" });
    if (history.profile) query.set("profile_id", history.profile);
    const result = await api(`/admin-api/accounts/${encodeURIComponent(accountId)}/watch-history?${query}`);
    items = (result.items || []).map((row) => {
      const progress = Number(row.progress);
      return {
        mediaType: String(row.media_type || "movie").toUpperCase(),
        id: row.tmdb_id,
        season: row.season,
        episode: row.episode,
        title: row.title,
        episodeTitle: row.episode_title,
        posterPath: row.poster_path,
        progress: Number.isFinite(progress) ? Math.round(progress <= 1 ? progress * 100 : progress) : null,
        resumePositionSeconds: row.position_seconds,
        durationSeconds: row.duration_seconds,
        updatedAtMs: Date.parse(row.updated_at) || 0,
        profile: String(row.profile_id ?? ""),
      };
    });
  } catch {
    // The snapshot list below is still useful without the table.
  }
  history.server = { accountId, profile: history.profile, at: Date.now(), items };
  return items;
}
async function renderHistoryTab() {
  const data = state.selectedAccount;
  if (!data) return;
  const accountId = data.account.id;
  const profiles = data.snapshot?.profiles || [];
  const names = new Map(profiles.map((profile) => [profile.id, profile.name]));
  const history = state.history;
  const reload = () => renderHistoryTab().catch((error) => showToast(error.message, "error"));
  const switcher = byId("history-profiles");
  switcher.replaceChildren();
  if (profiles.length > 1) {
    for (const [id, name] of [["", "Alle Profile"], ...profiles.map((profile) => [profile.id, profile.name])]) {
      const button = rcElement("button", name, "button secondary");
      button.type = "button";
      button.setAttribute("aria-pressed", String(history.profile === id));
      button.addEventListener("click", () => {
        history.profile = id;
        history.continueOffset = 0;
        reload();
      });
      switcher.append(button);
    }
  } else {
    history.profile = "";
  }
  const showProfile = !history.profile && profiles.length > 1;
  // Data of a deleted profile has no name any more; say so instead of showing a raw id.
  const profileChip = (id) => (names.has(id) ? names.get(id) : "Gelöschtes Profil");

  // Weiterschauen: what the app shows on its home screen comes from two places, the cloud snapshot and the server table
  // watch_history. Both are merged here per profile, paged in the browser.
  const byProfile = data.snapshot?.payload?.localContinueWatchingByProfile || {};
  const dismissedByProfile = data.snapshot?.payload?.dismissedContinueWatchingByProfile || {};
  const serverItems = await loadServerContinueWatching(accountId, history);
  const continueProfiles = new Set([...Object.keys(byProfile), ...serverItems.map((item) => item.profile)]);
  const entries = [...continueProfiles]
    .filter((id) => !history.profile || id === history.profile)
    .flatMap((id) => {
      const own = Array.isArray(byProfile[id]) ? byProfile[id] : [];
      const fromServer = serverItems.filter((item) => item.profile === id);
      return visibleContinueWatching([...own, ...fromServer], dismissedByProfile[id]).map((item) => ({ item, id }));
    })
    .sort((a, b) => Number(b.item.updatedAtMs || 0) - Number(a.item.updatedAtMs || 0));
  const pageSize = history.limit;
  if (history.continueOffset >= entries.length) history.continueOffset = 0;
  const pageEntries = entries.slice(history.continueOffset, history.continueOffset + pageSize);
  byId("history-continue-count").textContent = `${entries.length} ${entries.length === 1 ? "Eintrag" : "Einträge"}`;
  const orphanEntries = entries.filter(({ id }) => !names.has(id)).length;
  const note = byId("history-continue-note");
  note.classList.toggle("hidden", !orphanEntries);
  note.textContent = orphanEntries
    ? `${orphanEntries} ${orphanEntries === 1 ? "Eintrag stammt" : "Einträge stammen"} von gelöschten Profilen. Unter „Danger Zone“ lassen sich solche Reste entfernen.`
    : "";
  byId("history-continue").replaceChildren(
    ...(pageEntries.length
      ? pageEntries.map(({ item, id }) => historyRow({
        title: item.title,
        subtitle: [episodeLabel(item.season, item.episode), item.episodeTitle].filter(Boolean).join(" · "),
        posterPath: item.posterPath,
        percent: item.progress,
        position: item.resumePositionSeconds,
        duration: item.durationSeconds,
        updatedAt: item.updatedAtMs,
        chips: [
          String(item.mediaType).toUpperCase() === "TV" ? "Serie" : "Film",
          item.isUpNext ? "Als Nächstes" : null,
          showProfile || !names.has(id) ? profileChip(id) : null,
        ].filter(Boolean),
      }))
      : [rcElement("p", data.snapshot ? "Nichts zum Weiterschauen in der Cloud." : "Kein Cloud-Snapshot vorhanden.", "rc-hint")]),
  );
  renderPagination("history-continue-pagination", { total: entries.length, limit: pageSize, offset: history.continueOffset }, (offset) => {
    history.continueOffset = offset;
    reload();
  });

  // Gesehen: the app stores finished titles as plain id marks in the cloud snapshot (no title, no
  // date), so this can only show counts per profile.
  const watchedMovies = data.snapshot?.payload?.localWatchedMoviesByProfile || {};
  const watchedEpisodes = data.snapshot?.payload?.localWatchedEpisodesByProfile || {};
  const countMarks = (lists, id, pattern) => {
    const items = lists[id];
    return Array.isArray(items) ? items.filter((value) => pattern.test(String(value))).length : 0;
  };
  const watchedIds = [...new Set([...Object.keys(watchedMovies), ...Object.keys(watchedEpisodes)])]
    .filter((id) => !history.profile || id === history.profile);
  const watchedRows = watchedIds
    .map((id) => ({
      id,
      movies: countMarks(watchedMovies, id, /^[1-9]\d*$/),
      episodes: countMarks(watchedEpisodes, id, /^show_tmdb:[1-9]\d*:\d+:\d+$/),
    }))
    .filter((row) => row.movies || row.episodes);
  const watchedTotal = watchedRows.reduce((sum, row) => sum + row.movies + row.episodes, 0);
  byId("history-watched-count").textContent = `${watchedTotal} ${watchedTotal === 1 ? "Markierung" : "Markierungen"}`;
  byId("history-watched").replaceChildren(
    ...(watchedRows.length
      ? watchedRows.map((row) => {
        const line = rcElement("div", null, "history-row");
        const body = rcElement("div", null, "history-body");
        body.append(
          rcElement("strong", profileChip(row.id)),
          rcElement("small", `${row.movies} ${row.movies === 1 ? "Film" : "Filme"} · ${row.episodes} ${row.episodes === 1 ? "Folge" : "Folgen"}`),
        );
        line.append(body);
        return line;
      })
      : [rcElement("p", data.snapshot ? "Noch nichts als gesehen markiert." : "Kein Cloud-Snapshot vorhanden.", "rc-hint")]),
  );

  // Zuletzt gesehen: newest finished titles; titles and posters need the backend's TMDB key.
  const recentBox = byId("history-recent");
  if (!data.snapshot || !watchedTotal) {
    recentBox.replaceChildren();
    return;
  }
  recentBox.replaceChildren(rcElement("p", "Titel werden geladen …", "rc-hint"));
  const query = new URLSearchParams({ limit: "12" });
  if (history.profile) query.set("profile_id", history.profile);
  let recent;
  try {
    recent = await api(`/admin-api/accounts/${encodeURIComponent(accountId)}/recently-watched?${query}`);
  } catch (error) {
    recentBox.replaceChildren(rcElement("p", `Zuletzt gesehen konnte nicht geladen werden: ${error.message}`, "rc-hint"));
    return;
  }
  // The tab or account may have changed while the request was running.
  if (state.selectedAccount?.account.id !== accountId) return;
  const section = (heading, rows) => {
    const wrap = rcElement("div", null, "history-recent-block");
    wrap.append(rcElement("h4", heading));
    const list = rcElement("div", null, "history-list");
    list.append(...rows);
    wrap.append(list);
    return wrap;
  };
  const profileLabel = (id) => (showProfile || !names.has(id) ? [profileChip(id)] : []);
  const movieRows = recent.movies.map((item) => watchedRow({
    title: item.title || `TMDB-ID ${item.tmdb_id}`,
    subtitle: item.release_date ? `Erschienen ${new Date(item.release_date).toLocaleDateString("de-DE")}` : "",
    posterPath: item.poster_path,
    changedAt: item.changed_at,
    chips: ["Film", ...profileLabel(item.profile_id)],
  }));
  const seriesRows = recent.series.map((item) => watchedRow({
    title: item.title || `TMDB-ID ${item.tmdb_id}`,
    subtitle: `Zuletzt ${episodeLabel(item.season, item.episode)} · ${item.episodes} ${item.episodes === 1 ? "Folge" : "Folgen"} gesehen`,
    posterPath: item.poster_path,
    changedAt: item.changed_at,
    chips: ["Serie", ...profileLabel(item.profile_id)],
  }));
  recentBox.replaceChildren(
    ...(recent.tmdb_available
      ? []
      : [rcElement("p", "Titel und Poster fehlen: Im Backend ist kein TMDB_API_KEY gesetzt (siehe .env.example).", "history-note")]),
    ...(movieRows.length ? [section("Zuletzt gesehene Filme", movieRows)] : []),
    ...(seriesRows.length ? [section("Zuletzt gesehene Serien", seriesRows)] : []),
  );
}

function accountChip(text, className = "") {
  return rcElement("span", text, `count-badge ${className}`.trim());
}

function accountCardButton(label, operation, options = {}, danger = false) {
  const button = document.createElement("button");
  button.type = "button";
  button.className = `button ${danger ? "danger" : "secondary"}`;
  button.textContent = label;
  button.addEventListener("click", () => accRunAction(operation, options));
  return button;
}

// Cards for what this account has installed; the action form below opens from their buttons.
function renderAccountInventory(tab) {
  const snapshot = state.selectedAccount?.snapshot;
  const box = byId("account-inventory");
  const addBox = byId("account-inventory-add");
  if (!snapshot) {
    box.replaceChildren();
    addBox.replaceChildren();
    return;
  }
  const profiles = snapshot.profiles || [];
  const cards = [];
  if (tab === "playlists") {
    byId("editor-title").textContent = "Playlists dieses Accounts";
    byId("account-config-intro").textContent = "Pro Profil gespeichert. Aktionen gelten nur für dieses Konto.";
    for (const profile of profiles) {
      for (const playlist of profile.playlists || []) {
        const card = rcElement("div", null, "rc-inv-card");
        const head = rcElement("div", null, "rc-inv-head");
        head.append(rcElement("strong", playlist.name), rcElement("small", playlist.id));
        const chips = rcElement("div", null, "profile-counts");
        chips.append(
          accountChip(playlist.enabled ? "Aktiv" : "Deaktiviert", playlist.enabled ? "is-ok" : "is-danger"),
          accountChip(`Profil: ${profile.name}`, "is-info"),
        );
        if (playlist.id === "streamnet_tv") chips.append(accountChip("Default", "is-accent"));
        if (playlist.hostOverride) chips.append(accountChip(`Host überschrieben: ${playlist.hostOverride}`, "is-warn"));
        const imports = [["Live-TV", playlist.importLiveTv], ["Filme", playlist.importVod], ["Serien", playlist.importSeries]]
          .filter(([, on]) => on).map(([label]) => label);
        const info = [playlist.host ? `Server: ${playlist.host}` : null, imports.length ? `Import: ${imports.join(", ")}` : "Kein Import aktiv"].filter(Boolean).join(" · ");
        const actions = rcElement("div", null, "rc-inv-actions");
        const options = { profileId: profile.id, targetId: playlist.id };
        if (playlist.id === "streamnet_tv") {
          actions.append(accountCardButton("Host ändern", "change_streamnet_host", options));
          if (playlist.hostOverride) actions.append(accountCardButton("Host zurücksetzen", "clear_streamnet_host_override", options));
        }
        actions.append(accountCardButton("Entfernen", "delete_playlist", options, true));
        card.append(head, chips, rcElement("span", info, "rc-source-info"), actions);
        cards.push(card);
      }
    }
    if (!cards.length) cards.push(rcElement("p", "Dieser Account hat noch keine Playlists in der Cloud.", "rc-hint"));
    const add = accountCardButton("Playlist hinzufügen", "upsert_playlist", { profileId: profiles[0]?.id });
    add.className = "button primary";
    addBox.replaceChildren(rcElement("p", "Eine neue M3U-/Xtream-Playlist für ein Profil dieses Accounts anlegen.", "rc-hint"), add);
  } else {
    byId("editor-title").textContent = "Add-ons dieses Accounts";
    byId("account-config-intro").textContent = "Add-ons gelten für alle Profile des Accounts.";
    for (const addon of snapshot.addons || []) {
      const card = rcElement("div", null, "rc-inv-card");
      const head = rcElement("div", null, "rc-inv-head");
      head.append(rcElement("strong", addon.name), rcElement("small", addon.id));
      const chips = rcElement("div", null, "profile-counts");
      chips.append(accountChip(addon.isEnabled ? "Aktiv" : "Deaktiviert", addon.isEnabled ? "is-ok" : "is-danger"));
      if (addon.version) chips.append(accountChip(`Version ${addon.version}`, "is-violet"));
      chips.append(accountChip(`In ${addon.profileCount} von ${profiles.length} Profilen`, "is-info"));
      if (addon.id === "opensubtitles") chips.append(accountChip("Default", "is-accent"));
      const actions = rcElement("div", null, "rc-inv-actions");
      actions.append(accountCardButton("Aktualisieren", "upsert_addon"), accountCardButton("Entfernen", "delete_addon", { targetId: addon.id }, true));
      card.append(head, chips, rcElement("span", addon.host ? `Quelle: ${addon.host}` : "", "rc-source-info"), actions);
      cards.push(card);
    }
    if (!cards.length) cards.push(rcElement("p", "Dieser Account hat noch keine Add-ons in der Cloud.", "rc-hint"));
    const add = accountCardButton("Add-on hinzufügen", "upsert_addon");
    add.className = "button primary";
    addBox.replaceChildren(rcElement("p", "Ein Stremio-Add-on per Manifest-Link für alle Profile dieses Accounts installieren.", "rc-hint"), add);
  }
  box.replaceChildren(...cards);
}

function accRunAction(operation, { profileId, targetId } = {}) {
  const fire = (element) => element.dispatchEvent(new Event("change", { bubbles: true }));
  byId("mutation-form").classList.remove("hidden");
  const profile = byId("mutation-profile");
  if (profileId) { profile.value = profileId; fire(profile); }
  const select = byId("mutation-operation");
  select.value = operation;
  fire(select);
  // Host operations offer "all profiles"; the card's profile wins.
  if (profileId) { profile.value = profileId; fire(profile); }
  if (targetId && (operation === "delete_addon" || operation === "delete_playlist")) {
    const target = byId(operation === "delete_addon" ? "delete-addon-select" : "delete-playlist-select");
    target.value = targetId;
    fire(target);
  }
  byId("mutation-form").scrollIntoView({ behavior: "smooth", block: "start" });
}

byId("mutation-form-close").addEventListener("click", () => byId("mutation-form").classList.add("hidden"));

function selectAccountCategory(category) {
  const select = byId("mutation-operation");
  const previous = select.value;
  const options = accountOperationOptions.filter(option => globalOperationCategory(option.value) === category);
  select.replaceChildren(...options.map(option => option.cloneNode(true)));
  if (options.some(option => option.value === previous)) select.value = previous;
  select.dispatchEvent(new Event("change", { bubbles: true }));
  setMessage(byId("mutation-message"), "");
}

// Shows a select as a group of clickable cards. The hidden select stays the source of
// truth for all existing logic; the cards mirror and drive it.
function mirrorSelectAsCards(select, container, { destructive = false } = {}) {
  const render = () => {
    const focusedValue = container.contains(document.activeElement) ? document.activeElement.dataset.value : null;
    const cards = [...select.options].map(option => {
      const checked = option.value === select.value;
      const card = document.createElement("button");
      card.type = "button";
      card.className = "rc-action-card";
      card.setAttribute("role", "radio");
      card.setAttribute("aria-checked", String(checked));
      card.tabIndex = checked ? 0 : -1;
      card.dataset.value = option.value;
      card.classList.toggle("is-destructive", destructive && /^(delete|clear|remove)_/.test(option.value));
      card.disabled = select.disabled;
      card.textContent = option.textContent.replace(/\s+/g, " ").trim();
      card.addEventListener("click", () => {
        if (select.value === option.value) return;
        select.value = option.value;
        select.dispatchEvent(new Event("change", { bubbles: true }));
      });
      card.addEventListener("keydown", (event) => {
        const step = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[event.key];
        if (!step) return;
        event.preventDefault();
        const siblings = [...container.children];
        siblings[(siblings.indexOf(card) + step + siblings.length) % siblings.length].click();
      });
      return card;
    });
    container.replaceChildren(...cards);
    if (focusedValue !== null) container.querySelector(`[data-value="${CSS.escape(focusedValue)}"]`)?.focus();
  };
  let scheduled = false;
  const schedule = () => {
    if (scheduled) return;
    scheduled = true;
    queueMicrotask(() => {
      scheduled = false;
      render();
    });
  };
  select.addEventListener("change", schedule);
  select.addEventListener("sync-cards", schedule);
  new MutationObserver(schedule).observe(select, { childList: true });
  render();
}
mirrorSelectAsCards(byId("mutation-operation"), byId("mutation-operation-cards"), { destructive: true });
mirrorSelectAsCards(byId("mutation-profile"), byId("mutation-profile-cards"));
mirrorSelectAsCards(byId("delete-addon-select"), byId("delete-addon-cards"));
mirrorSelectAsCards(byId("delete-playlist-select"), byId("delete-playlist-cards"));
mirrorSelectAsCards(byId("global-operation"), byId("global-operation-cards"), { destructive: true });
mirrorSelectAsCards(byId("rc-group-filter"), byId("rc-group-cards"));

function updateOperationFields() {
  const operation = byId("mutation-operation").value;
  const category = globalOperationCategory(operation);
  byId("account-settings-title").textContent = category === "addons" ? "Add-on-Einstellungen" : "Playlist-Einstellungen";
  byId("account-category-description").textContent = category === "addons"
    ? "Add-ons accountweit für alle Profile verwalten."
    : "Playlists und Server für diesen Account verwalten.";
  byId("account-action-summary").textContent = byId("mutation-operation").selectedOptions[0].textContent.trim();
  byId("account-action-summary").classList.toggle("is-destructive", /^(delete|clear)_/.test(operation));
  byId("account-no-settings").classList.toggle("hidden", operation !== "clear_streamnet_host_override");
  const isProfileScoped =
    operation === "upsert_playlist" || operation === "delete_playlist";
  const isHostChange =
    operation === "change_streamnet_host" ||
    operation === "clear_streamnet_host_override";
  byId("account-profile-card").classList.toggle(
    "hidden",
    !isProfileScoped && !isHostChange,
  );
  // Without the profile step the remaining steps move up.
  [...byId("mutation-form").querySelectorAll(".global-config-card")]
    .filter((card) => !card.classList.contains("hidden") && card.querySelector(".global-step"))
    .forEach((card, index) => {
      card.querySelector(".global-step").textContent = String(index + 1).padStart(2, "0");
    });
  byId("mutation-profile").required = isProfileScoped;
  // The host change may target all profiles of the account, which the other operations cannot.
  const profileSelect = byId("mutation-profile");
  const allOption = profileSelect.querySelector('option[data-all="true"]');
  if (isHostChange && !allOption) {
    const option = document.createElement("option");
    option.value = "";
    option.dataset.all = "true";
    option.textContent = "Alle Profile";
    profileSelect.prepend(option);
    profileSelect.value = "";
  } else if (!isHostChange && allOption) {
    allOption.remove();
    if (profileSelect.options.length) profileSelect.selectedIndex = 0;
  }
  for (const id of operationFields) {
    const fields = byId(`fields-${id}`);
    fields.classList.toggle("hidden", id !== operation);
    fields.querySelectorAll("input, select").forEach(input => { input.disabled = id !== operation; });
  }
  byId("mutation-warning").textContent = operationWarnings[operation] || "";
  if (operation === "delete_addon") populateAddonSelect();
  if (operation === "delete_playlist") populatePlaylistSelect();
  if (operation === "change_streamnet_host") {
    byId("streamnet-host").value = "";
  }
  if (operation === "upsert_addon") {
    byId("addon-url").value = "";
    byId("addon-enabled").checked = true;
  }
  if (operation === "upsert_playlist") {
    byId("playlist-name").value = "";
    byId("playlist-m3u").value = "";
    byId("playlist-epg").value = "";
    byId("playlist-enabled").checked = true;
    byId("playlist-live").checked = true;
    byId("playlist-vod").checked = true;
    byId("playlist-series").checked = true;
  }
}

function setButtonBusy(button, busy, busyLabel) {
  if (!button) return;
  if (busy) {
    button.dataset.originalLabel = button.textContent;
    button.disabled = true;
    button.replaceChildren();
    const spinner = document.createElement("span");
    spinner.className = "spinner";
    button.append(
      spinner,
      document.createTextNode(busyLabel || "Bitte warten\u2026"),
    );
  } else {
    button.disabled = false;
    button.textContent = button.dataset.originalLabel || button.textContent;
  }
}

async function submitMutation(event) {
  event.preventDefault();
  const message = byId("mutation-message");
  const submitButton = event.target.querySelector('button[type="submit"]');
  setMessage(message, "Änderung wird geprüft…", "info");
  setButtonBusy(submitButton, true, "Wird gespeichert…");
  try {
    const operation = byId("mutation-operation").value;
    const request = {
      operation,
      reason: byId("mutation-reason").value,
      expectedRevision: state.selectedAccount.snapshot.revision,
    };
    if (operation === "upsert_playlist" || operation === "delete_playlist") {
      request.profileId = byId("mutation-profile").value;
    }
    if (operation === "change_streamnet_host") {
      const profileId = byId("mutation-profile").value;
      if (profileId) request.profileId = profileId;
      request.data = { host: byId("streamnet-host").value.trim() };
    }
    if (operation === "clear_streamnet_host_override") {
      const profileId = byId("mutation-profile").value;
      if (profileId) request.profileId = profileId;
    }
    if (operation === "upsert_addon") {
      normalizeAddonLinkField();
      request.data = {
        url: byId("addon-url").value.trim(),
        isEnabled: byId("addon-enabled").checked,
      };
    } else if (operation === "delete_addon") {
      request.data = { id: byId("delete-addon-select").value };
    } else if (operation === "upsert_playlist") {
      request.data = {
        name: byId("playlist-name").value.trim(),
        m3uUrl: byId("playlist-m3u").value.trim(),
        epgUrl: byId("playlist-epg").value.trim(),
        enabled: byId("playlist-enabled").checked,
        importLiveTv: byId("playlist-live").checked,
        importVod: byId("playlist-vod").checked,
        importSeries: byId("playlist-series").checked,
      };
    } else if (operation === "delete_playlist") {
      request.data = { id: byId("delete-playlist-select").value };
    }
    if (/^delete_/.test(operation)) {
      const label = byId("mutation-operation").selectedOptions[0]?.textContent ?? "Eintrag löschen";
      const confirmed = await confirmDeletion({
        title: label,
        message: "Der Eintrag wird bei diesem Account entfernt.",
      });
      if (!confirmed) {
        setMessage(message, "");
        return;
      }
    }
    await saveSnapshotMutation(request, message);
    reportResult(message, "Änderung gespeichert und protokolliert.");
    byId("mutation-reason").value = "";
    await openAccount(state.selectedAccount.account.id);
  } catch (error) {
    setMessage(message, "");
    showApiError(error);
    if (error.status === 409)
      await openAccount(state.selectedAccount.account.id);
  } finally {
    setButtonBusy(submitButton, false);
  }
}

async function saveSnapshotMutation(request, message) {
  const accountId = state.selectedAccount.account.id;
  const path = `/admin-api/accounts/${encodeURIComponent(accountId)}/snapshot`;
  try {
    return await api(path, { method: "PATCH", body: JSON.stringify(request) });
  } catch (error) {
    if (error.status !== 409) throw error;
    setMessage(
      message,
      "Snapshot wurde parallel geändert. Neue Revision wird geladen und die Änderung wird erneut gespeichert…",
      "info",
    );
    const fresh = await api(
      `/admin-api/accounts/${encodeURIComponent(accountId)}`,
    );
    state.selectedAccount = fresh;
    request.expectedRevision = fresh.snapshot.revision;
    try {
      return await api(path, {
        method: "PATCH",
        body: JSON.stringify(request),
      });
    } catch (retryError) {
      if (retryError.status === 409) {
        retryError.message =
          "Der Snapshot wurde erneut parallel geändert. Bitte die Ansicht prüfen und noch einmal speichern.";
      }
      throw retryError;
    }
  }
}

// Maintenance, catalog and similar admin actions affect no single account and are logged without one; they show
// the admin who ran them. Only a missing email on an entry that does name an account means the account is gone.
function auditAccountLabel(audit, removedLabel) {
  if (audit.account_email) return audit.account_email;
  if (audit.account_id) return removedLabel;
  return audit.admin_email ? `Admin: ${audit.admin_email}` : "Ohne Account";
}

const auditKinds = {
  account: ["Account", "is-accent"],
  global: ["Global", "is-violet"],
  config: ["Konfiguration", "is-info"],
  maintenance: ["Wartung", "is-ok"],
};
const auditDestructive = new Set(["delete_account", "revoke_sessions", "delete_profile", "clear_addons", "clear_playlists", "cleanup_orphan_profiles", "remove_orphan_history", "delete_addon", "delete_playlist", "delete_catalog"]);

function auditKind(operation) {
  if (operation.startsWith("maintenance_")) return "maintenance";
  if (operation.startsWith("global_")) return "global";
  if (operation.startsWith("catalog_") || ["app_defaults_save", "set_app_settings"].includes(operation)) return "config";
  return "account";
}

const auditNumberLabels = {
  rows: "Reihen", covers: "Cover", extras: "Zusätze", hidden: "ausgeblendet", newRows: "neue Reihen", sources: "Quellen",
  movie: "Filme", series: "Serien", timeline: "Zeitleiste",
};

// A readable one-line summary of what an entry did, built from its details. Unknown shapes fall back to the plain values.
function auditSummary(audit) {
  const details = audit.details && typeof audit.details === "object" ? audit.details : {};
  const operation = audit.operation.replace(/^global_/, "");
  const global = audit.operation.startsWith("global_");
  const named = details.itemName || details.itemId || details.targetId;
  if (audit.operation.startsWith("maintenance_")) return maintenanceRunSummary({ operation: audit.operation, details });
  switch (operation) {
    case "set_profile_field":
    case "set_account_setting":
      return details.field ? `Einstellung ${details.field}` : "";
    case "upsert_addon": case "add_addon": case "edit_addon": case "delete_addon":
    case "upsert_playlist": case "add_playlist": case "edit_playlist": case "delete_playlist":
      return named ? String(named) : "";
    case "change_streamnet_host": case "change_xtream_host":
      return [details.targetId && global ? details.targetId : "", details.host ? `→ ${details.host}` : ""].filter(Boolean).join(" ");
    case "clear_streamnet_host_override":
      return global && details.targetId ? String(details.targetId) : "";
    case "remove_devices": case "remove_superseded_devices": {
      const list = Array.isArray(details.devices) ? details.devices.map((device) => `${deviceTypeLabels[device.deviceType] || device.deviceType || "Gerät"} ${device.version || ""}`.trim()) : [];
      return [list.join(", "), details.removedEvents ? `${details.removedEvents} Ereignisse` : ""].filter(Boolean).join(" · ");
    }
    case "remove_orphan_history":
      return `${details.profiles ?? "?"} Profil${details.profiles === 1 ? "" : "e"}, ${details.rows ?? "?"} Einträge`;
    case "remove_offline_devices":
      return `${details.removedDevices ?? 0} Geräte, ${details.removedEvents ?? 0} Ereignisse`;
    case "cleanup_device_events":
      return `${details.removedEvents ?? 0} Ereignisse`;
    case "cleanup_orphan_profiles":
      return `${details.orphanProfiles ?? "?"} Profil${details.orphanProfiles === 1 ? "" : "e"}, ${details.entries ?? "?"} Einträge entfernt`;
    case "delete_account":
      return details.email ? String(details.email) : "";
    case "app_defaults_save":
      return Array.isArray(details.fields) ? details.fields.join(", ") : "";
    case "catalog_server_settings_save": {
      const names = {
        tmdbApiKey: "TMDB-Schlüssel", resendApiKey: "Resend-Schlüssel", emailFrom: "Absender",
        corsAllowedOrigins: "Erlaubte Web-Adressen", accessTokenTtlSeconds: "Laufzeit Zugangs-Token",
        refreshTokenTtlDays: "Laufzeit Login-Sitzung", passwordResetTtlMinutes: "Gültigkeit Passwort-Link", refreshReuseGraceSeconds: "Schonfrist alter Login-Token", logLevel: "Log-Stufe",
      };
      // Keys are only named; plain values (numbers, the log level, the origin list) are shown.
      const secrets = new Set(["tmdbApiKey", "resendApiKey"]);
      return Object.entries(details).map(([key, value]) => {
        if (value === "cleared") return `${names[key] ?? key} entfernt`;
        return secrets.has(key) || key === "emailFrom" ? `${names[key] ?? key}` : `${names[key] ?? key}: ${String(value).split(",").join(", ")}`;
      }).join(", ");
    }    case "catalog_outdated_mail_send":
      return `${details.sent ?? 0} von ${details.recipients ?? 0} Mails, Versionen unter ${details.version ?? "?"}${details.failed ? `, ${details.failed} fehlgeschlagen` : ""}`;
    case "catalog_outdated_mail_test":
      return `Versionen unter ${details.version ?? "?"}`;
    case "catalog_app_policy_save":
      return details.to ? `Mindestversion ${details.to}${details.from ? ` (vorher ${details.from})` : ""}` : "Sperre aufgehoben";
    case "catalog_iptv_panel_save": {
      const changed = [details.urlChanged ? "Adresse" : null, details.accessCodeChanged ? "Zugangscode" : null, details.apiKeyChanged ? "API-Schlüssel" : null].filter(Boolean);
      return [changed.length ? `geändert: ${changed.join(", ")}` : "nichts geändert", details.enabled ? "Abfrage an" : "Abfrage aus"].join(" · ");
    }
    case "catalog_franchise_save": case "catalog_franchise_reset": case "catalog_franchise_delete":
      return details.franchiseId ? String(details.franchiseId) : "";
    case "catalog_overrides_save": {
      const counts = {};
      for (const [key, value] of Object.entries(details)) if (typeof value === "number" && value > 0) counts[key] = value;
      return Object.entries(counts).map(([key, value]) => `${value} ${auditNumberLabels[key] ?? key}`).join(", ");
    }
    default:
      break;
  }
  if (global && named) return String(named);
  return Object.entries(details)
    .filter(([key, value]) => key !== "batchId" && ["string", "number", "boolean"].includes(typeof value))
    .slice(0, 3)
    .map(([key, value]) => `${key}: ${value}`)
    .join(" · ");
}

function auditActionCell(audit) {
  const cell = document.createElement("td");
  const kind = auditKind(audit.operation);
  const [kindLabel, kindClass] = auditKinds[kind];
  const badge = document.createElement("span");
  badge.className = `count-badge ${auditDestructive.has(audit.operation.replace(/^global_/, "")) ? "is-danger" : kindClass}`;
  badge.textContent = kindLabel;
  const title = document.createElement("strong");
  title.className = "audit-action";
  title.textContent = formatAuditOperation(audit.operation).replace(/^(Global|Wartung): /, "");
  const by = document.createElement("small");
  by.className = "audit-sub";
  by.textContent = audit.admin_email ? `von ${audit.admin_email}` : "";
  const stack = document.createElement("div");
  stack.className = "audit-action-cell";
  stack.append(badge, title, by);
  cell.append(stack);
  return cell;
}

function auditTarget(audit) {
  if (audit.group_count > 1) return `${audit.group_count.toLocaleString("de-DE")} Accounts`;
  // Entries without an account (maintenance, configuration) name the admin in their action cell already.
  return audit.account_email || (audit.account_id ? "Gelöschter Account" : "");
}

function auditProfile(audit) {
  return audit.profile_name || (audit.profile_id ? `Entferntes Profil · ${audit.profile_id}` : "");
}

function auditDetailsCell(audit) {
  const cell = document.createElement("td");
  const summary = document.createElement("span");
  summary.textContent = auditSummary(audit) || "—";
  cell.append(summary);
  // The reason only says something when an admin typed one or the action names it (VACUUM FULL ...).
  if (audit.reason && audit.reason !== "Ohne Kommentar" && audit.reason !== "Wartungsseite") {
    const reason = document.createElement("small");
    reason.className = "audit-sub";
    reason.textContent = audit.reason;
    cell.append(reason);
  }
  return cell;
}

function auditRevisionText(audit) {
  return audit.revision_before === audit.revision_after ? "—" : `${audit.revision_before} → ${audit.revision_after}`;
}

// One row per entry; a click opens a second row with everything that was logged for it.
function renderAuditRows(body, audits, includeAccount) {
  body.replaceChildren();
  const columns = 5;
  for (const audit of audits) {
    const row = document.createElement("tr");
    row.className = "audit-row";
    row.tabIndex = 0;
    row.setAttribute("aria-expanded", "false");
    row.append(
      textCell(formatDate(audit.created_at)),
      auditActionCell(audit),
      textCell((includeAccount ? [auditTarget(audit), auditProfile(audit)].filter(Boolean).join(" · ") : auditProfile(audit)) || "—"),
      auditDetailsCell(audit),
      textCell(auditRevisionText(audit)),
    );
    const detail = document.createElement("tr");
    detail.className = "audit-detail hidden";
    const cell = document.createElement("td");
    cell.colSpan = columns;
    const facts = [
      ["Operation", audit.operation],
      ["Admin", audit.admin_email || "—"],
      ["Grund", audit.reason || "—"],
      ...(audit.group_count > 1 ? [["Betroffene Accounts", String(audit.group_count)]] : []),
    ];
    const list = document.createElement("dl");
    list.className = "audit-facts";
    for (const [label, value] of facts) {
      const term = document.createElement("dt");
      term.textContent = label;
      const description = document.createElement("dd");
      description.textContent = value;
      list.append(term, description);
    }
    const raw = document.createElement("pre");
    raw.className = "audit-raw";
    raw.textContent = JSON.stringify(audit.details ?? {}, null, 2);
    cell.append(list, raw);
    detail.append(cell);
    const toggle = () => {
      const open = detail.classList.toggle("hidden") === false;
      row.setAttribute("aria-expanded", String(open));
    };
    row.addEventListener("click", toggle);
    row.addEventListener("keydown", (event) => {
      if (event.key === "Enter" || event.key === " ") {
        event.preventDefault();
        toggle();
      }
    });
    body.append(row, detail);
  }
}

async function loadAccountAudits(accountId) {
  const result = await api(
    `/admin-api/audits?account_id=${encodeURIComponent(accountId)}&limit=${state.accountAudits.limit}&offset=${state.accountAudits.offset}`,
  );
  state.accountAudits.total = result.total;
  state.accountAudits.limit = result.limit;
  state.accountAudits.offset = result.offset;
  renderAuditRows(byId("account-audits-body"), result.audits, false);
  byId("account-audits").classList.toggle("hidden", result.audits.length === 0);
  byId("account-audits-empty").classList.toggle(
    "hidden",
    result.audits.length !== 0,
  );
  renderPagination(
    "account-audits-pagination",
    state.accountAudits,
    (offset) => {
      state.accountAudits.offset = offset;
      loadAccountAudits(accountId).catch((error) =>
        showToast(error.message, "error"),
      );
    },
  );
}

async function loadAudits() {
  const query = new URLSearchParams({ limit: state.audits.limit, offset: state.audits.offset });
  if (state.audits.category) query.set("category", state.audits.category);
  if (state.audits.q) query.set("q", state.audits.q);
  const result = await api(`/admin-api/audits?${query}`);
  state.audits.total = result.total;
  state.audits.limit = result.limit;
  state.audits.offset = result.offset;
  const body = byId("audits-body");
  byId("audits-empty").classList.toggle("hidden", result.audits.length !== 0);
  byId("audits-empty").textContent = state.audits.category || state.audits.q ? "Keine Einträge für diese Auswahl." : "Noch keine Änderungen protokolliert.";
  renderAuditRows(body, result.audits, true);
  renderPagination("audits-pagination", state.audits, (offset) => {
    state.audits.offset = offset;
    loadAudits().catch((error) => showToast(error.message, "error"));
  });
}

const globalOperationOptions = [...byId("global-operation").options].map(option => option.cloneNode(true));

function globalOperationCategory(operation) {
  if (operation.includes("catalog")) return "catalogs";
  if (operation.endsWith("addon") || operation === "clear_addons") return "addons";
  return "playlists";
}

function selectGlobalCategory(category) {
  const select = byId("global-operation");
  const options = globalOperationOptions.filter(option => globalOperationCategory(option.value) === category);
  const previous = select.value;
  select.replaceChildren(...options.map(option => option.cloneNode(true)));
  if (options.some(option => option.value === previous)) select.value = previous;
  select.dispatchEvent(new Event("change", { bubbles: true }));
  setMessage(byId("global-mutation-message"), "");
}

async function loadGlobal() {
  state.global = await api("/admin-api/global");
  void loadCatalogConfig();
  try {
    state.defaultCatalogs = (await api("/admin-api/global/default-catalogs")).catalogs;
  } catch (error) {
    state.defaultCatalogs = [];
    showToast(`Default-Kataloge konnten nicht geladen werden: ${error.message}`, "warning");
  }
  void loadMdblistTitles();
  byId("global-summary").textContent =
    `${state.global.total} registrierte Accounts · ${state.global.configurable} konfigurierbar · ` +
    `${state.global.skipped} ohne Snapshot/Profile (werden übersprungen)`;
  updateGlobalFields();
  renderRcInventory();
  rcApp.draft = { ...(state.global.appDefaults?.settings ?? {}) };
  renderRcAppSettings();
}

// App settings for all accounts: the draft is what the admin picked; saving makes it the default of accounts
// created later, applying writes it into every existing account.
const rcApp = { draft: {} };

const rcAppSaved = () => state.global?.appDefaults?.settings ?? {};

function renderRcAppSettings() {
  const groups = state.global?.settingsCatalog;
  const box = byId("rc-app-groups");
  if (!groups?.length) {
    box.replaceChildren(rcElement("p", "Die Einstellungsliste fehlt in der Server-Antwort. Das Backend ist vermutlich älter als diese Oberfläche und muss aktualisiert werden.", "rc-hint"));
    return;
  }
  const options = {
    onChange: (definition, value, _control, row) => {
      rcApp.draft[definition.field] = value;
      row.classList.remove("is-default");
      refreshRcAppSummary();
    },
    onReset: (definition) => {
      delete rcApp.draft[definition.field];
      renderRcAppSettings();
    },
  };
  const sectionHead = (title, hint) => {
    const head = rcElement("div", null, "settings-section-head");
    head.append(rcElement("h3", title, "rc-heading"), rcElement("p", hint, "rc-hint"));
    return head;
  };
  box.replaceChildren(
    sectionHead("Für den ganzen Account", "Netzwerk- und Gerätewerte, die nicht zu einem einzelnen Profil gehören."),
    ...groups.filter((group) => group.scope === "account").map((group) => settingsCard(group, rcApp.draft, options)),
    sectionHead("Pro Profil", "Gilt für jedes Profil eines Accounts."),
    ...groups.filter((group) => group.scope !== "account").map((group) => settingsCard(group, rcApp.draft, options)),
  );
  refreshRcAppSummary();
}

function refreshRcAppSummary() {
  const set = Object.keys(rcApp.draft).length;
  const dirty = JSON.stringify(Object.entries(rcApp.draft).sort()) !== JSON.stringify(Object.entries(rcAppSaved()).sort());
  byId("rc-app-summary").textContent = set
    ? `${set} Einstellung${set === 1 ? "" : "en"} gesetzt${dirty ? " – noch nicht gespeichert" : ""}. Nicht gesetzte Einstellungen behalten den Default der App.`
    : "Keine Einstellung gesetzt. Alle Einstellungen behalten den Default der App.";
  byId("rc-app-apply").disabled = !set;
  byId("rc-app-reset").disabled = !set;
}

async function saveRcAppDefaults() {
  const button = byId("rc-app-save");
  const message = byId("rc-app-message");
  setButtonBusy(button, true, "Wird gespeichert…");
  try {
    const result = await api("/admin-api/global/app-defaults", {
      method: "PUT",
      body: JSON.stringify({ settings: rcApp.draft, reason: byId("rc-app-reason").value }),
    });
    state.global.appDefaults = result.appDefaults;
    refreshRcAppSummary();
    reportResult(message, "App-Einstellungen als Default für neue Accounts gespeichert. Gilt ab dem ersten Cloud-Abgleich eines neuen Accounts.");
  } catch (error) {
    reportResult(message, error.message, "error");
  } finally {
    setButtonBusy(button, false);
  }
}

async function applyRcAppSettings() {
  const button = byId("rc-app-apply");
  const message = byId("rc-app-message");
  setButtonBusy(button, true, "Vorschau wird geladen…");
  try {
    const request = {
      operation: "set_app_settings",
      data: { settings: rcApp.draft },
      reason: byId("rc-app-reason").value,
    };
    const preview = await api("/admin-api/global/preview", { method: "POST", body: JSON.stringify(request) });
    const counts = (result) =>
      `${result.changed} Account(s) geändert, ${result.unchanged} unverändert, ${result.skipped} ohne Snapshot/Profile übersprungen.`;
    if (!preview.changed) {
      reportResult(message, `Keine Änderungen erforderlich. ${counts(preview)}`, "info");
      return;
    }
    const fields = Object.keys(rcApp.draft).length;
    const confirmed = await confirmAction({
      title: "Globale Änderung bestätigen",
      eyebrow: "ALLE ACCOUNTS",
      message: `${fields} App-Einstellung${fields === 1 ? "" : "en"} bei allen Profilen setzen. ` +
        `${preview.changed} von ${preview.total} Accounts werden geändert; ${preview.unchanged} bleiben unverändert, ` +
        `${preview.skipped} werden übersprungen. Eigene Werte der Nutzer für diese Einstellungen werden überschrieben.`,
      confirmLabel: "Global anwenden",
    });
    if (!confirmed) {
      setMessage(message, "");
      return;
    }
    const result = await api("/admin-api/global/snapshot", {
      method: "PATCH",
      body: JSON.stringify({ ...request, expectedState: preview.state, confirmation: "ALLE ACCOUNTS" }),
    });
    reportResult(message, `Globale Änderung gespeichert und pro Account protokolliert. ${counts(result)}`);
  } catch (error) {
    reportResult(message, error.message, "error");
  } finally {
    setButtonBusy(button, false);
    refreshRcAppSummary();
  }
}
const rcTabs = ["movie", "series", "timeline"];
const rcNewKey = "__new__";
const rcNewCollectionKey = "__new_collection__";
// The area a new collection is created in: the one currently chosen in the area dropdown.
const rcNewGroup = () => (rc.group === "DECADE" ? "DECADE" : "SERVICE");
const rc = { data: null, tab: "overview", ftab: "movie", current: null, drafts: {}, group: "FRANCHISE", src: { tmdb: [], providers: [], mdblist: [] }, listInfo: {}, collectionInfo: {} };
const rcTabHelp = {
  movie: "Filme – eine Zeile pro Titel: movie:ID, optional „| Notiz“. Die App sortiert diesen Tab nach Erscheinungsdatum, jeder Titel nur einmal.",
  series: "Serien – eine Zeile pro Titel: tv:ID, optional „| Notiz“. Die App sortiert diesen Tab nach Erscheinungsdatum, jeder Titel nur einmal.",
  timeline: "Timeline (Filme und Serien gemischt) – eine Zeile pro Eintrag, die Reihenfolge ist die Reihenfolge in der App. Titel dürfen mehrfach vorkommen, z. B. eine Zeile pro Staffel: tv:91363 | What If…? – Staffel 2. Der Text nach | ist der angezeigte Name.",
};
const rcGroupNames = {
  FRANCHISE: "Franchise", SERVICE: "Streamingdienst", DECADE: "Jahrzehnt", MOVIE_GENRE: "Film-Genre", TV_GENRE: "Serien-Genre",
};

function rcEntriesToText(entries) {
  return (entries || []).map((entry) => (entry.title ? `${entry.ref} | ${entry.title}` : entry.ref)).join("\n");
}

function rcTextToEntries(text, tab) {
  const entries = [];
  String(text || "").split(/\r?\n/).forEach((raw, index) => {
    const line = raw.trim();
    if (!line || line.startsWith("#")) return;
    const separator = line.indexOf("|");
    const ref = (separator < 0 ? line : line.slice(0, separator)).trim().toLowerCase();
    const title = separator < 0 ? "" : line.slice(separator + 1).trim();
    if (!/^(movie|tv):\d{1,9}$/.test(ref)) {
      throw new Error(`${tab}, Zeile ${index + 1}: „${line.slice(0, 40)}“ ist kein gültiger Eintrag (movie:ID oder tv:ID)`);
    }
    entries.push(title ? { ref, title } : { ref });
  });
  return entries;
}

function rcLineCount(text) {
  return String(text || "").split(/\r?\n/).filter((line) => line.trim() && !line.trim().startsWith("#")).length;
}

function rcList(text) {
  return String(text || "").split(/[,\s]+/).filter(Boolean);
}

function rcElement(tag, text, className) {
  const node = document.createElement(tag);
  if (text !== undefined && text !== null) node.textContent = text;
  if (className) node.className = className;
  return node;
}

function rcStandard(catalogId) {
  return rc.data?.standards.find((item) => item.id === catalogId) ?? null;
}

function rcStandardTitle(catalogId) {
  return rcStandard(catalogId)?.title ?? catalogId;
}

// Everything the form can edit: the app's collections plus the franchises and services the admin created.
function rcItems() {
  const { standards, franchises, overrides } = rc.data;
  const items = standards.filter((item) => item.kind === "COLLECTION").map((standard) => ({
    key: standard.id,
    standard,
    group: standard.group,
    title: overrides.titles?.[standard.id] ?? standard.title,
    // The three franchises with their own tab lists (Marvel, DC, Star Wars).
    franchise: franchises.find((item) => item.builtin && item.catalogId === standard.id) ?? null,
  }));
  for (const franchise of franchises.filter((item) => !item.builtin)) {
    items.push({ key: `custom:${franchise.id}`, standard: null, group: "FRANCHISE", title: franchise.title, franchise });
  }
  for (const added of overrides.newCollections ?? []) {
    items.push({ key: `added:${added.group}:${added.id}`, standard: null, group: added.group, title: added.title, franchise: null, added });
  }
  return items;
}

function rcItem(key) {
  return rcItems().find((item) => item.key === key) ?? null;
}

function rcIsGenreGroup(group) {
  return group === "MOVIE_GENRE" || group === "TV_GENRE";
}

function rcEffective(item) {
  const overrides = rc.data.overrides;
  const standard = item.standard;
  if (item.added) {
    const { added } = item;
    return {
      title: added.title, cover: added.coverUrl || "", intro: added.introUrl || "", region: added.region || "US",
      tmdb: [], providers: added.providers, mdblist: added.mdblist, extras: [],
    };
  }
  if (!standard) {
    return {
      title: item.franchise.title, cover: item.franchise.coverUrl || "", intro: "", region: "US",
      tmdb: item.franchise.tmdbCollections, providers: [], mdblist: item.franchise.mdblist, extras: [],
    };
  }
  return {
    title: overrides.titles?.[standard.id] ?? "",
    // The genre cover comes from the genre API unless one is set here, so the shipped archive cover is not "the value".
    cover: overrides.covers?.[standard.id] ?? (rcIsGenreGroup(standard.group) ? "" : standard.coverUrl),
    intro: overrides.intros?.[standard.id] ?? standard.introUrl ?? "",
    region: "US",
    tmdb: overrides.sources?.[standard.id]?.tmdbCollections ?? standard.tmdbCollections,
    providers: [],
    mdblist: overrides.sources?.[standard.id]?.mdblist ?? standard.mdblist,
    // The fixed titles: the replacement if there is one, else the app's own plus titles added earlier.
    extras: overrides.sources?.[standard.id]?.curated ?? [...(standard.curated ?? []), ...(overrides.extras?.[standard.id] ?? [])],
  };
}

// "genre:28:movie" -> "beliebte Filme dieses TMDB-Genres (ID 28)", "provider:8:series" -> "Streaming-Anbieter 8 (Serien)"
function rcDescribeSource(source) {
  const genre = /^genre:(\d+):(movie|series)$/.exec(source);
  if (genre) return `beliebte ${genre[2] === "movie" ? "Filme" : "Serien"} dieses TMDB-Genres (ID ${genre[1]})`;
  const provider = /^provider:(\d+):(movie|series)$/.exec(source);
  if (provider) return `TMDB-Streaming-Anbieter ${provider[1]} (${provider[2] === "movie" ? "Filme" : "Serien"})`;
  return source;
}

// The media type a bundled source of a collection feeds: "movie", "series" or "" when it is not tied to one.
function rcSourceType(source) {
  return /^(genre|provider|keyword):\d+:(movie|series)$/.exec(source)?.[2] ?? "";
}

function rcIsChanged(item) {
  if (item.added || !item.standard) return true;
  const { overrides } = rc.data;
  const id = item.standard.id;
  return Boolean(
    overrides.covers?.[id] || overrides.intros?.[id] || overrides.titles?.[id] || overrides.sources?.[id] ||
    overrides.extras?.[id]?.length || item.franchise?.custom,
  );
}

// Overview of what the app ships per area, with one-click shortcuts that preselect the action in the form below.
const rcInventories = {
  playlists: {
    key: "playlists", noun: "Playlist",
    note: "Die App legt diese Playlist selbst an und lässt sie nicht löschen. Hier zählen nur Accounts, in deren Cloud-Snapshot sie schon steht; Geräte ohne Cloud-Konto oder ohne Sync sind hier nicht sichtbar.",
    actions: [["Bearbeiten", "edit_playlist"], ["Host ändern", "change_xtream_host"]],
    extra: { streamnet_tv: [["Host zurücksetzen", "clear_streamnet_host_override"]] },
    add: ["Playlist hinzufügen", "add_playlist"],
    addNote: "Zusätzliche Playlists (M3U oder Xtream), die du an alle bereits registrierten Accounts verteilst. Sie sind unabhängig von der Default-Playlist der App; Playlists, die Nutzer selbst angelegt haben, bleiben unberührt.",
  },
  addons: {
    key: "addons", noun: "Add-on",
    note: "Die App und der Webplayer bringen dieses Add-on fest mit; es lässt sich nicht löschen. Gezählt werden Accounts, in deren Cloud-Snapshot es steht (App-ID opensubtitles oder Web-ID org.stremio.opensubtitlesv3, beides gilt als dasselbe Add-on), also nach dem ersten Sync. Accounts ohne Eintrag nutzen es trotzdem als eingebaute Quelle.",
    actions: [["Bearbeiten", "edit_addon"]],
    extra: {},
    add: ["Add-on hinzufügen", "add_addon"],
    addNote: "Zusätzliche Add-ons, die du an alle bereits registrierten Accounts verteilst. Sie sind unabhängig vom Default-Add-on der App; Add-ons, die Nutzer selbst installiert haben, bleiben unberührt.",
  },
};

function rcRunAction(category, operation, targetId) {
  byId("global-form").classList.remove("hidden");
  const select = byId("global-operation");
  select.value = operation;
  select.dispatchEvent(new Event("change", { bubbles: true }));
  if (targetId) {
    const target = byId("global-target");
    target.value = targetId;
    target.dispatchEvent(new Event("change", { bubbles: true }));
  }
  byId(`rc-slot-${category}`).scrollIntoView({ behavior: "smooth", block: "start" });
}

// Collapsible list of accounts whose cloud snapshot lacks an app entry, with selection and deletion.
function rcMissingAccounts(item, setup) {
  const details = document.createElement("details");
  details.className = "rc-missing";
  details.append(rcElement("summary", `Accounts ohne ${item.name} (${item.missingAccounts.length})`));
  details.append(rcElement("p", "Ohne Eintrag heißt: Von diesem Account hat noch kein Gerät diesen Eintrag in die Cloud gesendet. Konten, bei denen nie ein Gerät gemeldet wurde, stehen oben.", "rc-hint"));
  const list = rcElement("div", null, "rc-missing-list");
  const boxes = [];
  for (const account of item.missingAccounts) {
    const row = rcElement("label", null, "rc-missing-row");
    const box = document.createElement("input");
    box.type = "checkbox";
    box.addEventListener("change", updateDelete);
    boxes.push([box, account]);
    const names = rcElement("span");
    names.append(rcElement("strong", account.email || account.id));
    names.append(rcElement("small", account.lastDeviceSeenAt
      ? `Gerät zuletzt gesehen ${formatDate(account.lastDeviceSeenAt)}`
      : "Nie ein Gerät gemeldet"));
    const open = document.createElement("button");
    open.type = "button";
    open.className = "text-button";
    open.textContent = "Öffnen";
    open.addEventListener("click", (event) => {
      event.preventDefault();
      void openAccount(account.id);
    });
    row.append(box, names, open);
    list.append(row);
  }
  const bar = rcElement("div", null, "rc-missing-bar");
  const all = document.createElement("button");
  all.type = "button";
  all.className = "button secondary";
  all.textContent = "Alle ohne Gerät auswählen";
  all.addEventListener("click", () => {
    for (const [box, account] of boxes) box.checked = !account.lastDeviceSeenAt;
    updateDelete();
  });
  const del = document.createElement("button");
  del.type = "button";
  del.className = "button danger";
  del.disabled = true;
  del.textContent = "Ausgewählte Konten löschen";
  function updateDelete() {
    const count = boxes.filter(([box]) => box.checked).length;
    del.disabled = count === 0;
    del.textContent = count ? `${count} ${count === 1 ? "Konto" : "Konten"} löschen` : "Ausgewählte Konten löschen";
  }
  del.addEventListener("click", () => void rcDeleteAccounts(boxes.filter(([box]) => box.checked).map(([, account]) => account), del));
  bar.append(all, del);
  details.append(list, bar);
  return details;
}

async function rcDeleteAccounts(accounts, button) {
  const confirmed = await confirmDeletion({
    title: `${accounts.length} ${accounts.length === 1 ? "Konto" : "Konten"} löschen`,
    message: `Es ${accounts.length === 1 ? "wird 1 Konto" : `werden ${accounts.length} Konten`} samt Cloud-Daten, Sitzungen und Verlauf endgültig gelöscht: ${accounts.slice(0, 5).map((a) => a.email || a.id).join(", ")}${accounts.length > 5 ? " …" : ""}.`,
    confirmLabel: "Konten endgültig löschen",
  });
  if (!confirmed) return;
  setButtonBusy(button, true, "Wird gelöscht…");
  let deleted = 0;
  try {
    for (const account of accounts) {
      await api(`/admin-api/accounts/${encodeURIComponent(account.id)}`, { method: "DELETE", body: JSON.stringify({ reason: "" }) });
      deleted += 1;
    }
    showToast(`${deleted} Konten gelöscht.`);
  } catch (error) {
    showToast(`Nach ${deleted} gelöschten Konten abgebrochen: ${error.message}`, "warning");
  } finally {
    setButtonBusy(button, false);
    await loadGlobal();
  }
}

function renderRcInventory() {
  const configurable = state.global?.configurable ?? 0;
  for (const [category, setup] of Object.entries(rcInventories)) {
    const box = byId(`rc-inventory-${category}`);
    const items = (state.global?.[setup.key] || []).filter(isAppOwnedItem);
    const cards = items.map((item) => {
      const card = rcElement("div", null, "rc-inv-card");
      const head = rcElement("div", null, "rc-inv-head");
      head.append(rcElement("strong", item.name), rcElement("small", item.id));
      const meter = document.createElement("progress");
      meter.max = Math.max(configurable, item.accountCount, 1);
      meter.value = item.accountCount;
      const count = rcElement("span", `${item.accountCount} von ${configurable} Accounts in der Cloud`, "rc-source-info");
      const note = rcElement("small", setup.note, "rc-hint");
      const actions = rcElement("div", null, "rc-inv-actions");
      for (const [label, operation] of [...setup.actions, ...(setup.extra[item.id] ?? [])]) {
        const button = document.createElement("button");
        button.type = "button";
        button.className = `button secondary${operation.startsWith("delete") ? " danger" : ""}`;
        button.textContent = label;
        button.addEventListener("click", () => rcRunAction(category, operation, item.id));
        actions.append(button);
      }
      card.append(head, meter, count, note, actions);
      if (item.missingAccounts?.length) card.append(rcMissingAccounts(item, setup));
      return card;
    });
    if (!cards.length) cards.push(rcElement("p", `Keine ${setup.noun}s der App in den Accounts gefunden.`, "rc-hint"));
    const add = document.createElement("button");
    add.type = "button";
    add.className = "button primary";
    add.textContent = setup.add[0];
    add.addEventListener("click", () => rcRunAction(category, setup.add[1]));
    box.replaceChildren(...cards);
    byId(`rc-extra-${category}`).replaceChildren(rcElement("p", setup.addNote, "rc-hint"), add);
  }
}

// The per-account action form is shared: it moves into the tab it belongs to and shows that tab's actions.
const rcAccountTabs = { standards: "catalogs", playlists: "playlists", addons: "addons" };

function selectRcTab(tab) {
  rc.tab = tab;
  saveNav({ rcTab: tab });
  document.querySelectorAll("[data-rc-tab]").forEach((button) => {
    button.setAttribute("aria-pressed", String(button.dataset.rcTab === tab));
  });
  document.querySelectorAll("[data-rc-panel]").forEach((panel) => {
    panel.classList.toggle("hidden", panel.dataset.rcPanel !== tab);
  });
  const category = rcAccountTabs[tab];
  if (category) {
    byId(`rc-slot-${category}`).append(byId("global-form"));
    selectGlobalCategory(category);
    // Playlists and add-ons open the form from their buttons; the catalog tab has no buttons, so it stays open.
    const hasButtons = category in rcInventories;
    byId("global-form").classList.toggle("hidden", hasButtons);
    byId("global-form-close").classList.toggle("hidden", !hasButtons);
  }
}

async function loadCatalogConfig() {
  try {
    rc.data = await api("/admin-api/catalog-config");
  } catch (error) {
    showToast(`Zentrale Konfiguration konnte nicht geladen werden: ${error.message}`, "error");
    return;
  }
  if (rc.current !== rcNewKey && !rcItem(rc.current)) rc.current = rcItems().find((item) => item.group === rc.group)?.key ?? null;
  renderRcOverview();
  renderRcFranchiseList();
  renderRcFranchiseForm();
  renderRcStandards();
}

function rcMetric(label, value, { tone = "accent" } = {}) {
  return statTile(label, value, { tone });
}

function rcEditButton(key) {
  const action = document.createElement("button");
  action.type = "button";
  action.className = "button secondary";
  action.textContent = "Bearbeiten";
  action.addEventListener("click", () => {
    const item = rcItem(key);
    stashRcDraft();
    rc.group = item?.group ?? rc.group;
    byId("rc-group-filter").value = rc.group;
    byId("rc-group-filter").dispatchEvent(new Event("sync-cards"));
    rc.current = key;
    renderRcFranchiseList();
    renderRcFranchiseForm();
    selectRcTab("franchises");
  });
  const cell = document.createElement("td");
  cell.append(action);
  return cell;
}

// Films and series of a franchise: the entries listed by hand plus what its TMDB collections and MDBList lists
// contain. Sources not read yet (or unreadable) make the number a lower bound, shown with a "+".
function rcFranchiseCounts(item) {
  let movies = item.tabs.movie.length;
  let series = item.tabs.series.length;
  let partial = false;
  for (const id of item.tmdbCollections) {
    const info = rc.collectionInfo[id];
    if (info) movies += info.movies;
    else partial = true;
  }
  for (const slug of item.mdblist) {
    const info = rc.listInfo[slug];
    if (info && info.total !== null) {
      movies += info.movies;
      series += info.shows;
    } else {
      partial = true;
    }
  }
  return { movies, series, partial };
}

function renderRcFranchiseTable() {
  if (!rc.data) return;
  const listed = rc.data.franchises.filter((item) => !item.builtin || item.custom);
  byId("rc-franchise-rows").replaceChildren(...(listed.length ? listed.map((item) => {
    const row = document.createElement("tr");
    const sources = [
      item.tmdbCollections.length ? `${item.tmdbCollections.length} TMDB` : null,
      item.mdblist.length ? `${item.mdblist.length} MDBList` : null,
    ].filter(Boolean).join(" · ");
    const { movies, series, partial } = rcFranchiseCounts(item);
    const countCell = (value) => {
      const cell = textCell(partial ? `${value}+` : value);
      if (partial) cell.title = "Nicht alle Quellen konnten gelesen werden (TMDB-Schlüssel fehlt oder die Quelle antwortet nicht): mindestens diese Zahl.";
      return cell;
    };
    row.append(
      textCell(item.title),
      textCell(item.builtin ? "App-Franchise, Liste umgebaut" : "Eigenes Franchise"),
      countCell(movies),
      countCell(series),
      textCell(item.tabs.timeline.length),
      textCell(sources || "—"),
      textCell(item.updatedAt ? formatDate(item.updatedAt) : "—"),
      rcEditButton(item.builtin ? item.catalogId : `custom:${item.id}`),
    );
    return row;
  }) : [(() => {
    const row = document.createElement("tr");
    const cell = textCell("Keine eigenen oder umgebauten Franchises – es gelten die Listen der App.");
    cell.colSpan = 8;
    row.append(cell);
    return row;
  })()]));
}

async function loadRcCollectionInfo(ids) {
  const missing = ids.filter((id) => !(id in rc.collectionInfo));
  if (!missing.length) return;
  try {
    const result = await api(`/admin-api/catalog-config/collection-info?ids=${encodeURIComponent(missing.join(","))}`);
    for (const id of missing) if (result.collections[id]) rc.collectionInfo[id] = result.collections[id];
  } catch {
    // The counts stay lower bounds; nothing else depends on them.
  }
  renderRcFranchiseTable();
}

function renderRcOverview() {
  const { franchises, overrides } = rc.data;
  const custom = franchises.filter((item) => !item.builtin);
  const changedLists = franchises.filter((item) => item.builtin && item.custom);
  const count = (map) => Object.keys(map || {}).length;
  byId("rc-metrics").replaceChildren(
    rcMetric("Eigene Franchises", custom.length, { tone: "violet" }),
    rcMetric("Neue Dienste / Jahrzehnte", (overrides.newCollections || []).length, { tone: "teal" }),
    rcMetric("Umgebaute Franchises", changedLists.length, { tone: "orange" }),
    rcMetric("Eigene Cover", count(overrides.covers), { tone: "pink" }),
    rcMetric("Ersetzte Quellen", count(overrides.sources), { tone: "info" }),
    rcMetric("Einzelne Filme / Serien ergänzt",
      Object.values(overrides.extras || {}).reduce((sum, refs) => sum + refs.length, 0) +
      Object.values(overrides.sources || {}).reduce((sum, value) => sum + (value.curated?.length ?? 0), 0), { tone: "ok" }),
    rcMetric("Home-Kataloge geändert", count(overrides.rows) + (overrides.hidden || []).length + (overrides.newRows || []).length),
    rcMetric("Letzte Änderung", rc.data.updatedAt ? formatDate(rc.data.updatedAt) : "—", { tone: "info" }),
  );

  renderRcFranchiseTable();
  const missingSlugs = franchises.flatMap((item) => (!item.builtin || item.custom ? item.mdblist : []));
  const missingCollections = franchises.flatMap((item) => (!item.builtin || item.custom ? item.tmdbCollections : []));
  void loadRcListInfo(missingSlugs.filter((slug) => !(slug in rc.listInfo)));
  void loadRcCollectionInfo(missingCollections.filter((id) => !(id in rc.collectionInfo)));

  const rows = [];
  const standardsTab = "tab:standards";
  for (const [catalogId, url] of Object.entries(overrides.rows || {})) {
    rows.push([rcStandardTitle(catalogId), "Home-Katalog", `Andere MDBList-Liste: ${rcNormalizeSlug(url) || url}`, standardsTab]);
  }
  for (const catalogId of overrides.hidden || []) rows.push([rcStandardTitle(catalogId), "Home-Katalog", "Für alle Geräte ausgeblendet", standardsTab]);
  for (const row of overrides.newRows || []) {
    rows.push([row.title, "Zusätzlicher Home-Katalog", `${row.source === "trakt" ? "Trakt-Liste" : "MDBList-Liste"} ${rcRowListLabel(row)}`, standardsTab]);
  }
  for (const [catalogId, url] of Object.entries(overrides.covers || {})) rows.push([rcStandardTitle(catalogId), "Cover", url, catalogId]);
  for (const [catalogId, url] of Object.entries(overrides.intros || {})) rows.push([rcStandardTitle(catalogId), "Intro-Video", url, catalogId]);
  for (const [catalogId, name] of Object.entries(overrides.titles || {})) rows.push([rcStandardTitle(catalogId), "Anderer Name", name, catalogId]);
  for (const service of overrides.newCollections || []) {
    const sources = [
      service.providers.length ? `TMDB-Anbieter ${service.providers.join(", ")}` : null,
      service.mdblist.length ? `MDBList ${service.mdblist.join(", ")}` : null,
    ].filter(Boolean).join(" · ");
    rows.push([service.title, service.group === "DECADE" ? "Neues Jahrzehnt" : "Neuer Streamingdienst", sources, `added:${service.group}:${service.id}`]);
  }
  for (const [catalogId, value] of Object.entries(overrides.sources || {})) {
    const title = rcStandardTitle(catalogId);
    if (value.tmdbCollections) {
      rows.push([title, "TMDB-Collections", value.tmdbCollections.length ?       `Collection ${value.tmdbCollections.join(", ")} (Filmreihen mit mehreren Filmen)` : "Keine (Default entfernt)", catalogId]);
    }
          if (value.mdblist) rows.push([title, "MDBList-Listen", value.mdblist.length ? value.mdblist.join(", ") : "Keine (Default entfernt)", catalogId]);
          if (value.curated) rows.push([title, "Einzelne Filme / Serien", rcDescribeRefs(value.curated, "Keine (Default entfernt)"), catalogId]);
  }
  for (const [catalogId, refs] of Object.entries(overrides.extras || {})) {
    rows.push([rcStandardTitle(catalogId), "Einzelne Filme / Serien", rcDescribeRefs(refs, "Keine"), catalogId]);
  }
  byId("rc-override-rows").replaceChildren(...(rows.length ? rows.map(([title, kind, value, key]) => {
    const row = document.createElement("tr");
    row.append(textCell(title), textCell(kind), textCell(value));
    row.append(key === standardsTab ? rcTabButton("standards") : rcEditButton(key));
    return row;
  }) : [(() => {
    const row = document.createElement("tr");
    const cell = textCell("Keine Änderungen – es gelten die Defaults der App.");
    cell.colSpan = 4;
    row.append(cell);
    return row;
  })()]));
}

// "2 Filme (movie:1, movie:2) · 1 Serie (tv:433)": single titles, as opposed to TMDB collections.
function rcDescribeRefs(refs, empty) {
  const movies = refs.filter((ref) => String(ref).startsWith("movie:"));
  const shows = refs.filter((ref) => String(ref).startsWith("tv:"));
  const parts = [];
  if (movies.length) parts.push(`${movies.length} ${movies.length === 1 ? "Film" : "Filme"} (${movies.join(", ")})`);
  if (shows.length) parts.push(`${shows.length} ${shows.length === 1 ? "Serie" : "Serien"} (${shows.join(", ")})`);
  return parts.join(" · ") || empty;
}

function rcTabButton(tab) {
  const action = document.createElement("button");
  action.type = "button";
  action.className = "button secondary";
  action.textContent = "Bearbeiten";
  action.addEventListener("click", () => selectRcTab(tab));
  const cell = document.createElement("td");
  cell.append(action);
  return cell;
}

function renderRcFranchiseList() {
  const container = byId("rc-franchise-items");
  const items = rcItems().filter((item) => item.group === rc.group);
  container.replaceChildren(...items.map((item) => {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "rc-franchise-item";
    button.setAttribute("aria-pressed", String(rc.current === item.key));
    const changed = item.standard && rcIsChanged(item);
    button.classList.toggle("is-changed", changed);
    const note = rcElement("small");
    if (item.standard && !changed) note.append(rcElement("span", "Default", "default-badge"));
    else note.append(rcElement("span", item.standard ? "Geändert" : "Eigene", item.standard ? "changed-badge" : "custom-badge"));
    button.append(rcElement("strong", item.title), note);
    button.addEventListener("click", () => {
      stashRcDraft();
      rc.current = item.key;
      renderRcFranchiseList();
      renderRcFranchiseForm();
    });
    return button;
  }));
  const add = byId("rc-new-item");
  const addLabels = { FRANCHISE: "Neue Franchise anlegen", SERVICE: "Neuen Streamingdienst anlegen", DECADE: "Neues Jahrzehnt anlegen" };
  add.classList.toggle("hidden", !addLabels[rc.group]);
  add.textContent = addLabels[rc.group] ?? "";
  add.classList.toggle("is-active", rc.current === (rc.group === "FRANCHISE" ? rcNewKey : rcNewCollectionKey));
}

function stashRcDraft() {
  const key = rc.current;
  if (!key || byId("rc-franchise-form").classList.contains("hidden")) return;
  const draft = rc.drafts[key] ?? { tabs: {} };
  draft.title = byId("rc-f-title").value;
  draft.id = byId("rc-f-id").value;
  draft.cover = byId("rc-f-cover").value;
  draft.intro = byId("rc-f-intro").value;
  draft.region = byId("rc-f-region").value;
  draft.tmdb = [...rc.src.tmdb];
  draft.providers = [...rc.src.providers];
  draft.mdblist = [...rc.src.mdblist];
  draft.extras = byId("rc-f-extras").value;
  if (!byId("rc-f-tabs").classList.contains("hidden")) draft.tabs[rc.ftab] = byId("rc-f-text").value;
  draft.reason = byId("rc-f-reason").value;
  rc.drafts[key] = draft;
}

// "user/liste" from a pasted MDBList link or slug; empty when it is neither.
function rcNormalizeSlug(value) {
  const slug = String(value || "").trim().replace(/^https?:\/\/(www\.)?mdblist\.com\/lists\//i, "").replace(/\/+(json)?$/, "");
  return /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(slug) ? slug : "";
}

// The canonical https://trakt.tv link of a pasted Trakt list (trakt.tv/users/{user}/lists/{list} or trakt.tv/lists/{id}); empty otherwise.
function rcNormalizeTraktUrl(value) {
  try {
    const raw = String(value || "").trim();
    const url = new URL(/^https?:\/\//i.test(raw) ? raw : `https://${raw}`);
    const host = url.hostname.toLowerCase();
    if (host !== "trakt.tv" && !host.endsWith(".trakt.tv")) return "";
    const parts = url.pathname.split("/").filter(Boolean);
    const valid = (parts.length === 4 && parts[0] === "users" && parts[2] === "lists") ||
      (parts.length === 2 && parts[0] === "lists" && /^\d+$/.test(parts[1]));
    return valid ? `https://trakt.tv/${parts.join("/")}` : "";
  } catch {
    return "";
  }
}

// What an added Home row shows as its list name: the MDBList slug or the Trakt path.
function rcRowListLabel(row) {
  return row.source === "trakt" ? new URL(row.url).pathname.replace(/^\//, "") : rcNormalizeSlug(row.url) || row.url;
}

function rcListBadge(info) {
  if (!info || info.total === null) return ["Typ unbekannt", ""];
  if (info.movies && info.shows) return ["Filme + Serien", "is-movie"];
  if (info.shows) return ["Serien", "is-show"];
  if (info.movies) return ["Filme", "is-movie"];
  return ["leer", ""];
}

function rcListInfoText(info) {
  if (!info) return "Wird geladen…";
  const name = info.title ? `${info.title} · ` : "";
  if (info.total === null) return `${name}Inhalt konnte nicht gelesen werden`;
  return `${name}${info.movies} Filme, ${info.shows} Serien`;
}

async function loadRcListInfo(slugs) {
  const missing = slugs.filter((slug) => !(slug in rc.listInfo));
  if (!missing.length) return;
  try {
    const result = await api(`/admin-api/catalog-config/list-info?slugs=${encodeURIComponent(missing.join(","))}`);
    Object.assign(rc.listInfo, result.lists);
    for (const slug of missing) if (!(slug in rc.listInfo)) rc.listInfo[slug] = { title: null, movies: null, shows: null, total: null };
  } catch {
    for (const slug of missing) rc.listInfo[slug] = { title: null, movies: null, shows: null, total: null };
  }
  renderRcSourceRows();
  renderRcFranchiseTable();
  // Added Home rows show "Typ unbekannt" until the list info arrives, so they have to be drawn again (not while one is being edited).
  const newRowsBox = byId("rc-newrows");
  if (rc.newRows && newRowsBox && !newRowsBox.contains(document.activeElement)) renderRcNewRows();
  if (document.querySelector("[data-rc-row]")) refreshRcRowInfo();
}

function rcSourceRow(badgeText, badgeClass, value, placeholder, infoText, onChange, onRemove) {
  const row = rcElement("div", null, "rc-source-row");
  const input = document.createElement("input");
  input.value = value;
  input.placeholder = placeholder;
  input.autocomplete = "off";
  input.addEventListener("change", () => onChange(input.value));
  const remove = document.createElement("button");
  remove.type = "button";
  remove.className = "button secondary";
  remove.textContent = "Entfernen";
  remove.addEventListener("click", onRemove);
  row.append(rcElement("span", badgeText, `rc-badge ${badgeClass}`.trim()), input, rcElement("span", infoText, "rc-source-info"), remove);
  return row;
}

function renderRcSourceRows() {
  byId("rc-f-tmdb-rows").replaceChildren(...rc.src.tmdb.map((id, index) => rcSourceRow(
    "Collection", "is-movie", id, "TMDB-Collection-ID", "Filmreihe bei TMDB (mehrere Filme)",
    (value) => {
      const clean = String(value).trim();
      if (!/^\d{1,9}$/.test(clean)) { showToast("TMDB-Collection-ID: nur Ziffern", "warning"); renderRcSourceRows(); return; }
      rc.src.tmdb[index] = clean;
      renderRcSourceRows();
    },
    () => { rc.src.tmdb.splice(index, 1); renderRcSourceRows(); },
  )));
  byId("rc-f-provider-rows").replaceChildren(...rc.src.providers.map((id, index) => rcSourceRow(
    "Anbieter", "is-movie", id, "TMDB-Anbieter-ID", "Streaming-Anbieter bei TMDB (Filme und Serien)",
    (value) => {
      const clean = String(value).trim();
      if (!/^\d{1,9}$/.test(clean)) { showToast("TMDB-Anbieter-ID: nur Ziffern", "warning"); renderRcSourceRows(); return; }
      rc.src.providers[index] = clean;
      renderRcSourceRows();
    },
    () => { rc.src.providers.splice(index, 1); renderRcSourceRows(); },
  )));
  byId("rc-f-mdblist-rows").replaceChildren(...rc.src.mdblist.map((slug, index) => {
    const [badge, badgeClass] = rcListBadge(rc.listInfo[slug]);
    return rcSourceRow(
      badge, badgeClass, slug, "user/liste", rcListInfoText(rc.listInfo[slug]),
      (value) => {
        const clean = rcNormalizeSlug(value);
        if (!clean) { showToast("MDBList: user/liste oder ein mdblist.com-Link", "warning"); renderRcSourceRows(); return; }
        rc.src.mdblist[index] = clean;
        renderRcSourceRows();
        void loadRcListInfo([clean]);
      },
      () => { rc.src.mdblist.splice(index, 1); renderRcSourceRows(); },
    );
  }));
  void loadRcListInfo(rc.src.mdblist.filter((slug) => !(slug in rc.listInfo)));
  updateRcComposition();
}

// What the Movies and Series tab of the collection contain, from the values currently in the form.
function updateRcComposition() {
  const box = byId("rc-f-composition");
  const key = rc.current;
  const isNewFranchise = key === rcNewKey;
  const isNewCollection = key === rcNewCollectionKey;
  const item = isNewFranchise || isNewCollection ? null : rcItem(key);
  if (!item && !isNewFranchise && !isNewCollection) { box.replaceChildren(); return; }
  const group = item?.group ?? (isNewCollection ? rcNewGroup() : "FRANCHISE");
  const parts = { movie: [], series: [] };
  const franchise = item?.franchise ?? null;
  if (franchise) {
    const draft = rc.drafts[key]?.tabs ?? {};
    const count = (tab) => (draft[tab] !== undefined ? rcLineCount(draft[tab]) : franchise.tabs[tab].length);
    if (count("movie")) parts.movie.push(`${count("movie")} Filme`);
    if (count("series")) parts.series.push(`${count("series")} Serien`);
  }
  // What the app ships for this collection besides the editable lists (genre, streaming provider).
  for (const source of item?.standard?.sources ?? []) {
    const type = rcSourceType(source);
    if (type) parts[type].push(rcDescribeSource(source));
  }
  for (const id of rc.src.providers) {
    parts.movie.push(`TMDB-Streaming-Anbieter ${id}`);
    parts.series.push(`TMDB-Streaming-Anbieter ${id}`);
  }
  for (const id of rc.src.tmdb) parts.movie.push(`TMDB-Collection ${id}`);
  for (const slug of rc.src.mdblist) {
    const info = rc.listInfo[slug];
    const name = info?.title || slug;
    if (!info || info.total === null) { parts.movie.push(`Liste ${name} (Typ unbekannt)`); parts.series.push(`Liste ${name} (Typ unbekannt)`); continue; }
    if (info.movies) parts.movie.push(`Liste ${name}: ${info.movies} Filme`);
    if (info.shows) parts.series.push(`Liste ${name}: ${info.shows} Serien`);
  }
  const extras = rcList(String(byId("rc-f-extras").value).replace(/\n/g, " ")).map((ref) => ref.toLowerCase());
  const extraMovies = extras.filter((ref) => /^movie:\d+$/.test(ref));
  const extraShows = extras.filter((ref) => /^tv:\d+$/.test(ref));
  if (extraMovies.length) parts.movie.push(`${extraMovies.length === 1 ? "1 einzelner Film" : `${extraMovies.length} einzelne Filme`} (${extraMovies.join(", ")})`);
  if (extraShows.length) parts.series.push(`${extraShows.length === 1 ? "1 einzelne Serie" : `${extraShows.length} einzelne Serien`} (${extraShows.join(", ")})`);
  const line = (label, list) => {
    const row = rcElement("div");
    row.append(rcElement("strong", `${label}: `), rcElement("span", list.length ? list.join(" · ") : "nichts", list.length ? "" : "rc-composition-empty"));
    return row;
  };
  const rows = [];
  if (group !== "TV_GENRE") rows.push(line("Filme-Tab", parts.movie));
  if (group !== "MOVIE_GENRE") rows.push(line("Serien-Tab", parts.series));
  if (franchise && (franchise.tabs.timeline.length || rc.drafts[key]?.tabs?.timeline)) {
    const timeline = rc.drafts[key]?.tabs?.timeline !== undefined ? rcLineCount(rc.drafts[key].tabs.timeline) : franchise.tabs.timeline.length;
    rows.push(line("Timeline-Tab", [`${timeline} Einträge`]));
  }
  box.replaceChildren(...rows);
}

function addRcTmdb() {
  const input = byId("rc-f-tmdb-add");
  const value = input.value.trim();
  if (!/^\d{1,9}$/.test(value)) { showToast("TMDB-Collection-ID: nur Ziffern", "warning"); return; }
  if (!rc.src.tmdb.includes(value)) rc.src.tmdb.push(value);
  input.value = "";
  renderRcSourceRows();
}

function addRcProvider() {
  const input = byId("rc-f-provider-add");
  const value = input.value.trim();
  if (!/^\d{1,9}$/.test(value)) { showToast("TMDB-Anbieter-ID: nur Ziffern", "warning"); return; }
  if (!rc.src.providers.includes(value)) rc.src.providers.push(value);
  input.value = "";
  renderRcSourceRows();
}

function addRcMdblist() {
  const input = byId("rc-f-mdblist-add");
  const slug = rcNormalizeSlug(input.value);
  if (!slug) { showToast("MDBList: user/liste oder ein mdblist.com-Link", "warning"); return; }
  if (!rc.src.mdblist.includes(slug)) rc.src.mdblist.push(slug);
  input.value = "";
  renderRcSourceRows();
}

function updateRcExtrasSummary() {
  updateRcComposition();
  const refs = rcList(String(byId("rc-f-extras").value).replace(/\n/g, " "));
  const movies = refs.filter((ref) => /^movie:\d+$/i.test(ref)).length;
  const shows = refs.filter((ref) => /^tv:\d+$/i.test(ref)).length;
  const invalid = refs.length - movies - shows;
  byId("rc-f-extras-summary").textContent = refs.length
    ? `${movies} ${movies === 1 ? "Film" : "Filme"} (movie:), ${shows} ${shows === 1 ? "Serie" : "Serien"} (tv:)${invalid ? `, ${invalid} ungültig` : ""}`
    : "movie:ID = Film, tv:ID = Serie";
}

function rcCopyText(text) {
  if (navigator.clipboard?.writeText) return navigator.clipboard.writeText(text);
  const area = document.createElement("textarea");
  area.value = text;
  area.setAttribute("readonly", "");
  area.style.position = "fixed";
  area.style.opacity = "0";
  document.body.append(area);
  area.select();
  try { document.execCommand("copy"); } finally { area.remove(); }
  return Promise.resolve();
}

// Small "Kopieren" button that puts [value] on the clipboard, for the standard values shown next to the fields.
function rcCopyButton(value, label = "Kopieren") {
  const button = document.createElement("button");
  button.type = "button";
  button.className = "rc-copy";
  button.textContent = label;
  button.addEventListener("click", () => {
    void rcCopyText(String(value)).then(() => {
      button.textContent = "Kopiert";
      setTimeout(() => { button.textContent = label; }, 1500);
    }).catch(() => showToast("Kopieren nicht möglich", "warning"));
  });
  return button;
}

function rcHint(node, label, value) {
  node.replaceChildren(rcElement("span", `Default${label ? ` ${label}` : ""}`, "rc-default-label"), `: ${value || "—"}`);
  if (value) node.append(" ", rcCopyButton(value));
}

// Standard intro plus a link to the intro that is currently entered.
function updateRcIntroHint() {
  const item = rc.current === rcNewKey || rc.current === rcNewCollectionKey ? null : rcItem(rc.current);
  const standardIntro = item?.standard?.introUrl ?? "";
  const hint = byId("rc-f-intro-hint");
  if (standardIntro) rcHint(hint, "", standardIntro);
  else hint.replaceChildren();
  const current = byId("rc-f-intro").value.trim();
  if (/^https:\/\//.test(current)) {
    const link = document.createElement("a");
    link.href = current;
    link.target = "_blank";
    link.rel = "noopener noreferrer";
    link.textContent = "Aktuelles Intro ansehen";
    if (standardIntro) hint.append(" · ");
    hint.append(link);
  }
}

function renderRcFranchiseForm() {
  const key = rc.current;
  const isNewFranchise = key === rcNewKey;
  const isNewCollection = key === rcNewCollectionKey;
  const isNew = isNewFranchise || isNewCollection;
  const item = isNew ? null : rcItem(key);
  const form = byId("rc-franchise-form");
  form.classList.toggle("hidden", !isNew && !item);
  if (!isNew && !item) return;
  const standard = item?.standard ?? null;
  const franchise = item?.franchise ?? null;
  const added = item?.added ?? null;
  const isAddedForm = isNewCollection || Boolean(added);
  const custom = isNew || !standard;
  const group = item?.group ?? (isNewCollection ? rcNewGroup() : "FRANCHISE");
  const isFranchiseGroup = group === "FRANCHISE";
  const genre = rcIsGenreGroup(group);
  const hasTabs = isNewFranchise || Boolean(franchise);
  const draft = rc.drafts[key] ?? { tabs: {} };
  const effective = item ? rcEffective(item) : { title: "", cover: "", intro: "", region: "US", tmdb: [], providers: [], mdblist: [], extras: [] };

  byId("rc-f-heading").textContent = isNewFranchise ? "Neue Franchise" : isNewCollection ? (group === "DECADE" ? "Neues Jahrzehnt" : "Neuer Streamingdienst") : item.title;
  const shownTitle = standard ? (effective.title || (genre ? "" : standard.title)) : effective.title;
  byId("rc-f-title").value = draft.title ?? shownTitle;
  byId("rc-f-id").value = draft.id ?? franchise?.id ?? added?.id ?? "";
  byId("rc-f-cover").value = draft.cover ?? effective.cover;
  byId("rc-f-intro").value = draft.intro ?? effective.intro;
  byId("rc-f-region").value = draft.region ?? effective.region;
  rc.src = {
    tmdb: [...(draft.tmdb ?? effective.tmdb)],
    providers: [...(draft.providers ?? effective.providers)],
    mdblist: [...(draft.mdblist ?? effective.mdblist)],
  };
  byId("rc-f-extras").value = draft.extras ?? effective.extras.join("\n");
  renderRcSourceRows();
  updateRcExtrasSummary();
  byId("rc-f-reason").value = draft.reason ?? "";
  byId("rc-f-id").disabled = !isNew;
  byId("rc-f-id").closest("label").classList.toggle("hidden", !custom);
  byId("rc-f-region-field").classList.toggle("hidden", !(isAddedForm && group === "SERVICE"));
  byId("rc-f-intro-field").classList.toggle("hidden", !(group === "SERVICE" || Boolean(standard?.introUrl)));
  byId("rc-f-intro-hint").classList.toggle("hidden", byId("rc-f-intro-field").classList.contains("hidden"));
  byId("rc-f-tmdb-field").classList.toggle("hidden", !isFranchiseGroup);
  byId("rc-f-tmdb-hint").classList.toggle("hidden", !isFranchiseGroup);
  byId("rc-f-provider-field").classList.toggle("hidden", !(isAddedForm && group === "SERVICE"));
  for (const id of ["rc-f-extras-field", "rc-f-extras-summary", "rc-f-extras-hint"]) {
    byId(id).classList.toggle("hidden", !(isFranchiseGroup && standard));
  }
  byId("rc-f-tabs").classList.toggle("hidden", !hasTabs);

  const genreNote = byId("rc-f-genre-note");
  genreNote.classList.toggle("hidden", !genre);
  genreNote.textContent = genre
    ? "Ohne Eintrag lädt die App Name und Cover dieses Genres automatisch von der Vodwisharr-API " +
      "(TMDB-Hintergrundbild mit Farbfilter, Name in der App-Sprache). Ein Name oder Cover hier gilt für alle Geräte und ersetzt die API-Werte."
    : "";
  if (standard) {
    rcHint(byId("rc-f-title-hint"), genre ? "(Ersatzname, falls die API nicht antwortet)" : "", standard.title);
    rcHint(byId("rc-f-cover-hint"), genre ? "(Ersatz-Cover, falls die API nicht antwortet)" : "", standard.coverUrl);
    rcHint(byId("rc-f-tmdb-hint"), "", standard.tmdbCollections.join(", "));
    rcHint(byId("rc-f-mdblist-hint"), "", standard.mdblist.join(", "));
    rcHint(byId("rc-f-extras-hint"), "", (standard.curated ?? []).join(", "));
    const other = standard.sources.filter((source) => !/^(mdblist|tmdbCollection):/.test(source) && !source.startsWith("curated@"));
    const otherNode = byId("rc-f-other");
    otherNode.replaceChildren(other.length ? `Weitere Quellen der App (nicht änderbar): ${other.map(rcDescribeSource).join(" · ")}` : "");
    if (other.length && standard.providers?.length) otherNode.append(" ", rcCopyButton(standard.providers.join(", "), "Anbieter-IDs kopieren"));
  } else {
    byId("rc-f-title-hint").replaceChildren();
    byId("rc-f-cover-hint").textContent = "Ohne Cover erscheint die Collection ohne Bild.";
    byId("rc-f-tmdb-hint").replaceChildren();
    byId("rc-f-mdblist-hint").replaceChildren();
    byId("rc-f-other").replaceChildren();
    byId("rc-f-extras-hint").replaceChildren();
  }
  updateRcIntroHint();
  const preview = byId("rc-f-cover-preview");
  const coverValue = byId("rc-f-cover").value.trim();
  preview.classList.toggle("hidden", !/^https:\/\//.test(coverValue));
  if (/^https:\/\//.test(coverValue)) preview.src = coverValue;

  if (hasTabs) {
    byId("rc-f-text").value = draft.tabs[rc.ftab] ?? rcEntriesToText(franchise?.tabs[rc.ftab]);
    byId("rc-f-tab-help").textContent = rcTabHelp[rc.ftab];
    byId("rc-f-count").textContent = `${rcLineCount(byId("rc-f-text").value)} Einträge in diesem Tab`;
  }
  const changed = item ? rcIsChanged(item) : false;
  const stateNode = byId("rc-f-state");
  stateNode.textContent = isNewFranchise
    ? "Wird nach dem Speichern für alle Geräte als Collection in der Franchise-Reihe angezeigt."
    : isNewCollection
      ? group === "DECADE" ? "Wird nach dem Speichern für alle Geräte als Collection in der Jahrzehnte-Reihe angezeigt." : "Wird nach dem Speichern für alle Geräte als Collection in der Streamingdienste-Reihe angezeigt."
      : standard
        ? (changed ? "Weicht vom Default der App ab." : "Entspricht dem Default der App.")
        : added
          ? (group === "DECADE" ? "Eigenes Jahrzehnt, gilt für alle Geräte." : "Eigener Streamingdienst, gilt für alle Geräte.")
          : `Eigene Franchise (Stand ${franchise.revision}, gespeichert ${formatDate(franchise.updatedAt)}).`;
  if (standard && !isNewFranchise && !isNewCollection) {
    stateNode.prepend(rcElement("span", changed ? "Geändert" : "Default", changed ? "changed-badge" : "default-badge"), " ");
  }
  byId("rc-f-reset").classList.toggle("hidden", !standard);
  byId("rc-f-reset").disabled = !changed;
  byId("rc-f-delete").classList.toggle("hidden", isNew || Boolean(standard));
  byId("rc-f-delete").textContent = added ? (group === "DECADE" ? "Jahrzehnt löschen" : "Dienst löschen") : "Franchise löschen";
  document.querySelectorAll("[data-rc-ftab]").forEach((button) => {
    button.setAttribute("aria-pressed", String(button.dataset.rcFtab === rc.ftab));
  });
  setMessage(byId("rc-f-message"), "");
}

function rcTabsFromDraft(draft, franchise) {
  const tabs = {};
  for (const tab of rcTabs) {
    tabs[tab] = draft.tabs[tab] === undefined ? (franchise?.tabs[tab] ?? []) : rcTextToEntries(draft.tabs[tab], tab);
  }
  return tabs;
}

function rcNumbers(values, label) {
  return rcList((values ?? []).join(",")).map((value) => {
    if (!/^\d{1,9}$/.test(value)) throw new Error(`„${value}“ ist keine gültige ${label}`);
    return Number(value);
  });
}

async function saveRcFranchise(event) {
  event.preventDefault();
  const message = byId("rc-f-message");
  stashRcDraft();
  const key = rc.current;
  const isNewFranchise = key === rcNewKey;
  const isNewCollection = key === rcNewCollectionKey;
  const isNew = isNewFranchise || isNewCollection;
  const item = isNew ? null : rcItem(key);
  const draft = rc.drafts[key] ?? { tabs: {} };
  const reason = byId("rc-f-reason").value;
  try {
    const cover = String(draft.cover ?? "").trim();
    const intro = String(draft.intro ?? "").trim();
    const title = String(draft.title ?? "").trim();
    const mdblist = (draft.mdblist ?? []).map(rcNormalizeSlug).filter(Boolean);
    const tmdbIds = rcNumbers(draft.tmdb, "TMDB-Collection-ID");
    if (isNewCollection || item?.added) {
      const group = item?.group ?? rcNewGroup();
      const id = isNewCollection ? String(draft.id || "").trim().toLowerCase() : item.added.id;
      const overrides = structuredClone(rc.data.overrides);
      const entry = {
        id, group, title, coverUrl: cover, introUrl: group === "SERVICE" ? intro : "",
        providers: group === "SERVICE" ? rcNumbers(draft.providers, "TMDB-Anbieter-ID") : [],
        mdblist, region: String(draft.region || "US").trim().toUpperCase(),
      };
      const list = overrides.newCollections ?? [];
      const at = list.findIndex((entryItem) => entryItem.id === id && entryItem.group === group);
      if (at >= 0) list[at] = entry; else list.push(entry);
      overrides.newCollections = list;
      setMessage(message, "Wird gespeichert…", "info");
      await api("/admin-api/catalog-config/overrides", { method: "PUT", body: JSON.stringify({ ...overrides, reason }) });
      delete rc.drafts[key];
      rc.group = group;
      byId("rc-group-filter").value = group;
      byId("rc-group-filter").dispatchEvent(new Event("sync-cards"));
      rc.current = `added:${group}:${id}`;
    } else if (!item?.standard) {
      const id = isNew ? String(draft.id || "").trim().toLowerCase() : item.franchise.id;
      setMessage(message, "Wird gespeichert…", "info");
      const saved = (await api(`/admin-api/catalog-config/franchises/${encodeURIComponent(id)}`, {
        method: "PUT",
        body: JSON.stringify({
          title, coverUrl: cover, tmdbCollections: tmdbIds,
          mdblist, tabs: rcTabsFromDraft(draft, item?.franchise), reason,
        }),
      })).franchise;
      delete rc.drafts[key];
      rc.current = `custom:${saved.id}`;
    } else {
      const standard = item.standard;
      const overrides = structuredClone(rc.data.overrides);
      for (const name of ["covers", "intros", "titles", "sources", "extras", "rows"]) overrides[name] ??= {};
      // Empty fields mean "keep the app's own"; values equal to the app's own are dropped by the backend.
      if (cover) overrides.covers[standard.id] = cover; else delete overrides.covers[standard.id];
      if (intro) overrides.intros[standard.id] = intro; else delete overrides.intros[standard.id];
      if (title && title !== standard.title) overrides.titles[standard.id] = title; else delete overrides.titles[standard.id];
      const sources = {};
      if (mdblist.length) sources.mdblist = mdblist;
      if (item.group === "FRANCHISE") {
        if (tmdbIds.length) sources.tmdbCollections = tmdbIds;
        // The field holds all fixed titles; it only counts as a change when it differs from what the app ships.
        const fixed = [...new Set(rcList(String(draft.extras ?? "").replace(/\n/g, " ")).map((ref) => ref.toLowerCase()))];
        const shipped = standard.curated ?? [];
        if (fixed.join() !== shipped.join()) sources.curated = fixed;
        delete overrides.extras[standard.id];
      }
      if (Object.keys(sources).length) overrides.sources[standard.id] = sources; else delete overrides.sources[standard.id];
      setMessage(message, "Wird gespeichert…", "info");
      if (item.franchise && Object.keys(draft.tabs).length) {
        await api(`/admin-api/catalog-config/franchises/${encodeURIComponent(item.franchise.id)}`, {
          method: "PUT", body: JSON.stringify({ tabs: rcTabsFromDraft(draft, item.franchise), reason }),
        });
      }
      await api("/admin-api/catalog-config/overrides", { method: "PUT", body: JSON.stringify({ ...overrides, reason }) });
      delete rc.drafts[key];
    }
    await loadCatalogConfig();
    reportResult(byId("rc-f-message"), "Gespeichert und protokolliert. Die Geräte laden die Änderung innerhalb von ca. 15 Minuten.");
  } catch (error) {
    reportResult(message, error.message, "error");
  }
}

async function removeRcFranchise() {
  const item = rcItem(rc.current);
  if (!item) return;
  const reason = byId("rc-f-reason").value;
  const confirmed = item.standard
    ? await confirmAction({
      title: "Auf Default zurücksetzen",
      message: `„${item.title}“ auf den Default der App zurücksetzen? Deine Änderungen gehen verloren.`,
      confirmLabel: "Zurücksetzen",
      danger: true,
    })
    : await confirmDeletion({
      title: `„${item.title}“ löschen`,
      message: `„${item.title}“ wird gelöscht und verschwindet aus allen Apps.`,
    });
  if (!confirmed) return;
  const message = byId("rc-f-message");
  try {
    if (item.added) {
      const overrides = structuredClone(rc.data.overrides);
      overrides.newCollections = (overrides.newCollections ?? []).filter((entry) => !(entry.id === item.added.id && entry.group === item.added.group));
      await api("/admin-api/catalog-config/overrides", { method: "PUT", body: JSON.stringify({ ...overrides, reason }) });
      rc.current = null;
    } else if (item.standard) {
      const overrides = structuredClone(rc.data.overrides);
      for (const name of ["covers", "intros", "titles", "sources", "extras"]) delete overrides[name]?.[item.standard.id];
      await api("/admin-api/catalog-config/overrides", { method: "PUT", body: JSON.stringify({ ...overrides, reason }) });
      if (item.franchise?.custom) {
        await api(`/admin-api/catalog-config/franchises/${encodeURIComponent(item.franchise.id)}`, {
          method: "DELETE", body: JSON.stringify({ reason }),
        });
      }
    } else {
      await api(`/admin-api/catalog-config/franchises/${encodeURIComponent(item.franchise.id)}`, {
        method: "DELETE", body: JSON.stringify({ reason }),
      });
      rc.current = null;
    }
    delete rc.drafts[item.key];
    await loadCatalogConfig();
    reportResult(byId("rc-f-message"), item.standard ? "Zurückgesetzt und protokolliert." : "Gelöscht und protokolliert.");
  } catch (error) {
    reportResult(message, error.message, "error");
  }
}


function rcRowIdFor(title) {
  return String(title).toLowerCase().normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "").slice(0, 40);
}

function renderRcStandards() {
  const { standards, overrides } = rc.data;
  rc.newRows = (overrides.newRows || []).map((row) => ({ ...row }));
  const rows = standards.filter((item) => item.kind === "STANDARD" || item.kind === "COLLECTION_RAIL");
  const hidden = new Set(overrides.hidden || []);
  const isListRow = (item) => item.kind === "STANDARD" && String(item.sourceUrl).includes("mdblist.com/lists/");
  const sections = [
    ["Reihen mit MDBList-Liste", "Der Schalter blendet die Reihe auf allen Geräten ein oder aus. Im Feld steht die Liste, die gerade gilt.", rows.filter(isListRow)],
    ["Reihen mit Collections", "Der Inhalt dieser Reihen (Streamingdienste, Franchises, Jahrzehnte, Genres) wird im Tab „Collections“ gepflegt. Hier nur ein- oder ausblenden.", rows.filter((item) => item.kind === "COLLECTION_RAIL")],
    ["Persönliche Reihen", "Kommen aus dem Verlauf und den Favoriten des Nutzers, nicht aus einer Liste.", rows.filter((item) => !isListRow(item) && item.kind !== "COLLECTION_RAIL")],
  ];
  const lines = (items) => items.map((item) => {
    const line = rcElement("div", null, "rc-list-row");
    const text = rcElement("label", null, "rc-list-label rc-row-check");
    const check = document.createElement("input");
    check.type = "checkbox";
    check.className = "rc-switch";
    check.setAttribute("role", "switch");
    check.setAttribute("aria-label", item.title);
    check.checked = !hidden.has(item.id);
    check.dataset.rcShow = item.id;
    text.append(check, rcElement("strong", item.title));
    line.append(text);
    if (isListRow(item)) {
      const field = rcElement("div", null, "rc-list-field");
      const input = document.createElement("input");
      input.value = overrides.rows?.[item.id] ?? item.sourceUrl;
      input.placeholder = item.sourceUrl;
      input.autocomplete = "off";
      input.maxLength = 300;
      input.dataset.rcRow = item.id;
      input.dataset.rcDefault = item.sourceUrl;
      const info = rcElement("span", "", "rc-source-info");
      info.dataset.rcInfo = item.id;
      const reset = document.createElement("button");
      reset.type = "button";
      reset.className = "button secondary rc-reset";
      reset.textContent = "Default";
      reset.addEventListener("click", () => { input.value = item.sourceUrl; refreshRcRowInfo(); });
      input.addEventListener("input", refreshRcRowInfo);
      input.addEventListener("change", refreshRcRowInfo);
      const wrap = rcElement("div", null, "rc-list-input");
      wrap.append(input, reset, rcCopyButton(item.sourceUrl, "Default kopieren"));
      field.append(wrap, info);
      line.append(field);
    }
    return line;
  });
  byId("rc-rows").replaceChildren(...sections.filter(([, , items]) => items.length).map(([title, help, items]) => {
    const section = rcElement("section", null, "rc-list-section");
    section.append(rcElement("h4", title), rcElement("p", help, "rc-hint"), ...lines(items));
    return section;
  }));
  refreshRcRowInfo();
  renderRcNewRows();
  byId("rc-nr-after").replaceChildren(
    new Option("Am Ende", ""),
    ...rows.filter((item) => item.kind === "STANDARD").map((item) => new Option(`nach „${item.title}“`, item.id)),
  );
}

// Status line under each list field: standard or changed, plus what the current list contains.
function refreshRcRowInfo() {
  const missing = [];
  document.querySelectorAll("[data-rc-row]").forEach((input) => {
    const slug = rcNormalizeSlug(input.value);
    const changed = input.value.trim() !== input.dataset.rcDefault;
    const info = rcListInfoText(slug ? rc.listInfo[slug] : { title: null, movies: null, shows: null, total: null });
    if (slug && !(slug in rc.listInfo)) missing.push(slug);
    const node = document.querySelector(`[data-rc-info="${input.dataset.rcRow}"]`);
    const state = rcElement("span", changed ? "Geändert" : "Default", changed ? "changed-badge" : "default-badge");
    node.replaceChildren(state, ` · ${slug ? info : "keine gültige MDBList-Liste"}`);
    node.classList.toggle("is-changed", changed);
    input.closest(".rc-list-input").querySelector(".rc-reset").classList.toggle("hidden", !changed);
  });
  if (missing.length) void loadRcListInfo([...new Set(missing)]);
}

function renderRcNewRows() {
  byId("rc-newrows").replaceChildren(...rc.newRows.map((row, index) => {
    const isTrakt = row.source === "trakt";
    const slug = isTrakt ? "" : rcNormalizeSlug(row.url);
    const [badge, badgeClass] = isTrakt ? ["Trakt", ""] : rcListBadge(rc.listInfo[slug]);
    const line = rcElement("div", null, "rc-newrow");
    const title = document.createElement("input");
    title.value = row.title;
    title.maxLength = 60;
    title.addEventListener("change", () => { row.title = title.value.trim(); });
    const url = document.createElement("input");
    url.value = row.url;
    url.addEventListener("change", () => {
      if (isTrakt) {
        const clean = rcNormalizeTraktUrl(url.value);
        if (!clean) { showToast("Trakt: ein Link wie trakt.tv/users/name/lists/liste", "warning"); renderRcNewRows(); return; }
        row.url = clean;
      } else {
        const clean = rcNormalizeSlug(url.value);
        if (!clean) { showToast("MDBList: user/liste oder ein mdblist.com-Link", "warning"); renderRcNewRows(); return; }
        row.url = `https://mdblist.com/lists/${clean}`;
      }
      renderRcNewRows();
    });
    const remove = document.createElement("button");
    remove.type = "button";
    remove.className = "button secondary";
    remove.textContent = "Entfernen";
    remove.addEventListener("click", () => { rc.newRows.splice(index, 1); renderRcNewRows(); });
    const anchor = rcStandard(row.after)?.title ?? rc.newRows.find((other) => other.id === row.after)?.title;
    const position = row.after && anchor ? `nach ${anchor}` : "am Ende";
    const info = isTrakt ? "Filme und Serien der Trakt-Liste" : rcListInfoText(rc.listInfo[slug]);
    line.append(
      rcElement("span", badge, `rc-badge ${badgeClass}`.trim()), title, url,
      rcElement("span", `${info} · ${position}`, "rc-source-info"), remove,
    );
    return line;
  }));
  void loadRcListInfo(rc.newRows.filter((row) => row.source !== "trakt").map((row) => rcNormalizeSlug(row.url)).filter(Boolean).filter((slug) => !(slug in rc.listInfo)));
}

function addRcNewRow() {
  const title = byId("rc-nr-title").value.trim();
  const source = byId("rc-nr-source").value === "trakt" ? "trakt" : "mdblist";
  const slug = source === "mdblist" ? rcNormalizeSlug(byId("rc-nr-url").value) : "";
  const traktUrl = source === "trakt" ? rcNormalizeTraktUrl(byId("rc-nr-url").value) : "";
  if (title.length < 2) { showToast("Titel: mindestens 2 Zeichen", "warning"); return; }
  if (source === "mdblist" && !slug) { showToast("MDBList: user/liste oder ein mdblist.com-Link", "warning"); return; }
  if (source === "trakt" && !traktUrl) { showToast("Trakt: ein Link wie trakt.tv/users/name/lists/liste", "warning"); return; }
  let id = rcRowIdFor(title);
  if (id.length < 3) id = `${id}-reihe`.replace(/^-/, "");
  const base = id;
  for (let n = 2; rc.newRows.some((row) => row.id === id); n += 1) id = `${base}-${n}`;
  rc.newRows.push({
    id, title, source,
    url: source === "trakt" ? traktUrl : `https://mdblist.com/lists/${slug}`,
    mediaType: source === "mdblist" ? byId("rc-nr-type").value : "",
    after: byId("rc-nr-after").value,
  });
  for (const field of ["rc-nr-title", "rc-nr-url"]) byId(field).value = "";
  renderRcNewRows();
}

// The form follows the chosen source: Trakt lists hold movies and shows together, so the type choice goes away.
function updateRcNewRowSource() {
  const trakt = byId("rc-nr-source").value === "trakt";
  byId("rc-nr-url-label").textContent = trakt ? "Trakt-Liste" : "MDBList-Liste";
  byId("rc-nr-url").placeholder = trakt
    ? "https://trakt.tv/users/name/lists/liste"
    : "user/liste oder https://mdblist.com/lists/user/liste";
  byId("rc-nr-type-field").classList.toggle("hidden", trakt);
  byId("rc-newrow-form").classList.toggle("is-trakt", trakt);
}

async function saveRcStandards(event) {
  event.preventDefault();
  const message = byId("rc-s-message");
  try {
    const rows = {};
    document.querySelectorAll("[data-rc-row]").forEach((input) => {
      const value = input.value.trim();
      if (value && value !== input.dataset.rcDefault) rows[input.dataset.rcRow] = value;
    });
    const hidden = [...document.querySelectorAll("[data-rc-show]")].filter((box) => !box.checked).map((box) => box.dataset.rcShow);
    const newRows = rc.newRows.map((row) => ({ id: row.id, title: row.title, url: row.url, mediaType: row.mediaType || "", after: row.after || "", source: row.source || "mdblist" }));
    setMessage(message, "Wird gespeichert…", "info");
    await api("/admin-api/catalog-config/overrides", {
      method: "PUT",
      body: JSON.stringify({ ...rc.data.overrides, rows, hidden, newRows, reason: byId("rc-s-reason").value }),
    });
    await loadCatalogConfig();
    reportResult(byId("rc-s-message"), "Gespeichert und protokolliert. Die Geräte laden die Änderung innerhalb von ca. 15 Minuten.");
  } catch (error) {
    reportResult(message, error.message, "error");
  }
}

document.querySelectorAll("[data-rc-tab]").forEach((button) => {
  button.addEventListener("click", () => selectRcTab(button.dataset.rcTab));
});
document.querySelectorAll("[data-rc-ftab]").forEach((button) => {
  button.addEventListener("click", () => {
    stashRcDraft();
    rc.ftab = button.dataset.rcFtab;
    renderRcFranchiseForm();
  });
});
byId("rc-group-filter").addEventListener("change", () => {
  stashRcDraft();
  rc.group = byId("rc-group-filter").value;
  rc.current = rcItems().find((item) => item.group === rc.group)?.key ?? null;
  renderRcFranchiseList();
  renderRcFranchiseForm();
});
// One button whose action follows the chosen area: new franchise, streaming service or decade (genres have no "new").
byId("rc-new-item").addEventListener("click", () => {
  stashRcDraft();
  rc.current = rc.group === "FRANCHISE" ? rcNewKey : rcNewCollectionKey;
  rc.ftab = "movie";
  renderRcFranchiseList();
  renderRcFranchiseForm();
});
byId("rc-f-extras").addEventListener("input", updateRcExtrasSummary);
byId("rc-f-tmdb-add-btn").addEventListener("click", addRcTmdb);
byId("rc-f-provider-add-btn").addEventListener("click", addRcProvider);
byId("rc-f-mdblist-add-btn").addEventListener("click", addRcMdblist);
byId("rc-f-intro").addEventListener("input", updateRcIntroHint);
for (const [id, handler] of [["rc-f-tmdb-add", addRcTmdb], ["rc-f-provider-add", addRcProvider], ["rc-f-mdblist-add", addRcMdblist]]) {
  byId(id).addEventListener("keydown", (event) => {
    if (event.key === "Enter") { event.preventDefault(); handler(); }
  });
}
byId("rc-f-text").addEventListener("input", () => {
  byId("rc-f-count").textContent = `${rcLineCount(byId("rc-f-text").value)} Einträge in diesem Tab`;
});
byId("rc-f-cover").addEventListener("change", () => {
  const value = byId("rc-f-cover").value.trim();
  const preview = byId("rc-f-cover-preview");
  preview.classList.toggle("hidden", !/^https:\/\//.test(value));
  if (/^https:\/\//.test(value)) preview.src = value;
});
byId("rc-franchise-form").addEventListener("submit", saveRcFranchise);
byId("rc-f-reset").addEventListener("click", removeRcFranchise);
byId("rc-f-delete").addEventListener("click", removeRcFranchise);
byId("rc-standards-form").addEventListener("submit", saveRcStandards);
byId("rc-nr-add").addEventListener("click", addRcNewRow);
byId("rc-nr-source").addEventListener("change", updateRcNewRowSource);

// Only what ships with the app is listed; add-ons, playlists and catalogs users installed themselves stay out.
const appOwnedAddonIds = new Set(["opensubtitles"]);
const appOwnedPlaylistIds = new Set(["streamnet_tv"]);

function isAppOwnedItem(item) {
  if (item.sourceType !== undefined) return item.sourceType === "PREINSTALLED";
  return appOwnedAddonIds.has(item.id) || appOwnedPlaylistIds.has(item.id);
}

function closeGlobalForm() {
  if (rcAccountTabs[rc.tab] in rcInventories) byId("global-form").classList.add("hidden");
}
byId("global-form-close").addEventListener("click", closeGlobalForm);

function updateGlobalFields() {
  const operation = byId("global-operation").value;
  const category = globalOperationCategory(operation);
  const descriptions = {
    playlists: ["Playlist-Einstellungen", "StreamNet TV (und bei Bedarf M3U/Xtream) bei bestehenden Accounts verwalten."],
    addons: ["Add-on-Einstellungen", "Add-ons der App und ihre Zuordnung zu bestehenden Profilen verwalten."],
    catalogs: ["Katalog-Einstellungen", "Kataloge der App bei bestehenden Accounts verwalten."],
  };
  byId("global-settings-title").textContent = descriptions[category][0];
  byId("global-category-description").textContent = descriptions[category][1];
  byId("global-action-summary").textContent = byId("global-operation").selectedOptions[0].textContent;
  byId("global-action-summary").classList.toggle("is-destructive", /^(delete|clear|remove)_/.test(operation));
  const noSettings = byId("global-no-settings");
  noSettings.dataset.defaultText ??= noSettings.textContent;
  noSettings.textContent = operation === "remove_obsolete_catalogs"
    ? "Entfernt aus allen Accounts Netzwerk-, Studio- und Featured-Collections (collection_network_*, collection_studio_*, collection_featured_*) " +
      "sowie die ersetzte Liste kingkearney/dc-universe aus Collections, die noch eine andere Liste haben. " +
      "Die aktuelle App liefert diese Einträge nicht mehr aus und verwirft sie selbst; alle anderen Kataloge, " +
      "Titel und Einstellungen bleiben unverändert. Prüfe die Anzahl in der Vorschau."
    : noSettings.dataset.defaultText;
  const needsTarget = /^(edit|delete|rename|set)_/.test(operation) || operation === "change_xtream_host" ||
    operation === "clear_catalog_source";
  const editsData = /^(add|edit)_/.test(operation);
  const isAddon = operation.endsWith("addon") || operation === "clear_addons";
  const isCatalog = operation.includes("catalog");
  byId("global-target-field").classList.toggle("hidden", !needsTarget);
  byId("global-target").required = needsTarget;
  byId("global-target").disabled = !needsTarget;
  for (const [kind, active] of [["addon", editsData && isAddon], ["playlist", editsData && !isAddon && !isCatalog]]) {
    const fields = byId(`global-${kind}-fields`);
    fields.classList.toggle("hidden", !active);
    fields.querySelectorAll("input").forEach((input) => { input.disabled = !active; });
  }
  const hostOnly = operation === "change_xtream_host";
  byId("global-no-settings").classList.toggle("hidden",
    editsData || hostOnly || operation === "rename_catalog" || operation === "set_catalog_enabled");
  byId("global-host-fields").classList.toggle("hidden", !hostOnly);
  byId("global-host-url").disabled = !hostOnly;
  byId("global-host-url").required = hostOnly;
  updateGlobalPlaylistFields();
  updateGlobalCatalogFields();
  byId("global-addon-url").required = editsData && isAddon;
  const select = byId("global-target");
  const previous = select.value;
  select.replaceChildren();
  const items = (state.global?.[isCatalog ? "catalogs" : isAddon ? "addons" : "playlists"] || []).filter(isAppOwnedItem);
  const defaultItems = defaultCatalogTargets(operation);
  const placeholder = document.createElement("option");
  placeholder.value = "";
  placeholder.textContent = (defaultItems || items).length ? "Eintrag auswählen" : "Keine Einträge vorhanden";
  select.append(placeholder);
  const groups = new Map();
  for (const item of defaultItems || items) {
    const option = document.createElement("option");
    option.value = item.id;
    option.textContent = item.label || `${item.name} · ${item.accountCount} Account(s) · ${item.id}`;
    let parent = select;
    if (item.group) {
      if (!groups.has(item.group)) {
        const optgroup = document.createElement("optgroup");
        optgroup.label = item.group;
        groups.set(item.group, optgroup);
        select.append(optgroup);
      }
      parent = groups.get(item.group);
    }
    parent.append(option);
  }
  if ((defaultItems || items).some((item) => item.id === previous)) select.value = previous;
  renderTargetDetails(defaultItems);
}

// Targets of the bundled-list operations: one entry per editable list (home row URL or collection slug).
function shortMdblistValue(value) {
  return String(value).replace(/^https?:\/\/(www\.)?mdblist\.com\/lists\//i, "");
}

async function loadMdblistTitles() {
  const slugs = new Set();
  for (const catalog of state.defaultCatalogs || []) {
    for (const source of catalog.sources) {
      if (source.key.startsWith("addon:")) continue;
      for (const variant of source.variants) slugs.add(shortMdblistValue(variant.value));
    }
  }
  state.mdblistTitles = state.mdblistTitles || {};
  const missing = [...slugs].filter((slug) => !(slug in state.mdblistTitles));
  if (!missing.length) return;
  try {
    for (let index = 0; index < missing.length; index += 30) {
      const batch = missing.slice(index, index + 30);
      const result = await api(`/admin-api/global/mdblist-titles?slugs=${encodeURIComponent(batch.join(","))}`);
      Object.assign(state.mdblistTitles, result.titles);
    }
    updateGlobalFields();
  } catch {
    // Titles are a convenience; the lists stay usable without them.
  }
}

// Targets of "reset old swaps": the catalogs that still carry a list swapped per account.
function defaultCatalogTargets(operation) {
  if (operation !== "clear_catalog_source") return null;
  const targets = [];
  for (const catalog of state.defaultCatalogs || []) {
    const source = catalog.sources[0];
    const extras = (catalog.extraRefs || []).map(({ ref, accounts }) => ({ value: ref, accounts }));
    if (!source && !extras.length) continue;
    targets.push({
      id: catalog.id,
      label: `${catalog.title} · ${catalog.id}`,
      group: "Standard-Listen",
      details: source
        ? { title: catalog.title, id: catalog.id, label: source.label, variants: source.variants }
        : { title: catalog.title, id: catalog.id, label: "Ergänzte Titel", note: "Pro Account ergänzte Titel:", variants: extras },
    });
  }
  return targets;
}

function renderTargetDetails(targets) {
  const panel = byId("global-target-details");
  panel.replaceChildren();
  const selected = (targets || []).find((target) => target.id === byId("global-target").value);
  panel.classList.toggle("hidden", !selected);
  if (!selected) return;
  const { details } = selected;
  const heading = document.createElement("strong");
  heading.textContent = `${details.title} · ${details.id}`;
  const note = document.createElement("span");
  note.textContent = details.note || (details.variants.length > 1
    ? `${details.label}: In den Accounts kommen ${details.variants.length} verschiedene Werte vor (meist ältere App-Versionen). Die Änderung ersetzt alle.`
    : `${details.label}: In allen betroffenen Accounts gleich.`);
  const list = document.createElement("ul");
  list.className = "target-detail-list";
  for (const variant of details.variants) {
    const item = document.createElement("li");
    const value = document.createElement("code");
    const slug = shortMdblistValue(variant.value);
    value.textContent = state.mdblistTitles?.[slug] ? `${state.mdblistTitles[slug]} · ${variant.value}` : variant.value;
    const count = document.createElement("span");
    count.textContent = `${variant.accounts} Account${variant.accounts === 1 ? "" : "s"}`;
    item.append(value, count);
    list.append(item);
  }
  panel.append(heading, note, list);
}

function updateGlobalCatalogFields() {
  const operation = byId("global-operation").value;
  const adding = operation === "add_catalog";
  const renaming = operation === "rename_catalog";
  const settingEnabled = operation === "set_catalog_enabled";
  const clearing = operation === "clear_catalog_source";
  byId("global-catalog-fields").classList.toggle("hidden", !adding && !renaming && !settingEnabled && !clearing);
  byId("global-catalog-source-note").classList.toggle("hidden", !clearing);
  const type = byId("global-catalog-type").value;
  const template = type === "PREINSTALLED" || type === "ADDON";
  for (const [id, visible] of [
    ["type", adding], ["template", adding && template], ["url", adding && !template],
    ["title", adding || renaming], ["enabled", adding || settingEnabled],
  ]) {
    byId(`global-catalog-${id}-field`).classList.toggle("hidden", !visible);
    byId(`global-catalog-${id}`).disabled = !visible;
  }
  byId("global-catalog-title").required = renaming || (adding && !template);
  byId("global-catalog-url").required = adding && !template;
  byId("global-catalog-template").required = adding && template;
  const select = byId("global-catalog-template");
  const previous = select.value;
  select.replaceChildren();
  const empty = document.createElement("option");
  empty.value = "";
  empty.textContent = "Vorlage auswählen";
  select.append(empty);
  for (const item of state.global?.catalogs || []) {
    if (item.sourceType !== type) continue;
    const option = document.createElement("option");
    option.value = item.id;
    option.textContent = `${item.name} · ${item.id}`;
    select.append(option);
  }
  if ([...select.options].some((option) => option.value === previous)) select.value = previous;
}

function updateGlobalPlaylistFields() {
  const active = /^(add|edit)_playlist$/.test(byId("global-operation").value);
  const type = byId("global-playlist-type");
  type.disabled = !active;
  const xtream = type.value !== "m3u";
  byId("global-m3u-fields").classList.toggle("hidden", xtream);
  byId("global-xtream-fields").classList.toggle("hidden", !xtream);
  for (const id of ["global-playlist-url", "global-playlist-epg"]) {
    byId(id).disabled = !active || xtream;
  }
  byId("global-playlist-url").required = active && !xtream;
  for (const id of ["global-xtream-host", "global-xtream-user", "global-xtream-password"]) {
    byId(id).disabled = !active || !xtream;
    byId(id).required = active && xtream;
  }
  byId("global-playlist-name").disabled = !active || type.value === "streamnet_tv";
}

async function submitGlobalMutation(event) {
  event.preventDefault();
  const button = event.target.querySelector('button[type="submit"]');
  const message = byId("global-mutation-message");
  setButtonBusy(button, true, "Vorschau wird geladen…");
  try {
    const operation = byId("global-operation").value;
    const operationLabel = byId("global-operation").selectedOptions[0].textContent;
    const request = {
      operation,
      targetId: byId("global-target").value,
      reason: byId("global-reason").value,
    };
    if (operation === "add_catalog") {
      request.data = {
        sourceType: byId("global-catalog-type").value,
        templateId: byId("global-catalog-template").value,
        sourceUrl: byId("global-catalog-url").value.trim(),
        title: byId("global-catalog-title").value.trim(),
        enabled: byId("global-catalog-enabled").checked,
      };
    } else if (operation === "rename_catalog") {
      request.data = { title: byId("global-catalog-title").value.trim() };
    } else if (operation === "set_catalog_enabled") {
      request.data = { enabled: byId("global-catalog-enabled").checked };
    } else if (/^(add|edit)_addon$/.test(operation)) {
      request.data = { url: byId("global-addon-url").value.trim(), isEnabled: byId("global-addon-enabled").checked };
    } else if (/^(add|edit)_playlist$/.test(operation)) {
      request.data = {
        name: byId("global-playlist-name").value.trim(),
        m3uUrl: byId("global-playlist-url").value.trim(),
        epgUrl: byId("global-playlist-epg").value.trim(),
        enabled: byId("global-playlist-enabled").checked,
        importLiveTv: byId("global-playlist-live").checked,
        importVod: byId("global-playlist-vod").checked,
        importSeries: byId("global-playlist-series").checked,
        sourceType: byId("global-playlist-type").value,
      };
      if (request.data.sourceType !== "m3u") {
        request.data.host = byId("global-xtream-host").value.trim();
        request.data.username = byId("global-xtream-user").value.trim();
        request.data.password = byId("global-xtream-password").value.trim();
      }
    } else if (operation === "change_xtream_host") {
      request.data = { host: byId("global-host-url").value.trim() };
    }
    const preview = await api("/admin-api/global/preview", { method: "POST", body: JSON.stringify(request) });
    const counts = (result) =>
      `${result.changed} Account(s) geändert, ${result.unchanged} unverändert, ${result.skipped} ohne Snapshot/Profile übersprungen.`;
    if (!preview.changed) {
      reportResult(message, `Keine Änderungen erforderlich. ${counts(preview)}`, "info");
      return;
    }
    const summary = `${operationLabel}. ${preview.changed} von ${preview.total} Accounts werden geändert; ` +
      `${preview.unchanged} bleiben unverändert, ${preview.skipped} werden übersprungen.`;
    const destructive = /^(delete|clear|remove)_/.test(operation);
    const confirmed = destructive
      ? await confirmDeletion({ title: "Bei allen Accounts entfernen", message: summary, confirmLabel: "Global entfernen" })
      : await confirmAction({
        title: "Globale Änderung bestätigen",
        eyebrow: "ALLE ACCOUNTS",
        message: summary,
        confirmLabel: "Global anwenden",
      });
    if (!confirmed) {
      setMessage(message, "");
      return;
    }
    const result = await api("/admin-api/global/snapshot", {
      method: "PATCH",
      body: JSON.stringify({ ...request, expectedState: preview.state, confirmation: "ALLE ACCOUNTS" }),
    });
    reportResult(message, `Globale Änderung gespeichert und pro Account protokolliert. ${counts(result)}`);
    await loadGlobal();
    closeGlobalForm();
  } catch (error) {
    setMessage(message, "");
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
}

function setMobileMenuOpen(open) {
  const toggle = byId("mobile-menu-toggle");
  toggle.setAttribute("aria-expanded", String(open));
  toggle.setAttribute("aria-label", open ? "Menü schließen" : "Menü öffnen");
  toggle.closest(".sidebar").classList.toggle("menu-open", open);
}

byId("mobile-menu-toggle").addEventListener("click", () => {
  setMobileMenuOpen(byId("mobile-menu-toggle").getAttribute("aria-expanded") !== "true");
});
document.addEventListener("keydown", event => {
  if (event.key === "Escape" && byId("mobile-menu-toggle").getAttribute("aria-expanded") === "true") {
    setMobileMenuOpen(false);
    byId("mobile-menu-toggle").focus();
  }
});
window.matchMedia("(max-width: 720px)").addEventListener("change", () => setMobileMenuOpen(false));

// ---- Wartung -------------------------------------------------------------------------------------------------

const maintenanceState = { data: null, dryRun: null, running: false, measuring: false, measurement: null };
const maintenanceAutomaticLabels = {
  logins: "Logins",
  tvPairings: "TV-Kopplungscodes",
  discordLogins: "Discord-Logins",
  passwordResets: "Passwort-Reset-Tokens",
  pendingSignups: "unbestätigte Registrierungen",
  devices: "stille Geräte",
  supersededDevices: "ersetzte Geräte",
  events: "App-Start-Ereignisse",
};

function maintenanceSelection() {
  const steps = [];
  const params = {};
  document.querySelectorAll("#maintenance-steps [data-step]").forEach((box) => {
    if (box.checked) steps.push(box.dataset.step);
  });
  document.querySelectorAll("#maintenance-steps [data-param]").forEach((input) => {
    params[input.dataset.param] = Number(input.value);
  });
  return { steps, params };
}

// Only the parameters of the chosen steps matter: a changed period for accounts must not void a dry run that does not include them.
function maintenanceSignature({ steps, params }) {
  const used = (maintenanceState.data?.steps ?? []).filter((step) => steps.includes(step.key) && step.param).map((step) => step.param);
  return JSON.stringify([[...steps].sort(), used.sort().map((name) => [name, params[name]])]);
}

function maintenanceConfirmation(steps) {
  const dangerous = (maintenanceState.data?.steps ?? []).filter((step) => step.danger && steps.includes(step.key));
  return dangerous.find((step) => step.key === "accounts")?.confirmation ?? dangerous[0]?.confirmation ?? null;
}

function updateMaintenanceButtons() {
  const selection = maintenanceSelection();
  const ready = maintenanceState.dryRun && maintenanceState.dryRun.signature === maintenanceSignature(selection);
  byId("maintenance-dry-run").disabled = maintenanceState.running || !selection.steps.length;
  byId("maintenance-apply").disabled = maintenanceState.running || !selection.steps.length || !ready;
  const note = byId("maintenance-run-note");
  if (!selection.steps.length) note.textContent = "Bitte mindestens einen Schritt wählen.";
  else if (ready) note.textContent = "Der Probelauf stimmt mit der Auswahl überein. Jetzt kann ausgeführt werden.";
  else note.textContent = "Der Probelauf ändert nichts und zeigt genau die Zahlen des echten Laufs. „Ausführen“ ist erst nach einem Probelauf mit denselben Einstellungen möglich.";
}

// Small "i" next to a title; the explanation shows as a tooltip on hover or keyboard focus.
function infoTip(text) {
  const tip = document.createElement("span");
  tip.className = "info-tip";
  tip.tabIndex = 0;
  tip.setAttribute("role", "note");
  tip.setAttribute("aria-label", text);
  tip.dataset.tip = text;
  tip.textContent = "i";
  // Inside a switch row the tip must not toggle the switch.
  tip.addEventListener("click", (event) => {
    event.preventDefault();
    event.stopPropagation();
  });
  return tip;
}

// One switch row of the maintenance page: the toggle, its title (with a "gefährlich" badge if asked for) and the explanation as a tooltip.
function maintenanceSwitchRow({ dataName, key, label: titleText, description: text, checked, danger = false, visibleDescription = false }) {
  const label = document.createElement("label");
  label.className = `maintenance-step${danger ? " is-danger" : ""}`;
  const box = document.createElement("input");
  box.type = "checkbox";
  box.className = "rc-switch";
  box.setAttribute("role", "switch");
  box.dataset[dataName] = key;
  box.checked = checked;
  const body = document.createElement("span");
  body.className = "maintenance-step-body";
  const title = document.createElement("strong");
  title.textContent = titleText;
  if (danger) {
    const badge = document.createElement("span");
    badge.className = "count-badge is-danger";
    badge.textContent = "gefährlich";
    title.append(" ", badge);
  }
  if (visibleDescription) {
    const description = document.createElement("span");
    description.className = "maintenance-step-description";
    description.textContent = text;
    body.append(title, description);
  } else {
    title.append(infoTip(text));
    body.append(title);
  }
  label.append(box, body);
  return label;
}

// The number field behind a step: "7  Tage tot". It sits inside the label, so a click on it must not toggle the step.
function maintenanceParamField({ value, paramName, paramLabel, ariaLabel, dataName = "param", min = 1 }) {
  const field = document.createElement("span");
  field.className = "maintenance-step-param";
  const input = document.createElement("input");
  input.type = "number";
  input.min = String(min);
  input.max = "3650";
  input.step = "1";
  input.value = String(value);
  input.dataset[dataName] = paramName;
  input.setAttribute("aria-label", ariaLabel);
  const unit = document.createElement("span");
  unit.textContent = paramLabel;
  field.append(input, unit);
  field.addEventListener("click", (event) => event.stopPropagation());
  return field;
}

function renderMaintenanceSteps(steps, defaults) {
  const container = byId("maintenance-steps");
  // The selection survives a refresh of the page data.
  if (container.hasChildNodes()) return;
  for (const step of steps) {
    const label = maintenanceSwitchRow({
      dataName: "step", key: step.key, label: step.label, description: step.description, checked: step.defaultOn, danger: step.danger,
    });
    if (step.param) {
      label.append(maintenanceParamField({
        value: defaults[step.param], paramName: step.param, paramLabel: step.paramLabel, ariaLabel: `${step.label}: ${step.paramLabel}`, min: step.minDays ?? 1,
      }));
    }
    container.append(label);
  }
}

function maintenanceRemovedText(removed) {
  const parts = Object.entries(removed ?? {})
    .filter(([, count]) => count > 0)
    .map(([key, count]) => `${count.toLocaleString("de-DE")} ${maintenanceAutomaticLabels[key] ?? key}`);
  return parts.length ? `entfernt: ${parts.join(", ")}` : "nichts zu löschen";
}

// One tile of the status strip: small title, value, optional second line.
function autoStatusTile(label, value, sub = "") {
  const tile = document.createElement("div");
  const title = document.createElement("span");
  title.className = "auto-label";
  title.textContent = label;
  const main = document.createElement("span");
  main.className = "auto-value";
  main.textContent = value;
  tile.append(title, main);
  if (sub) {
    const line = document.createElement("span");
    line.className = "auto-sub";
    line.textContent = sub;
    tile.append(line);
  }
  return tile;
}

async function saveMaintenanceAutomatic(payload, successText, control) {
  if (control) control.disabled = true;
  try {
    await api("/admin-api/maintenance/automatic", { method: "POST", body: JSON.stringify(payload) });
    showToast(successText);
    await loadMaintenance();
  } catch (error) {
    showToast(error.message, "error");
    await loadMaintenance().catch(() => {});
  } finally {
    if (control) control.disabled = false;
  }
}

// The automatic maintenance: the main switch, when it ran and runs next, and one row per kind of row with its own
// switch and period. Every change is saved at once on the server, so it also holds after a restart.
function renderMaintenanceAuto(automatic) {
  const hours = Math.max(1, Math.round((automatic.intervalMs || 6 * 3_600_000) / 3_600_000));
  const main = maintenanceSwitchRow({
    dataName: "auto",
    key: "automatic",
    label: "Automatische Wartung",
    description:
      `Räumt alle ${hours} Stunden auf, der erste Lauf kommt fünf Minuten nach dem Start des Backends. Welche Arten von Zeilen dabei entfernt werden, wählst du unten. ` +
      "Gültige Logins, Snapshots, Profildaten und Accounts fasst die Automatik nie an.",
    checked: automatic.enabled,
  });
  const state = document.createElement("span");
  state.className = `auto-state ${automatic.enabled ? "is-on" : "is-off"}`;
  state.textContent = automatic.enabled ? "An" : "Aus";
  main.append(state);
  const box = main.querySelector("input");
  box.addEventListener("change", () => {
    const wanted = box.checked;
    saveMaintenanceAutomatic({ enabled: wanted }, wanted ? "Automatische Wartung eingeschaltet." : "Automatische Wartung ausgeschaltet.", box);
  });
  byId("maintenance-auto").replaceChildren(main);

  const lastRun = automatic.lastRun;
  let last = ["Seit dem Start noch kein Lauf", "Der erste Lauf kommt fünf Minuten nach dem Start des Backends."];
  if (lastRun) last = [formatDate(lastRun.at), lastRun.error ? `Fehler: ${lastRun.error}` : maintenanceRemovedText(lastRun.removed)];
  byId("maintenance-auto-status").replaceChildren(
    autoStatusTile("Letzter Lauf", last[0], last[1]),
    autoStatusTile("Nächster Lauf", automatic.enabled && automatic.nextRunAt ? formatDate(automatic.nextRunAt) : "—", automatic.enabled ? `Danach alle ${hours} Stunden` : "Die Automatik ist aus"),
  );

  const container = byId("maintenance-auto-steps");
  container.classList.toggle("is-off", !automatic.enabled);
  const rows = (automatic.kinds ?? []).map((kind) => {
    const setting = automatic.steps[kind.key];
    const row = maintenanceSwitchRow({
      dataName: "autoStep", key: kind.key, label: kind.label, description: kind.description, checked: setting.on,
    });
    row.querySelector("input").addEventListener("change", (event) => {
      saveMaintenanceAutomatic({ steps: { [kind.key]: { on: event.target.checked } } }, `${kind.label}: ${event.target.checked ? "an" : "aus"}.`, event.target);
    });
    if (kind.param) {
      const field = maintenanceParamField({
        value: setting.days, paramName: kind.key, paramLabel: kind.paramLabel, ariaLabel: `${kind.label}: ${kind.paramLabel}`, dataName: "autoDays",
      });
      // "change" fires when the field is left or Enter is pressed, so typing a number does not save every digit.
      field.querySelector("input").addEventListener("change", (event) => {
        const days = Number(event.target.value);
        if (!Number.isInteger(days) || days < 1 || days > 3650) {
          showToast("Bitte eine ganze Zahl von 1 bis 3650 eingeben.", "error");
          event.target.value = String(setting.days);
          return;
        }
        saveMaintenanceAutomatic({ steps: { [kind.key]: { days } } }, `${kind.label}: ${days} Tage.`, event.target);
      });
      row.append(field);
    }
    return row;
  });
  container.replaceChildren(...rows);
  byId("maintenance-auto-note").textContent =
    "„Verwaiste Profildaten“ und „Inaktive Accounts löschen“ gibt es hier bewusst nicht: Sie laufen nur auf Wunsch, mit Probelauf, in „Schritte wählen“.";
}

function maintenanceRunSummary(run) {
  const details = run.details ?? {};
  if (run.operation === "maintenance_vacuum") {
    const what = `${details.mode === "plain" ? "VACUUM" : "VACUUM FULL"} ${details.table ?? "ganze Datenbank"}`;
    return `${what}: ${formatBytes(details.sizeBefore)} → ${details.sizeAfter == null ? "?" : formatBytes(details.sizeAfter)}`;
  }
  if (run.operation === "maintenance_backup") return formatBytes(details.sizeBytes);
  if (run.operation === "maintenance_automatic") {
    const kinds = { sessions: "Tote Logins", pairing: "Einmal-Codes", devices: "Stille Geräte", superseded: "Ersetzte Geräte", events: "Start-Ereignisse",
      ...Object.fromEntries((maintenanceState.data?.automatic?.kinds ?? []).map((kind) => [kind.key, kind.label])) };
    const active = Object.entries(details.steps ?? {}).filter(([, setting]) => setting.on).map(([key, setting]) => `${kinds[key] ?? key}${setting.days ? ` (${setting.days} Tage)` : ""}`);
    return `${details.enabled ? "An" : "Aus"}${active.length ? ` · ${active.join(", ")}` : ""}`;
  }
  const primary = {
    sessions: (counts) => counts.rows,
    pairing: (counts) => (counts.tvPairings ?? 0) + (counts.discordLogins ?? 0) + (counts.passwordResets ?? 0),
    devices: (counts) => counts.presence,
    superseded: (counts) => counts.presence,
    events: (counts) => counts.rows,
    orphans: (counts) => counts.accounts,
    accounts: (counts) => counts.deleted,
  };
  const labels = { sessions: "Tote Logins", pairing: "Einmal-Codes", devices: "Stille Geräte", superseded: "Ersetzte Geräte", events: "Start-Ereignisse", orphans: "Verwaiste Profildaten", accounts: "Accounts gelöscht",
    ...Object.fromEntries((maintenanceState.data?.steps ?? []).map((step) => [step.key, step.label])) };
  return Object.entries(details.results ?? {})
    .map(([key, counts]) => (counts.error ? `${labels[key] ?? key}: Fehler` : `${labels[key] ?? key}: ${Number(primary[key]?.(counts) ?? 0).toLocaleString("de-DE")}`))
    .join(" · ") || "—";
}

function renderMaintenance(data) {
  maintenanceState.data = data;
  byId("maintenance-facts").replaceChildren(
    autoStatusTile("Größe der Datenbank", formatBytes(data.database.sizeBytes), `${data.database.tables.length} Tabellen`),
    autoStatusTile("Backup-Werkzeug", data.backup.available ? "pg_dump" : "nicht vorhanden", data.backup.available ? data.backup.version : "Backup per Befehl auf dem Server"),
  );
  renderMaintenanceAuto(data.automatic);
  const backupButton = byId("maintenance-backup-button");
  backupButton.disabled = !data.backup.available;
  byId("maintenance-backup-note").dataset.warn = data.backup.available ? "0" : "1";
  byId("maintenance-backup-note").textContent = data.backup.available
    ? "Lädt die ganze Datenbank als Datei herunter (Format wie pg_dump --format=custom). Sie enthält alle Daten, auch Passwort-Hashes und Logins: sicher aufbewahren. Vor jedem „Ausführen“ ein Backup zu machen ist eine gute Idee."
    : "pg_dump ist in diesem Backend-Image nicht vorhanden. Bitte das Image aktualisieren oder das Backup per Befehl auf dem Server erstellen (siehe MAINTENANCE.md).";
  renderMaintenanceSteps(data.steps, data.defaults);
  renderMeasureSteps(data.measurements ?? []);

  const tables = data.database.tables.map((table) => {
    const row = document.createElement("tr");
    const action = document.createElement("td");
    const button = document.createElement("button");
    button.type = "button";
    button.className = "button secondary maintenance-vacuum";
    button.textContent = "VACUUM FULL";
    button.addEventListener("click", () => runVacuum(table, "full", button));
    action.append(button);
    row.append(textCell(table.name, "account-primary"), textCell(table.rows.toLocaleString("de-DE")), textCell(formatBytes(table.sizeBytes)), action);
    return row;
  });
  byId("maintenance-tables").replaceChildren(...tables);

  const runs = data.runs.map((run) => {
    const row = document.createElement("tr");
    row.append(
      textCell(formatDate(run.created_at)),
      textCell(run.admin_email),
      textCell(formatAuditOperation(run.operation)),
      textCell(maintenanceRunSummary(run)),
    );
    return row;
  });
  byId("maintenance-runs").replaceChildren(...runs);
  byId("maintenance-runs-wrap").classList.toggle("hidden", runs.length === 0);
  byId("maintenance-runs-empty").classList.toggle("hidden", runs.length !== 0);
  updateMaintenanceButtons();
}

async function loadMaintenance() {
  const token = state.token;
  const status = byId("maintenance-status");
  try {
    const data = await api("/admin-api/maintenance");
    if (token !== state.token) return;
    status.textContent = data.demo ? "Demo-Daten · es wird nichts verändert" : "";
    renderMaintenance(data);
  } catch (error) {
    if (token !== state.token) return;
    status.textContent = `Wartung konnte nicht geladen werden: ${error.message}`;
  }
}

function maintenanceFactsList(facts) {
  const list = document.createElement("dl");
  list.className = "dashboard-facts";
  for (const fact of facts) {
    const row = document.createElement("div");
    const term = document.createElement("dt");
    term.textContent = fact.label;
    const value = document.createElement("dd");
    value.textContent = fact.text;
    row.append(term, value);
    list.append(row);
  }
  return list;
}

function renderMaintenanceResults(outcome) {
  const container = byId("maintenance-results");
  const heading = document.createElement("p");
  heading.className = `maintenance-results-heading${outcome.apply ? " is-applied" : ""}`;
  heading.textContent = outcome.apply ? "Ausgeführt – die Änderungen sind gespeichert." : "Probelauf – es wurde nichts verändert.";
  const items = outcome.results.map((result) => {
    const article = document.createElement("article");
    article.className = `maintenance-result${result.ok ? "" : " is-error"}`;
    const title = document.createElement("h3");
    title.textContent = result.title;
    article.append(title);
    if (!result.ok) {
      const error = document.createElement("p");
      error.className = "maintenance-result-error";
      error.textContent = `Fehler: ${result.error} (dieser Schritt wurde zurückgenommen)`;
      article.append(error);
      return article;
    }
    if (result.facts.length) article.append(maintenanceFactsList(result.facts));
    for (const note of result.notes) {
      const line = document.createElement("p");
      line.className = "dashboard-note";
      line.textContent = note;
      article.append(line);
    }
    if (result.hint && !outcome.apply) {
      const line = document.createElement("p");
      line.className = "dashboard-note";
      line.textContent = result.hint;
      article.append(line);
    }
    return article;
  });
  container.replaceChildren(heading, ...items);
}

async function runMaintenance(apply) {
  const selection = maintenanceSelection();
  if (!selection.steps.length || maintenanceState.running) return;
  const signature = maintenanceSignature(selection);
  const button = byId(apply ? "maintenance-apply" : "maintenance-dry-run");
  let confirmation;
  if (apply) {
    const labels = (maintenanceState.data?.steps ?? []).filter((step) => selection.steps.includes(step.key)).map((step) => step.label);
    const needed = maintenanceConfirmation(selection.steps);
    const message = `Folgende Schritte werden jetzt wirklich ausgeführt: ${labels.join(", ")}. Die Zahlen stehen im Probelauf. Ein Backup vorher ist empfehlenswert.`;
    if (needed) {
      confirmation = await openAdminDialog({
        title: "Wartung ausführen",
        eyebrow: "GEFÄHRLICH",
        message,
        inputLabel: `Zur Bestätigung „${needed}“ eintippen`,
        placeholder: needed,
        requiredText: needed,
        requiredTextError: `Bitte genau „${needed}“ eintippen.`,
        confirmLabel: "Ausführen",
        danger: true,
      });
      if (!confirmation) return;
    } else if (!(await confirmAction({ title: "Wartung ausführen", eyebrow: "BESTÄTIGUNG", message, confirmLabel: "Ausführen" }))) {
      return;
    }
  }
  maintenanceState.running = true;
  updateMaintenanceButtons();
  setButtonBusy(button, true, apply ? "Wird ausgeführt…" : "Probelauf läuft…");
  try {
    const outcome = await api("/admin-api/maintenance/run", {
      method: "POST",
      body: JSON.stringify({ ...selection, apply, confirmation }),
    });
    if (apply) {
      maintenanceState.dryRun = null;
      // The numbers go into the toast; the result list on the page disappears once it has been carried out.
      byId("maintenance-results").replaceChildren();
      const summary = maintenanceRunSummary({
        operation: "maintenance_run",
        details: { results: Object.fromEntries(outcome.results.map((result) => [result.key, result.ok ? result.counts : { error: result.error }])) },
      });
      const changed = summary.split(" · ").filter((part) => !/: 0$/.test(part));
      showToast(
        `${outcome.failed ? "Wartung ausgeführt, aber mindestens ein Schritt ist fehlgeschlagen" : "Wartung ausgeführt"}: ${changed.length ? changed.join(" · ") : "es gab nichts zu entfernen"}`,
        outcome.failed ? "warning" : "success",
      );
      await loadMaintenance();
    } else {
      renderMaintenanceResults(outcome);
      maintenanceState.dryRun = { signature, outcome };
      showToast(outcome.failed ? "Probelauf fertig, mindestens ein Schritt ist fehlgeschlagen." : "Probelauf fertig. Es wurde nichts verändert.", outcome.failed ? "warning" : "info");
    }
  } catch (error) {
    showApiError(error);
  } finally {
    maintenanceState.running = false;
    setButtonBusy(button, false);
    updateMaintenanceButtons();
  }
}

// table === null vacuums the whole database; mode is "full" (rewrites, locks each table briefly) or "plain" (no locks).
async function runVacuum(table, mode, button) {
  const whole = table === null;
  const full = mode === "full";
  const scope = whole ? "die ganze Datenbank" : `die Tabelle „${table.name}“ (${formatBytes(table.sizeBytes)})`;
  const confirmed = await confirmAction({
    title: `${full ? "VACUUM FULL" : "VACUUM"} ${whole ? "(ganze Datenbank)" : table.name}`,
    eyebrow: "WARTUNG",
    message: full
      ? `Es wird ${scope} neu geschrieben. Jede Tabelle ist dabei für die Dauer ihres Neuschreibens gesperrt, Anfragen die sie brauchen warten so lange. Es wird kurz zusätzlicher Platz gebraucht. Daten gehen dabei nicht verloren.`
      : `Es wird ${scope} aufgeräumt und die Statistik aktualisiert. Das sperrt keine Tabelle und macht freien Platz wieder nutzbar; die Dateien werden nicht kleiner. Daten gehen dabei nicht verloren.`,
    confirmLabel: full ? "VACUUM FULL starten" : "VACUUM starten",
    danger: full,
  });
  if (!confirmed) return;
  setButtonBusy(button, true, "Läuft…");
  try {
    const result = await api("/admin-api/maintenance/vacuum", { method: "POST", body: JSON.stringify({ table: whole ? null : table.name, mode }) });
    showToast(`${full ? "VACUUM FULL" : "VACUUM"} ${result.table ?? "ganze Datenbank"}: ${formatBytes(result.sizeBefore)} → ${formatBytes(result.sizeAfter)}`);
    await loadMaintenance();
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
}
async function downloadBackup() {
  const confirmed = await confirmAction({
    title: "Backup herunterladen",
    eyebrow: "WARTUNG",
    message: "Das Backup enthält alle Daten der Datenbank, auch Passwort-Hashes und Logins. Bitte sicher aufbewahren und nicht weitergeben. Das Erstellen dauert je nach Größe einige Sekunden.",
    confirmLabel: "Backup erstellen",
  });
  if (!confirmed) return;
  const button = byId("maintenance-backup-button");
  setButtonBusy(button, true, "Backup wird erstellt…");
  try {
    // A file download, so this cannot use api(), which expects JSON.
    const response = await fetch("/admin-api/maintenance/backup", {
      method: "POST",
      headers: { "content-type": "application/json", authorization: `Bearer ${state.token}` },
      body: "{}",
    });
    if (response.status === 401) {
      logout();
      throw new Error("Admin-Sitzung abgelaufen");
    }
    if (!response.ok) {
      const body = await response.json().catch(() => ({}));
      throw Object.assign(new Error(body.error || `HTTP ${response.status}`), { status: response.status });
    }
    const blob = await response.blob();
    const name = /filename="([^"]+)"/.exec(response.headers.get("content-disposition") || "")?.[1] || "streamnet-backup.dump";
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = name;
    document.body.append(link);
    link.click();
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 10_000);
    showToast(`Backup „${name}“ heruntergeladen (${formatBytes(blob.size)}).`);
    await loadMaintenance();
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
}

// IPTV panel: live connections counted by the backend. The connection settings live on the Einstellungen page.
const iptvState = { settings: null };

function iptvNumber(value) {
  return Number(value ?? 0).toLocaleString("de-DE");
}

function statTile(label, value, { sub = "", hint = "", tone = "" } = {}) {
  const node = document.createElement("div");
  node.className = `stat-tile${tone ? ` is-${tone}` : ""}`;
  const title = document.createElement("span");
  title.className = "stat-tile-label";
  title.textContent = label;
  title.prepend(tileIconNode(label));
  if (hint) title.append(infoTip(hint));
  const strong = document.createElement("strong");
  strong.className = "stat-tile-value";
  strong.textContent = value;
  if (sub) {
    const small = document.createElement("small");
    small.className = "stat-tile-sub";
    small.textContent = sub;
    strong.append(small);
  }
  node.append(title, strong);
  return node;
}

function iptvShare(part, total) {
  return total ? `${Math.round((part / total) * 100)} % der Verbindungen` : "";
}

const iptvDate = (value) =>
  value ? new Date(value).toLocaleString("de-DE", { day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit" }) : "";

// A card with a ranked list; each row is { name, detail, count, app }.
function iptvCard(title, rows, { hint = "", empty = "Gerade nichts" } = {}) {
  const card = document.createElement("div");
  card.className = "iptv-list";
  const heading = document.createElement("h3");
  heading.textContent = title;
  if (hint) heading.append(infoTip(hint));
  card.append(heading);
  if (!rows.length) {
    const none = document.createElement("p");
    none.className = "iptv-list-empty";
    none.textContent = empty;
    card.append(none);
    return card;
  }
  const list = document.createElement("div");
  list.className = "iptv-list-rows";
  for (const row of rows) {
    const line = document.createElement("div");
    line.className = "iptv-list-row";
    const name = document.createElement("span");
    name.className = "iptv-list-name";
    name.title = row.detail ? `${row.name} · ${row.detail}` : row.name;
    name.textContent = row.name;
    if (row.detail) {
      const detail = document.createElement("small");
      detail.textContent = row.detail;
      name.append(detail);
    }
    const count = document.createElement("strong");
    count.textContent = iptvNumber(row.count);
    line.append(name);
    if (row.app) {
      const chip = document.createElement("span");
      chip.className = "iptv-app-chip";
      chip.textContent = `App ${iptvNumber(row.app)}`;
      line.append(chip);
    }
    line.append(count);
    list.append(line);
  }
  card.append(list);
  return card;
}

function showIptvNotice({ kind, title, text, setup = false }) {
  // The quiet "Stand HH:MM:SS" line goes into the pill next to the refresh button; real notices keep the banner.
  const plain = kind === "plain";
  byId("iptv-status").className = plain ? "banner hidden" : `banner is-${kind}`;
  byId("iptv-stand").textContent = plain ? text : "";
  byId("iptv-stand").hidden = !plain || !text;
  byId("iptv-stand").title = "Der Server fragt das Panel jede Minute ab.";
  byId("iptv-status-title").textContent = title;
  byId("iptv-status-text").textContent = plain ? "" : text;
  byId("iptv-setup").classList.toggle("hidden", !setup);
}

function renderIptvLive(live, error, settings, devicesOnline) {
  const tiles = byId("iptv-tiles");
  const watching = byId("iptv-watching");
  const clients = byId("iptv-clients");
  for (const node of [tiles, watching, clients]) node.replaceChildren();
  const stamp = live ? new Date(live.sampledAt).toLocaleTimeString("de-DE", { hour: "2-digit", minute: "2-digit", second: "2-digit" }) : "";
  const notice = !settings.hasApiKey
    ? { kind: "warn", title: "IPTV-Panel nicht eingerichtet", text: "Panel-Adresse, Zugangscode und API-Schlüssel eintragen, dann erscheinen hier die Verbindungen.", setup: true }
    : error
      ? { kind: "error", title: "Das Panel antwortet nicht wie erwartet", text: error }
      : !settings.enabled
        ? { kind: "warn", title: "Die Abfrage ist ausgeschaltet", text: "Der Server fragt das Panel gerade nicht ab. Der Schalter steht unter Einstellungen.", setup: true }
        : { kind: "plain", title: "", text: live ? `Stand ${stamp}` : "Warte auf die erste Abfrage …" };
  showIptvNotice(notice);
  if (!live) return;
  const total = live.total.all;
  tiles.append(
    statTile("Verbindungen gesamt", iptvNumber(total), { tone: "info", hint: "Alle Verbindungen, die das Panel gerade offen hat, egal von welchem Programm." }),
    statTile("Live", iptvNumber(live.total.live), { tone: "orange", sub: `${iptvNumber(live.app.live)} über die App`, hint: "Laufende Live-Streams (Sender)." }),
    statTile("Filme", iptvNumber(live.total.movies), { tone: "violet", sub: `${iptvNumber(live.app.movies)} über die App`, hint: "Laufende Filme (VOD)." }),
    statTile("Serien", iptvNumber(live.total.series), { tone: "teal", sub: `${iptvNumber(live.app.series)} über die App`, hint: "Laufende Serienfolgen (VOD)." }),
    statTile("Über die StreamNet-App", iptvNumber(live.app.all), {
      sub: iptvShare(live.app.all, total),
      tone: "accent",
      hint: "Erkannt am User-Agent „StreamNet/…“. Wer in den App-Einstellungen einen eigenen User-Agent setzt, wird hier nicht erkannt und zählt unter „Andere Programme“.",
    }),
    statTile("Leitungen über die App", iptvNumber(live.app.lines), { tone: "ok", hint: "Wie viele verschiedene Panel-Zugänge (Leitungen) gerade über die App streamen. Eine Leitung kann mehrere Verbindungen haben." }),
    statTile("Geräte online (Cloud)", iptvNumber(devicesOnline?.total), {
      tone: "pink",
      sub: `${iptvNumber(devicesOnline?.app)} App`,
      hint: "Dieselbe Zahl wie auf dem Dashboard: Geräte mit einem Heartbeat in den letzten 90 Sekunden. Sie ist nicht dieselbe wie die Panel-Zahl: Eine geöffnete App streamt nicht unbedingt, ein streamendes Gerät kann mehrere Verbindungen haben, und ältere App-Versionen melden keinen Heartbeat.",
    }),
    statTile("Andere Programme", iptvNumber(live.other + live.web), { sub: iptvShare(live.other + live.web, total), hint: "TiviMate, XCIPTV, Browser, der Web-Player und alles andere." }),
  );
  if (live.truncated) {
    const note = document.createElement("p");
    note.className = "message error";
    note.textContent = "Es gibt mehr Verbindungen als abgefragt werden (20.000). Die Zahlen sind nicht vollständig.";
    watching.append(note);
  }
  watching.append(
    iptvCard("Live-Sender", live.topStreams.map((row) => ({ name: row.name, count: row.connections, app: row.app })), { hint: "Die zehn Sender mit den meisten Zuschauern." }),
    iptvCard("Filme", live.watchingMovies.map((row) => ({ name: row.name, count: row.connections, app: row.app })), { empty: "Gerade läuft kein Film." }),
    iptvCard("Serien", live.watchingSeries.map((row) => ({ name: row.name, detail: row.episodes.join(", "), count: row.connections, app: row.app })), {
      empty: "Gerade läuft keine Serie.",
      hint: "Folgen zählen für ihre Serie; darunter stehen die Folgen, die gerade laufen.",
    }),
  );
  const programs = [
    ...(live.web ? [{ name: "Web-Player (Schätzung)", count: live.web }] : []),
    ...live.otherClients.map((row) => ({ name: row.name, count: row.connections })),
  ];
  clients.append(
    iptvCard("App-Versionen", live.appVersions.map((row) => ({ name: row.version, count: row.connections })), { empty: "Gerade streamt niemand über die App.", hint: "Die Versionen der StreamNet-App, die gerade streamen." }),
    iptvCard("Andere Programme", programs, { hint: "Der Web-Player meldet sich nur mit der allgemeinen VLC-Kennung. Das kann auch ein echter VLC-Player sein, die Zahl ist deshalb eine Schätzung." }),
  );
}

function renderIptvRecords(history) {
  const container = byId("iptv-records");
  container.replaceChildren();
  const record = history.record;
  const since = record ? `Messung seit ${new Date(record.since).toLocaleDateString("de-DE")}` : "";
  container.append(
    statTile("Rekord: App gleichzeitig", record ? iptvNumber(record.app) : "—", {
      tone: "accent",
      sub: record?.appAt ? iptvDate(record.appAt) : "",
      hint: `Die meisten Verbindungen über die StreamNet-App zur gleichen Zeit. ${since || "Der Rekord wächst, sobald die Abfrage läuft."}`.trim(),
    }),
    statTile("Rekord: gesamt gleichzeitig", record ? iptvNumber(record.total) : "—", {
      tone: "info",
      sub: record?.totalAt ? iptvDate(record.totalAt) : "",
      hint: "Die meisten Verbindungen im Panel zur gleichen Zeit, von allen Programmen (Live, Filme und Serien).",
    }),
    statTile("Rekord: VOD gleichzeitig", record ? iptvNumber(record.vod) : "—", {
      tone: "violet",
      sub: record?.vodAt ? iptvDate(record.vodAt) : "",
      hint: "Die meisten Filme und Serienfolgen (VOD) zur gleichen Zeit, von allen Programmen. Live-Sender zählen nicht mit.",
    }),
    statTile("Spitze 24 Stunden: App", history.peakApp === null ? "—" : iptvNumber(history.peakApp), { tone: "accent", hint: "Höchster gemessener Wert der letzten 24 Stunden (eine Messung pro Minute)." }),
    statTile("Spitze 24 Stunden: gesamt", history.peakTotal === null ? "—" : iptvNumber(history.peakTotal), { tone: "info", hint: "Höchster gemessener Wert der letzten 24 Stunden (eine Messung pro Minute)." }),
    statTile("Spitze 24 Stunden: VOD", history.peakVod === null ? "—" : iptvNumber(history.peakVod), { tone: "violet", hint: "Höchste Zahl gleichzeitiger Filme und Serienfolgen in den letzten 24 Stunden (eine Messung pro Minute)." }),
  );
}

function renderIptvSettings(settings) {
  iptvState.settings = settings;
  const url = byId("iptv-url");
  if (document.activeElement !== url) url.value = settings.url;
  const code = byId("iptv-access-code");
  const key = byId("iptv-api-key");
  code.value = "";
  key.value = "";
  code.placeholder = settings.hasAccessCode ? "gespeichert · leer lassen zum Behalten" : "";
  key.placeholder = settings.hasApiKey ? `gespeichert (…${settings.apiKeyHint ?? "????"}) · leer lassen zum Behalten` : "";
  const row = byId("iptv-enabled-row");
  if (!row.hasChildNodes()) {
    row.append(maintenanceSwitchRow({
      dataName: "iptv",
      key: "enabled",
      label: "Verbindungen jede Minute abfragen",
      description: "Der Server fragt das Panel einmal pro Minute ab und merkt sich nur die Zahlen (keine Leitungen, keine IP-Adressen).",
      checked: settings.enabled,
    }));
    for (const [id, text] of [["iptv-url", "Adresse des Panels, mit oder ohne https://."], ["iptv-access-code", "Der Zugangscode aus der Panel-Adresse der Admin-API (steht in der URL vor dem ?)."], ["iptv-api-key", "Der Admin-API-Schlüssel. Er wird verschlüsselt gespeichert und nie wieder angezeigt, nur die letzten vier Zeichen."]]) {
      const label = byId(id).parentElement;
      const caption = document.createElement("span");
      caption.append(label.firstChild, infoTip(text));
      label.prepend(caption);
    }
  }
  row.querySelector("input").checked = settings.enabled;
  byId("iptv-clear").disabled = !settings.hasAccessCode && !settings.hasApiKey && !settings.url;
  const iptvComplete = Boolean(settings.url && settings.hasAccessCode && settings.hasApiKey);
  if (settings.unreadable) setSettingsStatus("iptv-settings-status", "Neu eintragen", "danger");
  else if (!iptvComplete) setSettingsStatus("iptv-settings-status", "Nicht eingerichtet", "warn");
  else setSettingsStatus("iptv-settings-status", settings.enabled ? "Aktiv" : "Pausiert", settings.enabled ? "ok" : "");
  byId("iptv-form-note").textContent = settings.unreadable
    ? "Die gespeicherten Zugangsdaten lassen sich nicht mehr entschlüsseln (JWT_SECRET geändert). Bitte Zugangscode und API-Schlüssel neu eintragen."
    : "";
}

function renderIptv(data) {
  renderIptvSettings(data.settings);
  renderIptvLive(data.live, data.error, data.settings, data.devicesOnline);
  renderIptvRecords(data.history);
}

// Settings that used to be .env variables: the Resend key with the mail sender, and the TMDB key. Keys are write-only.
const serverSourceText = { panel: "Aus dem Admin-Panel", env: "Aus der .env", default: "Standardwert", none: "Nicht gesetzt" };

function renderServerSettings(view) {
  const keyPlaceholder = (entry) =>
    entry.source === "panel" ? `gespeichert (…${entry.hint ?? "????"}) · leer lassen zum Behalten` : entry.source === "env" ? "aus der .env · hier eintragen zum Überschreiben" : "";
  byId("mail-resend-key").value = "";
  byId("mail-resend-key").placeholder = keyPlaceholder(view.resend);
  const from = byId("mail-from");
  if (document.activeElement !== from) from.value = view.emailFrom.source === "panel" ? view.emailFrom.value : "";
  from.placeholder = view.emailFrom.value;
  byId("mail-source").textContent = `Schlüssel: ${serverSourceText[view.resend.source]} · Absender: ${serverSourceText[view.emailFrom.source]}`;
  byId("mail-clear").disabled = view.resend.source !== "panel" && view.emailFrom.source !== "panel";
  byId("tmdb-key").value = "";
  byId("tmdb-key").placeholder = keyPlaceholder(view.tmdb);
  byId("tmdb-source").textContent = `Schlüssel: ${serverSourceText[view.tmdb.source]}`;
  byId("tmdb-clear").disabled = view.tmdb.source !== "panel";
  setSettingsStatus("mail-status", view.resend.source === "none" ? "Kein Schlüssel" : view.emailFrom.value ? "Eingerichtet" : "Absender fehlt", view.resend.source === "none" ? "warn" : view.emailFrom.value ? "ok" : "warn");
  setSettingsStatus("tmdb-status", view.tmdb.source === "none" ? "Kein Schlüssel" : "Eingerichtet", view.tmdb.source === "none" ? "warn" : "ok");
  const unreadable = view.unreadable ? "Der gespeicherte Schlüssel lässt sich nicht mehr entschlüsseln (JWT_SECRET geändert). Bitte neu eintragen." : "";
  byId("mail-form-note").textContent = unreadable;
  byId("tmdb-form-note").textContent = unreadable;
  renderServerValues(view);
  if (!byId("mail-form").dataset.tipped) {
    byId("mail-form").dataset.tipped = "1";
    const tips = [
      ["mail-resend-key", "Der API-Schlüssel von resend.com. Ohne ihn werden keine Passwort-Mails verschickt. Er wird verschlüsselt gespeichert und nie wieder angezeigt."],
      ["mail-from", "Von wem die Mails kommen, z. B. „StreamNet Cloud <noreply@deine-domain.de>“. Die Domain muss bei Resend freigegeben sein. Leer lassen = Wert aus der .env oder der Standardwert."],
      ["tmdb-key", "Der TMDB-Schlüssel (v3-Key oder v4-Token). Damit zeigen die „Zuletzt gesehen“-Listen Titel und Poster statt nur Zahlen."],
    ];
    for (const [id, text] of tips) {
      const label = byId(id).parentElement;
      const caption = document.createElement("span");
      caption.append(label.firstChild, infoTip(text));
      label.prepend(caption);
    }
  }
}

// Server values that used to be .env only: CORS list, token and link lifetimes, log level. An empty field means
// "no value of its own in the panel", so the .env (or the built-in default) applies.
const serverValueFields = [
  { name: "corsAllowedOrigins", id: "values-cors", view: "cors", label: "Web-Adressen" },
  { name: "accessTokenTtlSeconds", id: "values-access-ttl", view: "accessTokenTtlSeconds", label: "Zugangs-Token" },
  { name: "refreshTokenTtlDays", id: "values-refresh-ttl", view: "refreshTokenTtlDays", label: "Login-Sitzung" },
  { name: "passwordResetTtlMinutes", id: "values-reset-ttl", view: "passwordResetTtlMinutes", label: "Passwort-Link" },
  { name: "refreshReuseGraceSeconds", id: "values-reuse-grace", view: "refreshReuseGraceSeconds", label: "Schonfrist" },
  { name: "logLevel", id: "values-log-level", view: "logLevel", label: "Log-Stufe" },
];
let serverValuesInitial = {};

function renderServerValues(view) {
  if (!view.cors) return;
  const select = byId("values-log-level");
  if (!select.options.length) {
    for (const level of ["", ...view.logLevels]) {
      const option = document.createElement("option");
      option.value = level;
      option.textContent = level || "Nicht überschreiben (.env oder Standard)";
      select.append(option);
    }
    enhanceSelect(select);
  }
  serverValuesInitial = {};
  const parts = [];
  for (const field of serverValueFields) {
    const entry = view[field.view];
    const control = byId(field.id);
    const isCors = field.name === "corsAllowedOrigins";
    const own = entry.source === "panel" ? String(entry.value ?? "").split(",").join(isCors ? "\n" : ",") : "";
    if (document.activeElement !== control) control.value = own;
    serverValuesInitial[field.name] = { own, source: entry.source };
    const effective = String(entry.value ?? "").split(",").join(isCors ? ", " : ",");
    if (control.tagName !== "SELECT") control.placeholder = entry.source === "panel" ? "" : effective;
    parts.push(`${field.label}: ${serverSourceText[entry.source] ?? entry.source}${isCors ? "" : ` (${effective})`}`);
  }
  byId("values-source").textContent = parts.join(" · ");
  byId("values-clear").disabled = !serverValueFields.some((field) => serverValuesInitial[field.name].source === "panel");
  const panelValues = serverValueFields.filter((field) => serverValuesInitial[field.name].source === "panel").length;
  setSettingsStatus("values-status", panelValues ? `${panelValues} im Panel` : "Standard / .env", panelValues ? "accent" : "");
  if (!byId("values-form").dataset.tipped) {
    byId("values-form").dataset.tipped = "1";
    const limits = view.limits;
    const tips = [
      ["values-cors", "Welche Webseiten die API aus einem Browser aufrufen dürfen. Gebraucht wird das nur für den Web-Player (web.streamnet.live). Die Android-Apps und dieses Panel sind nicht betroffen. Eine Adresse pro Zeile, ohne Pfad und ohne Schrägstrich am Ende, z. B. https://web.streamnet.live. Fehlt die Adresse des Web-Players, kann er sich nicht mehr anmelden. Leer = Wert aus der .env oder der Standard."],
      ["values-access-ttl", `Wie lange ein Zugangs-Token gilt (${limits.accessTokenTtlSeconds.min} bis ${limits.accessTokenTtlSeconds.max} Sekunden). Danach holt sich die App von selbst ein neues. Kürzer = mehr Erneuerungen, länger = ein gestohlener Token gilt länger. Gilt für neu ausgestellte Tokens.`],
      ["values-refresh-ttl", `Wie lange man angemeldet bleibt, ohne dass die App sich meldet (${limits.refreshTokenTtlDays.min} bis ${limits.refreshTokenTtlDays.max} Tage). Jede Erneuerung beginnt die Frist neu. Gilt für neu ausgestellte Sitzungen.`],
      ["values-reset-ttl", `Wie lange der Link in der Passwort-Mail gültig ist (${limits.passwordResetTtlMinutes.min} bis ${limits.passwordResetTtlMinutes.max} Minuten). Gilt für neu angeforderte Links.`],
      ["values-reuse-grace", `Die App tauscht ihren Login-Token regelmäßig gegen einen neuen, der alte wird sofort ungültig. Kommt die Antwort nie an (Netzfehler, App beendet, TV aus), hält das Gerät nur noch den alten Token und würde abgemeldet. Während dieser Schonfrist (${limits.refreshReuseGraceSeconds.min} bis ${limits.refreshReuseGraceSeconds.max} Sekunden) wird der alte Token noch einmal angenommen und mit einem neuen beantwortet. 0 = keine Schonfrist. Nach einem Widerruf im Panel oder einem Passwort-Reset gilt sie nie. Gilt sofort.`],
      ["values-log-level", "Wie viel der Server ins Log schreibt. „info“ zeigt jede Anfrage, „warn“ nur Probleme, „debug“ und „trace“ mehr Einzelheiten. Gilt sofort, ohne Neustart."],
    ];
    for (const [id, text] of tips) {
      const label = byId(id).closest("label");
      const caption = document.createElement("span");
      caption.append(label.firstChild, infoTip(text));
      label.prepend(caption);
    }
  }
}

async function loadServerSettings() {
  const token = state.token;
  try {
    const view = await api("/admin-api/settings/server");
    if (token !== state.token) return;
    renderServerSettings(view);
  } catch (error) {
    if (token !== state.token) return;
    byId("mail-source").textContent = `Konnte nicht geladen werden: ${error.message}`;
  }
}

async function saveServerSettings(button, body, done) {
  setButtonBusy(button, true, "Speichern …");
  try {
    renderServerSettings(await api("/admin-api/settings/server", { method: "PUT", body: JSON.stringify(body) }));
    showToast(done);
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
}

async function testServerKey(button, service, apiKey, note) {
  setButtonBusy(button, true, "Teste …");
  try {
    const result = await api("/admin-api/settings/server/test", { method: "POST", body: JSON.stringify({ service, apiKey }) });
    byId(note).textContent = result.message;
    showToast(result.message, result.ok ? "success" : "error");
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
}

byId("mail-form").addEventListener("submit", (event) => {
  event.preventDefault();
  saveServerSettings(byId("mail-save"), { resendApiKey: byId("mail-resend-key").value, emailFrom: byId("mail-from").value }, "E-Mail-Einstellungen gespeichert.");
});
byId("mail-test").addEventListener("click", (event) => testServerKey(event.currentTarget, "resend", byId("mail-resend-key").value, "mail-form-note"));
byId("mail-clear").addEventListener("click", async (event) => {
  const confirmed = await confirmAction({
    title: "Werte aus dem Panel entfernen?",
    eyebrow: "E-MAIL",
    message: "Schlüssel und Absender werden aus dem Panel gelöscht. Danach gelten wieder die Werte aus der .env (oder der Standardwert).",
    confirmLabel: "Entfernen",
    danger: true,
  });
  if (confirmed) saveServerSettings(event.currentTarget, { clear: ["resendApiKey", "emailFrom"] }, "Panel-Werte entfernt.");
});
byId("tmdb-form").addEventListener("submit", (event) => {
  event.preventDefault();
  saveServerSettings(byId("tmdb-save"), { tmdbApiKey: byId("tmdb-key").value }, "TMDB-Schlüssel gespeichert.");
});
byId("tmdb-test").addEventListener("click", (event) => testServerKey(event.currentTarget, "tmdb", byId("tmdb-key").value, "tmdb-form-note"));
byId("tmdb-clear").addEventListener("click", async (event) => {
  const confirmed = await confirmAction({
    title: "Schlüssel aus dem Panel entfernen?",
    eyebrow: "TMDB",
    message: "Der Schlüssel wird aus dem Panel gelöscht. Danach gilt wieder der Wert aus der .env, ohne ihn zeigen die Listen nur Zahlen.",
    confirmLabel: "Entfernen",
    danger: true,
  });
  if (confirmed) saveServerSettings(event.currentTarget, { clear: ["tmdbApiKey"] }, "Schlüssel entfernt.");
});
byId("values-form").addEventListener("submit", (event) => {
  event.preventDefault();
  const body = { clear: [] };
  for (const field of serverValueFields) {
    const value = byId(field.id).value.trim();
    const initial = serverValuesInitial[field.name] ?? { own: "", source: "none" };
    if (value === initial.own.trim()) continue;
    if (value) body[field.name] = value;
    else if (initial.source === "panel") body.clear.push(field.name);
  }
  if (!Object.keys(body).length || (Object.keys(body).length === 1 && !body.clear.length)) {
    byId("values-form-note").textContent = "Nichts geändert.";
    return;
  }
  byId("values-form-note").textContent = "";
  saveServerSettings(byId("values-save"), body, "Server-Werte gespeichert.");
});
byId("values-clear").addEventListener("click", async (event) => {
  const confirmed = await confirmAction({
    title: "Panel-Werte entfernen?",
    eyebrow: "SERVER",
    message: "Die hier gespeicherten Werte (Web-Adressen, Laufzeiten, Log-Stufe) werden gelöscht. Danach gelten wieder die Werte aus der .env oder die Standardwerte.",
    confirmLabel: "Entfernen",
    danger: true,
  });
  if (confirmed) saveServerSettings(event.currentTarget, { clear: serverValueFields.map((field) => field.name) }, "Panel-Werte entfernt.");
});
const loadSettings = () => Promise.all([loadIptv(), loadServerSettings(), loadAppPolicy()]);
const loadMail = () => Promise.all([loadOutdatedMail(), loadWebhook(), loadResets(), loadSentMails()]);

// Resend webhook: what became of the mails (delivered, bounced ...), created and removed at Resend with one click.
const webhookEventLabels = {
  "email.sent": "Gesendet",
  "email.delivered": "Zugestellt",
  "email.delivery_delayed": "Verzögert",
  "email.bounced": "Abgelehnt",
  "email.complained": "Als Spam markiert",
  "email.failed": "Fehlgeschlagen",
  "email.suppressed": "Unterdrückt",
};

const webhookEventTones = {
  "email.bounced": "danger", "email.complained": "danger", "email.failed": "danger", "email.suppressed": "warn", "email.delivery_delayed": "warn",
};

function renderWebhook(view) {
  byId("webhook-endpoint").textContent = `Adresse: ${view.endpoint}${view.webhookId ? ` · Webhook ${view.webhookId}` : ""}`;
  const tone = view.missing || !view.resendConfigured ? "warn" : view.configured ? "ok" : "";
  const label = view.missing ? "Migration fehlt" : !view.resendConfigured ? "Kein Schlüssel" : view.configured ? "Eingerichtet" : "Nicht eingerichtet";
  setSettingsStatus("webhook-status", label, tone);
  byId("webhook-create").disabled = view.configured || view.missing;
  byId("webhook-check").disabled = !view.configured;
  byId("webhook-delete").disabled = !view.configured;
  const tiles = byId("webhook-tiles");
  tiles.replaceChildren();
  if (view.configured || Object.keys(view.counts).length) {
    const eventTone = { "email.delivered": "ok", "email.delivery_delayed": "warn", "email.bounced": "danger", "email.complained": "danger", "email.failed": "danger", "email.suppressed": "warn" };
    for (const type of view.events) {
      const count = view.counts[type] ?? 0;
      tiles.append(statTile(webhookEventLabels[type] ?? type, count.toLocaleString("de-DE"), { tone: count && eventTone[type] ? eventTone[type] : "", sub: "letzte 7 Tage" }));
    }
  }
  const rows = view.problems.map((entry) => {
    const row = document.createElement("tr");
    const kindCell = document.createElement("td");
    const badge = document.createElement("span");
    const tone = webhookEventTones[entry.type] ?? "";
    badge.className = `count-badge settings-status${tone ? ` is-${tone}` : ""}`;
    badge.textContent = webhookEventLabels[entry.type] ?? entry.type;
    kindCell.append(badge);
    const recipient = textCell(entry.recipient, "webhook-recipient");
    // "Permanent/General: The address does not exist" -> a small chip with the kind, then the sentence.
    const reasonCell = document.createElement("td");
    reasonCell.className = "webhook-reason";
    const [, kind, sentence] = /^([A-Za-z]+(?:\/[A-Za-z]+)?): ([\s\S]+)$/.exec(entry.detail ?? "") ?? [];
    const full = entry.detail || entry.subject || "—";
    if (kind) {
      const chip = document.createElement("span");
      chip.className = "webhook-kind";
      chip.textContent = kind.replace("/", " · ");
      reasonCell.append(chip);
    }
    const text = document.createElement("span");
    text.className = "webhook-reason-text";
    text.textContent = kind ? sentence : full;
    reasonCell.title = full;
    reasonCell.append(text);
    row.append(textCell(formatDate(entry.at), "webhook-when"), kindCell, recipient, reasonCell);
    return row;
  });
  byId("webhook-problems-body").replaceChildren(...rows);
  byId("webhook-problems").classList.toggle("hidden", !rows.length);
  const note = view.missing
    ? "Die Migration 026_resend_webhook.sql ist noch nicht gelaufen (npm run migrate)."
    : !view.resendConfigured
      ? "Zuerst den Resend-Schlüssel eintragen (Einstellungen › Verbindungen › E-Mail-Versand). Er braucht volle Rechte, nicht nur „Senden“."
      : !view.configured
        ? view.endpointUsable ? "Noch kein Webhook: „Webhook anlegen“ richtet ihn bei Resend ein." : `Resend ruft nur https-Adressen auf, PUBLIC_BASE_URL ist aber „${view.endpoint.replace(/\/webhooks\/resend$/, "")}“.`
        : view.lastEventAt ? `Letzte Meldung: ${formatDate(view.lastEventAt)}.` : "Noch keine Meldung eingetroffen. Sie kommen, sobald eine Mail gesendet wurde.";
  byId("webhook-note").textContent = note;
}

async function loadWebhook() {
  const token = state.token;
  try {
    const view = await api("/admin-api/mail/webhook");
    if (token !== state.token) return;
    renderWebhook(view);
  } catch (error) {
    if (token !== state.token) return;
    byId("webhook-note").textContent = `Konnte nicht geladen werden: ${error.message}`;
  }
}

async function webhookAction(button, busyLabel, request, done) {
  setButtonBusy(button, true, busyLabel);
  try {
    const result = await request();
    if (result.configured !== undefined) renderWebhook(result);
    if (done) showToast(done);
    return result;
  } catch (error) {
    showApiError(error);
    return null;
  } finally {
    setButtonBusy(button, false);
  }
}

// Every mail with its recipient and outcome, filterable and searchable, ten pages deep.
const sentMails = { filter: "", search: "", offset: 0, limit: 25, timer: null };
const mailOutcomeLabels = {
  "email.delivered": ["Angekommen", "ok"],
  "email.sent": ["Unterwegs", "warn"],
  "email.delivery_delayed": ["Verzögert", "warn"],
  "email.bounced": ["Abgelehnt", "danger"],
  "email.complained": ["Als Spam markiert", "danger"],
  "email.failed": ["Fehlgeschlagen", "danger"],
  "email.suppressed": ["Gesperrt", "danger"],
};

function renderSentMails(view) {
  const counts = view.counts;
  const number = (value) => value.toLocaleString("de-DE");
  setSettingsStatus("sent-status", view.missing ? "Migration fehlt" : `${number(counts.all)} Mails`, view.missing ? "warn" : "");
  const buckets = ["all", "ok", "problem", "pending"];
  document.querySelectorAll("[data-sent-filter]").forEach((button, index) => {
    button.setAttribute("aria-pressed", String(button.dataset.sentFilter === sentMails.filter));
    button.querySelector(".sent-count").textContent = number(counts[buckets[index]]);
  });
  const rows = view.mails.map((mail) => {
    const row = document.createElement("tr");
    const result = document.createElement("td");
    const [label, tone] = mailOutcomeLabels[mail.outcome] ?? [mail.outcome, ""];
    const badge = document.createElement("span");
    badge.className = `count-badge settings-status${tone ? ` is-${tone}` : ""}`;
    badge.textContent = label;
    result.append(badge);
    if (mail.bucket === "problem" && mail.detail) {
      const why = document.createElement("div");
      why.className = "sent-why";
      why.textContent = mail.detail;
      why.title = mail.detail;
      result.append(why);
    }
    row.append(textCell(formatDate(mail.at), "sent-when"), textCell(mail.recipient || "—", "sent-recipient"), textCell(mail.subject || "—", "sent-subject"), result);
    return row;
  });
  byId("sent-body").replaceChildren(...rows);
  byId("sent-table").classList.toggle("hidden", !rows.length);
  byId("sent-empty").classList.toggle("hidden", Boolean(rows.length));
  byId("sent-note").textContent = view.missing ? "Die Migration 026_resend_webhook.sql ist noch nicht gelaufen (npm run migrate)." : "";
  renderPagination("sent-pagination", { total: view.total, limit: view.limit, offset: view.offset }, (offset) => {
    sentMails.offset = offset;
    loadSentMails().catch((error) => showToast(error.message, "error"));
  });
}

async function loadSentMails() {
  const token = state.token;
  const query = new URLSearchParams({ filter: sentMails.filter, q: sentMails.search, limit: sentMails.limit, offset: sentMails.offset });
  try {
    const view = await api(`/admin-api/mail/sent?${query}`);
    if (token !== state.token) return;
    renderSentMails(view);
  } catch (error) {
    if (token !== state.token) return;
    byId("sent-note").textContent = `Konnte nicht geladen werden: ${error.message}`;
  }
}

document.querySelectorAll("[data-sent-filter]").forEach((button) => button.addEventListener("click", () => {
  sentMails.filter = button.dataset.sentFilter;
  sentMails.offset = 0;
  loadSentMails();
}));
byId("sent-search").addEventListener("input", (event) => {
  clearTimeout(sentMails.timer);
  sentMails.timer = setTimeout(() => {
    sentMails.search = event.target.value.trim();
    sentMails.offset = 0;
    loadSentMails();
  }, 300);
});

// Password resets that were asked for: kept until cleared here.
const resetStatusLabels = {
  completed: ["Passwort gesetzt", "ok"],
  open: ["Link noch offen", "warn"],
  expired: ["Link abgelaufen", ""],
  unknown: ["Unbekannte Adresse", "warn"],
  mail_failed: ["Mail nicht gesendet", "danger"],
};

function renderResets(view) {
  const counts = view.counts ?? {};
  const number = (value) => (value ?? 0).toLocaleString("de-DE");
  setSettingsStatus("resets-status", view.missing ? "Migration fehlt" : `${number(counts.total)} gespeichert`, view.missing ? "warn" : "");
  const tiles = byId("resets-tiles");
  tiles.replaceChildren();
  if (!view.missing) {
    tiles.append(
      statTile("Anfragen", number(counts.last24h), { sub: "letzte 24 Stunden", tone: "accent" }),
      statTile("Anfragen", number(counts.last7d), { sub: "letzte 7 Tage" }),
      statTile("Passwort gesetzt", number(counts.completed), { sub: "letzte 7 Tage", tone: counts.completed ? "ok" : "" }),
      statTile("Link noch offen", number(counts.open), { sub: "jetzt", tone: counts.open ? "warn" : "" }),
      statTile("Link abgelaufen", number(counts.expired), { sub: "letzte 7 Tage" }),
      statTile("Unbekannte Adresse", number(counts.unknown), { sub: "letzte 7 Tage", tone: counts.unknown ? "warn" : "" }),
      statTile("Mail nicht gesendet", number(counts.mailFailed), { sub: "letzte 7 Tage", tone: counts.mailFailed ? "danger" : "" }),
    );
  }
  const rows = (view.rows ?? []).map((entry) => {
    const row = document.createElement("tr");
    const [label, tone] = resetStatusLabels[entry.status] ?? [entry.status, ""];
    const badge = document.createElement("span");
    badge.className = `count-badge settings-status${tone ? ` is-${tone}` : ""}`;
    badge.textContent = label;
    const result = document.createElement("td");
    result.append(badge);
    row.append(textCell(formatDate(entry.requestedAt)), textCell(entry.email), result, textCell(entry.completedAt ? formatDate(entry.completedAt) : "—"));
    return row;
  });
  byId("resets-body").replaceChildren(...rows);
  byId("resets-table").classList.toggle("hidden", !rows.length);
  byId("resets-clear").disabled = view.missing || !counts.total;
  byId("resets-note").textContent = view.missing
    ? "Die Migration 027_password_reset_log.sql ist noch nicht gelaufen (npm run migrate)."
    : rows.length
      ? `Angezeigt werden die letzten ${rows.length} von ${number(counts.total)} Anfragen.`
      : "Noch keine Anfrage gespeichert.";
}

async function loadResets() {
  const token = state.token;
  try {
    const view = await api("/admin-api/mail/password-resets");
    if (token !== state.token) return;
    renderResets(view);
  } catch (error) {
    if (token !== state.token) return;
    byId("resets-note").textContent = `Konnte nicht geladen werden: ${error.message}`;
  }
}

byId("resets-refresh").addEventListener("click", async (event) => {
  const button = event.currentTarget;
  setButtonBusy(button, true, "Lade …");
  await loadResets();
  setButtonBusy(button, false);
});
byId("resets-clear").addEventListener("click", async (event) => {
  const confirmed = await confirmAction({
    title: "Verlauf der Passwort-Resets löschen?",
    eyebrow: "E-MAIL",
    message: "Alle gespeicherten Anfragen werden gelöscht. Offene Links in den Mails funktionieren weiter, sie sind davon unabhängig. Das lässt sich nicht rückgängig machen.",
    confirmLabel: "Löschen",
    danger: true,
  });
  if (!confirmed) return;
  const button = event.currentTarget;
  setButtonBusy(button, true, "Lösche …");
  try {
    renderResets(await api("/admin-api/mail/password-resets", { method: "DELETE" }));
    showToast("Verlauf gelöscht.");
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
});

byId("webhook-clear-events").addEventListener("click", async (event) => {
  const confirmed = await confirmAction({
    title: "Gespeicherte Meldungen löschen?",
    eyebrow: "RESEND",
    message: "Alle gespeicherten Zustellmeldungen (die Zahlen und die Liste der Probleme) werden gelöscht. Der Webhook bei Resend bleibt bestehen, neue Meldungen kommen weiter an. Das lässt sich nicht rückgängig machen.",
    confirmLabel: "Löschen",
    danger: true,
  });
  if (confirmed) webhookAction(event.currentTarget, "Lösche …", () => api("/admin-api/mail/webhook/events", { method: "DELETE" }), "Meldungen gelöscht.");
});

byId("mail-refresh").addEventListener("click", (event) => {
  const button = event.currentTarget;
  setButtonBusy(button, true, "Lade …");
  loadMail().then(() => markStand("mail-view")).catch((error) => showToast(error.message, "error")).finally(() => setButtonBusy(button, false));
});
byId("webhook-refresh").addEventListener("click", (event) => webhookAction(event.currentTarget, "Lade …", () => api("/admin-api/mail/webhook")));
byId("webhook-create").addEventListener("click", (event) =>
  webhookAction(event.currentTarget, "Lege an …", () => api("/admin-api/mail/webhook/create", { method: "POST", body: "{}" }), "Webhook angelegt."));
byId("webhook-check").addEventListener("click", async (event) => {
  const result = await webhookAction(event.currentTarget, "Prüfe …", () => api("/admin-api/mail/webhook/check", { method: "POST", body: "{}" }));
  if (result) {
    byId("webhook-note").textContent = result.message;
    showToast(result.message, result.ok ? "success" : "warning");
  }
});
byId("webhook-delete").addEventListener("click", async (event) => {
  const confirmed = await confirmAction({
    title: "Webhook entfernen?",
    eyebrow: "RESEND",
    message: "Der Webhook wird bei Resend gelöscht. Danach melden sich keine Zustellungen mehr; die bisher gespeicherten Meldungen bleiben erhalten (zum Löschen gibt es „Meldungen löschen“).",
    confirmLabel: "Entfernen",
    danger: true,
  });
  if (confirmed) webhookAction(event.currentTarget, "Entferne …", () => api("/admin-api/mail/webhook", { method: "DELETE" }), "Webhook entfernt.");
});

// The cards are grouped in tabs so the page is not one long scroll. Only the choice of tab is remembered.
function setSettingsStatus(id, text, tone) {
  const badge = byId(id);
  badge.textContent = text;
  badge.className = `count-badge settings-status${tone ? ` is-${tone}` : ""}`;
  badge.hidden = !text;
}

function setupTabs(name, storageKey) {
  const buttons = [...document.querySelectorAll(`[data-${name}-tab-button]`)];
  const panels = [...document.querySelectorAll(`[data-${name}-tab]`)];
  const select = (tab) => {
    if (!buttons.some((button) => button.getAttribute(`data-${name}-tab-button`) === tab)) tab = buttons[0].getAttribute(`data-${name}-tab-button`);
    buttons.forEach((button) => button.setAttribute("aria-pressed", String(button.getAttribute(`data-${name}-tab-button`) === tab)));
    panels.forEach((panel) => panel.classList.toggle("is-tab-hidden", panel.getAttribute(`data-${name}-tab`) !== tab));
    try {
      sessionStorage.setItem(storageKey, tab);
    } catch {
      // Storage can be blocked; the tab then is not remembered.
    }
  };
  buttons.forEach((button) => button.addEventListener("click", () => select(button.getAttribute(`data-${name}-tab-button`))));
  let saved = null;
  try {
    saved = sessionStorage.getItem(storageKey);
  } catch {
    // See above.
  }
  select(saved);
}

setupTabs("settings", "streamnet.admin.settingsTab.v1");
setupTabs("mail", "streamnet.admin.mailTab.v1");
setupTabs("maintenance", "streamnet.admin.maintenanceTab.v1");

// Minimum Android version: an app below it can no longer sign in or refresh its session and sees the text below.
// Only apps that identify themselves (from 2.6.052 on) can be recognised; older ones are reached by the mail below.
let policyIdentifiesFrom = "2.6.052";
const versionParts = (version) => version.split(".").map(Number);
const versionBelow = (left, right) => {
  const a = versionParts(left);
  const b = versionParts(right);
  for (let index = 0; index < 3; index += 1) if (a[index] !== b[index]) return a[index] < b[index];
  return false;
};

function renderAppPolicy(policy) {
  policyIdentifiesFrom = policy.identifiesFrom ?? policyIdentifiesFrom;
  const min = byId("policy-min");
  const message = byId("policy-message");
  if (document.activeElement !== min) min.value = policy.minVersion ?? "";
  if (document.activeElement !== message) message.value = policy.message ?? "";
  byId("policy-clear").disabled = !policy.minVersion;
  setSettingsStatus("policy-status", policy.minVersion ? `Sperre unter ${policy.minVersion}` : "Keine Sperre", policy.minVersion ? "warn" : "");
  byId("policy-form-note").textContent = policy.missing ? "Die Migration 023_app_policy.sql ist noch nicht gelaufen (npm run migrate)." : "";
  showPolicyAffected(policy.minVersion, policy.affected);
  if (!byId("policy-form").dataset.tipped) {
    byId("policy-form").dataset.tipped = "1";
    const tips = [
      ["policy-min", "Apps mit einer kleineren Version können sich nicht mehr anmelden und verlieren ihre Cloud-Sitzung (Sync, Weiterschauen). Die App läuft lokal weiter. Apps ab dieser Version und der Web-Player sind nicht betroffen. Erkannt wird die Version am User-Agent der App; das senden erst Apps ab 2.6.052."],
      ["policy-message", "Dieser Text steht in der App beim Anmelden. Er muss ohne Formatierung auskommen (höchstens 300 Zeichen). Leer = ein Standardtext."],
    ];
    for (const [id, text] of tips) {
      const label = byId(id).parentElement;
      const caption = document.createElement("span");
      caption.append(label.firstChild, infoTip(text));
      label.prepend(caption);
    }
  }
}

function showPolicyAffected(version, affected) {
  const node = byId("policy-affected");
  if (!version) {
    node.textContent = "Keine Sperre aktiv. Alle Versionen können sich anmelden.";
    return;
  }
  if (!versionBelow(policyIdentifiesFrom, version)) {
    node.textContent = `Das sperrt kein Gerät: Erst Apps ab ${policyIdentifiesFrom} melden ihre Version, kleinere Versionen sind nicht erkennbar.`;
    return;
  }
  const devices = affected?.devices ?? 0;
  const accounts = affected?.accounts ?? 0;
  node.textContent = devices
    ? `Gesperrt wären ${devices.toLocaleString("de-DE")} Gerät${devices === 1 ? "" : "e"} in ${accounts.toLocaleString("de-DE")} Account${accounts === 1 ? "" : "s"} (Meldung in den letzten 30 Tagen, ab ${policyIdentifiesFrom} und unter ${version}).`
    : `Kein Gerät zwischen ${policyIdentifiesFrom} und ${version} hat sich in den letzten 30 Tagen gemeldet.`;
}

async function loadAppPolicy() {
  const token = state.token;
  try {
    const policy = await api("/admin-api/settings/app-policy");
    if (token !== state.token) return;
    renderAppPolicy(policy);
  } catch (error) {
    if (token !== state.token) return;
    byId("policy-form-note").textContent = `Konnte nicht geladen werden: ${error.message}`;
  }
}

let policyPreviewTimer = null;
byId("policy-min").addEventListener("input", () => {
  clearTimeout(policyPreviewTimer);
  policyPreviewTimer = setTimeout(async () => {
    const version = byId("policy-min").value.trim();
    if (!/^\d{1,3}\.\d{1,3}\.\d{1,4}$/.test(version)) {
      byId("policy-affected").textContent = version ? "Die Mindestversion muss wie „2.6.031“ aussehen." : "Keine Sperre aktiv. Alle Versionen können sich anmelden.";
      return;
    }
    try {
      showPolicyAffected(version, await api(`/admin-api/settings/app-policy/preview?version=${encodeURIComponent(version)}`));
    } catch {
      byId("policy-affected").textContent = "Die Zahl der betroffenen Geräte konnte nicht geladen werden.";
    }
  }, 400);
});

async function saveAppPolicy(button, body, done) {
  setButtonBusy(button, true, "Speichern …");
  try {
    renderAppPolicy(await api("/admin-api/settings/app-policy", { method: "PUT", body: JSON.stringify(body) }));
    showToast(done);
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
}

byId("policy-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const minVersion = byId("policy-min").value.trim();
  const body = { minVersion, message: byId("policy-message").value };
  if (minVersion) {
    const confirmed = await confirmAction({
      title: `Apps unter ${minVersion} sperren?`,
      eyebrow: "APP-VERSION",
      message: `${byId("policy-affected").textContent} Diese Geräte können sich nicht mehr anmelden, ihre Cloud-Sitzung endet beim nächsten Erneuern, und sie sehen den eingetragenen Text. Die Daten in der Cloud bleiben erhalten.`,
      confirmLabel: "Sperren",
      danger: true,
    });
    if (!confirmed) return;
  }
  saveAppPolicy(byId("policy-save"), body, minVersion ? "Mindestversion gespeichert." : "Sperre aufgehoben.");
});
byId("policy-clear").addEventListener("click", (event) => {
  byId("policy-min").value = "";
  saveAppPolicy(event.currentTarget, { minVersion: "", message: byId("policy-message").value }, "Sperre aufgehoben.");
});

// Mail to the accounts that still run an old app (2.6.029/030 cannot update themselves and cannot show server messages).
const oldMailVersionPattern = /^\d{1,3}\.\d{1,3}\.\d{1,4}$/;
let oldMailRecipients = null;
let oldMailTimer = null;

function oldMailBody() {
  return { version: byId("oldmail-version").value.trim(), subject: byId("oldmail-subject").value, text: byId("oldmail-text").value };
}

function showOldMailRecipients(summary) {
  oldMailRecipients = summary;
  const node = byId("oldmail-recipients");
  if (!summary) {
    node.textContent = "";
    byId("oldmail-list").classList.add("hidden");
    return;
  }
  const versions = Object.entries(summary.versions).map(([version, accounts]) => `${version}: ${accounts}`).join(" · ");
  const rows = (summary.recipients ?? []).map((recipient) => {
    const row = document.createElement("tr");
    row.append(textCell(recipient.email, "oldmail-recipient"), textCell(recipient.versions.join(", ")), textCell(String(recipient.devices)));
    return row;
  });
  byId("oldmail-list-body").replaceChildren(...rows);
  byId("oldmail-list").classList.toggle("hidden", !rows.length);
  node.textContent = summary.accounts
    ? `${summary.accounts.toLocaleString("de-DE")} Account${summary.accounts === 1 ? "" : "s"} würden die Mail bekommen (${summary.devices.toLocaleString("de-DE")} Gerät${summary.devices === 1 ? "" : "e"}; ${versions}).`
    : "Kein Account mit einer so alten Version hat sich in den letzten 30 Tagen gemeldet.";
}

async function refreshOldMailRecipients() {
  const version = byId("oldmail-version").value.trim();
  if (!oldMailVersionPattern.test(version)) {
    showOldMailRecipients(null);
    byId("oldmail-recipients").textContent = version ? "Die Version muss wie „2.6.031“ aussehen." : "";
    return;
  }
  try {
    showOldMailRecipients(await api(`/admin-api/mail/outdated/preview?version=${encodeURIComponent(version)}`));
  } catch (error) {
    showOldMailRecipients(null);
    byId("oldmail-recipients").textContent = `Die Empfänger konnten nicht gezählt werden: ${error.message}`;
  }
}

async function loadOutdatedMail() {
  const token = state.token;
  try {
    const defaults = await api("/admin-api/mail/outdated/defaults");
    if (token !== state.token) return;
    // The saved draft (or the built-in text) fills the form once; later reloads never overwrite what is being typed.
    if (!byId("oldmail-subject").value) byId("oldmail-subject").value = defaults.subject;
    if (!byId("oldmail-text").value) byId("oldmail-text").value = defaults.text;
    if (defaults.version && !oldMailVersionTouched) byId("oldmail-version").value = defaults.version;
    byId("oldmail-draft-note").textContent = defaults.saved ? "Dein letzter Entwurf ist geladen." : "";
    byId("oldmail-note").textContent = defaults.configured ? "" : "Der Mailversand ist nicht eingerichtet: Resend-Schlüssel und Absender stehen unter Einstellungen › Verbindungen › „E-Mail-Versand“.";
    await refreshOldMailRecipients();
  } catch (error) {
    if (token !== state.token) return;
    byId("oldmail-note").textContent = `Konnte nicht geladen werden: ${error.message}`;
  }
}

// Autosave: the draft (version, subject, text) is stored on the server a moment after the last keystroke.
let oldMailVersionTouched = false;
let oldMailDraftTimer = null;
function scheduleOldMailDraft() {
  oldMailVersionTouched = true;
  clearTimeout(oldMailDraftTimer);
  byId("oldmail-draft-note").textContent = "Entwurf wird gespeichert …";
  oldMailDraftTimer = setTimeout(async () => {
    try {
      await api("/admin-api/mail/outdated/draft", { method: "PUT", body: JSON.stringify(oldMailBody()) });
      byId("oldmail-draft-note").textContent = "Entwurf gespeichert.";
    } catch (error) {
      byId("oldmail-draft-note").textContent = `Entwurf nicht gespeichert: ${error.message}`;
    }
  }, 800);
}
for (const id of ["oldmail-version", "oldmail-subject", "oldmail-text"]) byId(id).addEventListener("input", scheduleOldMailDraft);
byId("oldmail-reset").addEventListener("click", async () => {
  const confirmed = await confirmAction({
    title: "Standardtext wiederherstellen?",
    eyebrow: "E-MAIL",
    message: "Betreff, Text und Version werden auf den Standard zurückgesetzt. Dein gespeicherter Entwurf geht dabei verloren.",
    confirmLabel: "Zurücksetzen",
    danger: true,
  });
  if (!confirmed) return;
  try {
    const defaults = await api("/admin-api/mail/outdated/draft", { method: "DELETE" });
    clearTimeout(oldMailDraftTimer);
    byId("oldmail-subject").value = defaults.subject;
    byId("oldmail-text").value = defaults.text;
    byId("oldmail-version").value = "2.6.031";
    byId("oldmail-draft-note").textContent = "Standardtext wiederhergestellt.";
    await refreshOldMailRecipients();
  } catch (error) {
    showApiError(error);
  }
});

byId("oldmail-version").addEventListener("input", () => {
  clearTimeout(oldMailTimer);
  oldMailTimer = setTimeout(refreshOldMailRecipients, 400);
});

byId("oldmail-test").addEventListener("click", async (event) => {
  const button = event.currentTarget;
  setButtonBusy(button, true, "Sende …");
  try {
    const to = byId("oldmail-test-to").value.trim();
    await api("/admin-api/mail/outdated/test", { method: "POST", body: JSON.stringify({ ...oldMailBody(), to }) });
    byId("oldmail-note").textContent = `Testmail an ${to} gesendet.`;
    showToast("Testmail gesendet.");
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
});

byId("oldmail-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  await refreshOldMailRecipients();
  const accounts = oldMailRecipients?.accounts ?? 0;
  if (!accounts) {
    showToast("Es gibt keine Empfänger.", "error");
    return;
  }
  const confirmed = await confirmAction({
    title: `Mail an ${accounts.toLocaleString("de-DE")} Account${accounts === 1 ? "" : "s"} senden?`,
    eyebrow: "E-MAIL",
    message: `Betreff: „${byId("oldmail-subject").value.trim()}“. Die Mail geht einzeln an jeden dieser Accounts und lässt sich nicht zurückholen. Eine Testmail an dich selbst hast du vorher geprüft?`,
    confirmLabel: "Jetzt senden",
    danger: true,
  });
  if (!confirmed) return;
  const button = byId("oldmail-send");
  setButtonBusy(button, true, "Sende …");
  try {
    const result = await api("/admin-api/mail/outdated/send", { method: "POST", body: JSON.stringify({ ...oldMailBody(), expectedAccounts: accounts }) });
    const text = result.failed
      ? `${result.sent} von ${result.total} Mails gesendet, ${result.failed} fehlgeschlagen.`
      : `${result.sent} Mails gesendet.`;
    byId("oldmail-note").textContent = text;
    showToast(text, result.failed ? "error" : "success");
  } catch (error) {
    showApiError(error);
    await refreshOldMailRecipients();
  } finally {
    setButtonBusy(button, false);
  }
});
async function loadIptv() {
  const token = state.token;
  try {
    const data = await api("/admin-api/iptv-panel");
    if (token !== state.token) return;
    renderIptv(data);
  } catch (error) {
    if (token !== state.token) return;
    showIptvNotice({ kind: "error", title: "Die Seite konnte nicht geladen werden", text: error.message });
  }
}

function iptvFormValues() {
  return {
    url: byId("iptv-url").value,
    accessCode: byId("iptv-access-code").value,
    apiKey: byId("iptv-api-key").value,
  };
}

byId("iptv-refresh").addEventListener("click", async (event) => {
  const button = event.currentTarget;
  setButtonBusy(button, true, "Abfragen …");
  try {
    renderIptv(await api("/admin-api/iptv-panel/refresh", { method: "POST", body: "{}" }));
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
});

byId("iptv-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const button = byId("iptv-save");
  setButtonBusy(button, true, "Speichern …");
  try {
    const enabled = byId("iptv-enabled-row").querySelector("input").checked;
    const data = await api("/admin-api/iptv-panel/settings", { method: "PUT", body: JSON.stringify({ ...iptvFormValues(), enabled }) });
    renderIptv(data);
    showToast(data.error ? "Gespeichert, aber das Panel meldet einen Fehler." : "Gespeichert.", data.error ? "warning" : "success");
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
});

byId("iptv-test").addEventListener("click", async (event) => {
  const button = event.currentTarget;
  setButtonBusy(button, true, "Teste …");
  const note = byId("iptv-form-note");
  try {
    const result = await api("/admin-api/iptv-panel/test", { method: "POST", body: JSON.stringify(iptvFormValues()) });
    note.textContent = result.ok ? "Verbindung steht: Adresse, Zugangscode und API-Schlüssel werden akzeptiert." : result.error;
    showToast(result.ok ? "Verbindung steht." : result.error, result.ok ? "success" : "error");
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
});

byId("iptv-clear").addEventListener("click", async (event) => {
  const confirmed = await confirmAction({
    title: "Zugang zum Panel entfernen?",
    eyebrow: "IPTV-PANEL",
    message: "Adresse, Zugangscode und API-Schlüssel werden gelöscht und die Abfrage stoppt. Die gesammelten Messwerte und die Rekorde bleiben erhalten.",
    confirmLabel: "Entfernen",
    danger: true,
  });
  if (!confirmed) return;
  const button = event.currentTarget;
  setButtonBusy(button, true, "Entfernen …");
  try {
    renderIptv(await api("/admin-api/iptv-panel/clear", { method: "POST", body: "{}" }));
    byId("iptv-url").value = "";
    showToast("Zugang entfernt.");
  } catch (error) {
    showApiError(error);
  } finally {
    setButtonBusy(button, false);
  }
});

// The app's rule for its Continue Watching row: an entry disappears once it was finished or dismissed after its last
// update (the snapshot keeps the old entry together with the dismissal), and a show appears once, with its newest entry.
function visibleContinueWatching(items, dismissedRaw) {
  const marks = new Map();
  for (const entry of String(dismissedRaw || "").split("|")) {
    const separator = entry.lastIndexOf(",");
    const timestamp = Number(entry.slice(separator + 1));
    if (separator > 0 && Number.isFinite(timestamp)) marks.set(entry.slice(0, separator), timestamp);
  }
  const newest = new Map();
  for (const item of items) {
    if (!item || typeof item !== "object") continue;
    const type = String(item.mediaType || "movie").toLowerCase() === "tv" ? "tv" : "movie";
    const show = `${type}:${Number(item.id || 0)}`;
    const exact = type === "tv" && item.season != null && item.episode != null ? `${show}:${item.season}:${item.episode}` : show;
    const dismissedAt = Math.max(marks.get(exact) || 0, marks.get(show) || 0);
    const updatedAt = Number(item.updatedAtMs || 0);
    if (dismissedAt > 0 && dismissedAt >= updatedAt) continue;
    const existing = newest.get(show);
    if (!existing || updatedAt > Number(existing.updatedAtMs || 0)) newest.set(show, item);
  }
  return [...newest.values()];
}
function measureSelection() {
  return [...document.querySelectorAll("#maintenance-measure-steps [data-measure]")].filter((box) => box.checked).map((box) => box.dataset.measure);
}

function updateMeasureButton() {
  const none = !measureSelection().length;
  byId("maintenance-measure-run").disabled = maintenanceState.measuring || none;
  byId("maintenance-measure-note").textContent = none ? "Bitte mindestens eine Messung wählen." : "";
}

function renderMeasureSteps(measurements) {
  const container = byId("maintenance-measure-steps");
  if (container.hasChildNodes()) return;
  for (const entry of measurements) {
    container.append(maintenanceSwitchRow({ dataName: "measure", key: entry.key, label: entry.label, description: entry.description, checked: true }));
  }
  updateMeasureButton();
}

function renderMeasureResults(outcome) {
  const heading = document.createElement("p");
  heading.className = "maintenance-results-heading";
  heading.textContent = `Gemessen am ${formatDate(outcome.generatedAt)}. Es wurde nichts verändert.`;
  const items = outcome.results.map((result) => {
    const article = document.createElement("article");
    article.className = `maintenance-result${result.error ? " is-error" : ""}`;
    const title = document.createElement("h3");
    title.textContent = result.title;
    article.append(title);
    if (result.error) {
      const error = document.createElement("p");
      error.className = "maintenance-result-error";
      error.textContent = `Fehler: ${result.error}`;
      article.append(error);
      return article;
    }
    if (result.facts.length) article.append(maintenanceFactsList(result.facts));
    for (const note of result.notes) {
      const line = document.createElement("p");
      line.className = "dashboard-note";
      line.textContent = note;
      article.append(line);
    }
    for (const entry of result.tables) {
      const caption = document.createElement("p");
      caption.className = "maintenance-table-title";
      caption.textContent = entry.title;
      const wrap = document.createElement("div");
      wrap.className = "table-wrap";
      const table = document.createElement("table");
      const head = document.createElement("tr");
      for (const column of entry.columns) {
        const cell = document.createElement("th");
        cell.textContent = column;
        head.append(cell);
      }
      const thead = document.createElement("thead");
      thead.append(head);
      const tbody = document.createElement("tbody");
      for (const cells of entry.rows) {
        const row = document.createElement("tr");
        cells.forEach((cell, index) => {
          if (cell && typeof cell === "object" && cell.level) {
            const [label, badgeClass] = syncLevels[cell.level] ?? syncLevels.ok;
            const badge = document.createElement("span");
            badge.className = badgeClass;
            badge.textContent = cell.text || label;
            const levelCell = document.createElement("td");
            levelCell.append(badge);
            row.append(levelCell);
          } else {
            row.append(textCell(cell, index === 0 ? "account-primary" : ""));
          }
        });
        tbody.append(row);
      }
      table.append(thead, tbody);
      wrap.append(table);
      article.append(caption, wrap);
    }
    return article;
  });
  byId("maintenance-measure-results").replaceChildren(heading, ...items);
}

const measureCellText = (cell) => (cell && typeof cell === "object" ? cell.text || cell.level || "" : String(cell ?? ""));

// Semicolons and a BOM, so German Excel opens the file with the right columns and umlauts.
function measurementCsv(outcome) {
  const field = (value) => {
    const text = String(value ?? "");
    return /[;"\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
  };
  const lines = [["Gemessen am", outcome.generatedAt].map(field).join(";"), ""];
  for (const result of outcome.results) {
    lines.push(field(result.title));
    if (result.error) lines.push(["Fehler", result.error].map(field).join(";"));
    for (const fact of result.facts ?? []) lines.push([fact.label, fact.text].map(field).join(";"));
    for (const note of result.notes ?? []) lines.push(field(note));
    for (const table of result.tables ?? []) {
      lines.push("", field(table.title), table.columns.map(field).join(";"));
      for (const row of table.rows) lines.push(row.map((cell) => field(measureCellText(cell))).join(";"));
    }
    lines.push("");
  }
  return `\uFEFF${lines.join("\r\n")}`;
}

function exportMeasurement(format) {
  const outcome = maintenanceState.measurement;
  if (!outcome) return;
  const stamp = new Date(outcome.generatedAt).toISOString().slice(0, 16).replace(/[-:]/g, "").replace("T", "-");
  const [text, type] = format === "csv"
    ? [measurementCsv(outcome), "text/csv;charset=utf-8"]
    : [JSON.stringify(outcome, null, 2), "application/json"];
  const url = URL.createObjectURL(new Blob([text], { type }));
  const link = document.createElement("a");
  link.href = url;
  link.download = `streamnet-messung-${stamp}.${format}`;
  document.body.append(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 10_000);
  // The export is the end of a measurement: the results leave the page and the next one starts clean.
  maintenanceState.measurement = null;
  byId("maintenance-measure-results").replaceChildren();
  byId("maintenance-measure-export-json").disabled = true;
  byId("maintenance-measure-export-csv").disabled = true;
}

async function runMeasurement() {
  const sections = measureSelection();
  if (!sections.length || maintenanceState.measuring) return;
  const button = byId("maintenance-measure-run");
  maintenanceState.measuring = true;
  updateMeasureButton();
  setButtonBusy(button, true, "Wird gemessen…");
  try {
    const outcome = await api("/admin-api/maintenance/measure", { method: "POST", body: JSON.stringify({ sections }) });
    renderMeasureResults(outcome);
    maintenanceState.measurement = outcome;
    byId("maintenance-measure-export-json").disabled = false;
    byId("maintenance-measure-export-csv").disabled = false;
    const failed = outcome.results.filter((result) => result.error).length;
    showToast(failed ? `Messung fertig, ${failed} Teil${failed === 1 ? "" : "e"} fehlgeschlagen.` : "Messung fertig.", failed ? "warning" : "success");
  } catch (error) {
    showApiError(error);
  } finally {
    maintenanceState.measuring = false;
    setButtonBusy(button, false);
    updateMeasureButton();
  }
}

byId("maintenance-steps").addEventListener("input", updateMaintenanceButtons);
byId("maintenance-steps").addEventListener("change", updateMaintenanceButtons);
byId("maintenance-dry-run").addEventListener("click", () => runMaintenance(false));
byId("maintenance-apply").addEventListener("click", () => runMaintenance(true));
byId("maintenance-backup-button").addEventListener("click", downloadBackup);
byId("maintenance-vacuum-plain").addEventListener("click", (event) => runVacuum(null, "plain", event.currentTarget));
byId("maintenance-vacuum-full").addEventListener("click", (event) => runVacuum(null, "full", event.currentTarget));
byId("maintenance-measure-steps").addEventListener("change", updateMeasureButton);
byId("maintenance-measure-run").addEventListener("click", runMeasurement);
byId("maintenance-measure-export-json").addEventListener("click", () => exportMeasurement("json"));
byId("maintenance-measure-export-csv").addEventListener("click", () => exportMeasurement("csv"));

function selectView(view) {
  if (byId("mobile-menu-toggle").getAttribute("aria-expanded") === "true") {
    byId("mobile-menu-toggle").focus();
    setMobileMenuOpen(false);
  }
  document.querySelectorAll(".nav-item").forEach((item) => {
    item.classList.toggle("active", item.dataset.view === view);
  });
  saveNav({ view, accountId: null });
  if (view !== "accounts") resetAccountFilters();
  byId("dashboard-header-actions").classList.toggle(
    "hidden",
    view !== "dashboard",
  );
  byId("account-view").classList.add("hidden");
  byId("dashboard-home-view").classList.toggle("hidden", view !== "dashboard");
  byId("accounts-view").classList.toggle("hidden", view !== "accounts");
  byId("global-view").classList.toggle("hidden", view !== "global");
  byId("audits-view").classList.toggle("hidden", view !== "audits");
  byId("sync-stats-view").classList.toggle("hidden", view !== "sync");
  byId("version-stats-view").classList.toggle("hidden", view !== "versions");
  byId("maintenance-view").classList.toggle("hidden", view !== "maintenance");
  byId("iptv-view").classList.toggle("hidden", view !== "iptv");
  byId("mail-view").classList.toggle("hidden", view !== "mail");
  byId("settings-view").classList.toggle("hidden", view !== "settings");
  const viewTitles = {
    dashboard: "Dashboard",
    accounts: "Accounts",
    sync: "Sync Stats",
    versions: "Version Stats",
    maintenance: "Wartung",
    iptv: "IPTV-Panel",
    mail: "E-Mails",
    settings: "Einstellungen",
    global: "Remote Config",
    audits: "Audit-Protokoll",
  };
  const viewLoaders = {
    dashboard: loadDashboard,
    accounts: loadAccountsPage,
    sync: loadSyncHealth,
    versions: loadVersionStatus,
    maintenance: loadMaintenance,
    iptv: loadIptv,
    mail: loadMail,
    settings: loadSettings,
    global: loadGlobal,
    audits: loadAudits,
  };
  byId("page-title").textContent = viewTitles[view] ?? viewTitles.audits;
  const load = viewLoaders[view] ?? loadAudits;
  const standViews = {
    dashboard: "dashboard-home-view", accounts: "accounts-view", sync: "sync-stats-view", versions: "version-stats-view",
    maintenance: "maintenance-view", mail: "mail-view", settings: "settings-view", global: "global-view", audits: "audits-view",
  };
  load().then(() => markStand(standViews[view])).catch((error) => showToast(error.message, "error"));
}

byId("login-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const errorNode = byId("login-error");
  const submitButton = event.target.querySelector('button[type="submit"]');
  errorNode.textContent = "";
  setButtonBusy(submitButton, true, "Anmelden…");
  try {
    const result = await api("/admin-api/login", {
      method: "POST",
      body: JSON.stringify({
        username: byId("login-username").value,
        password: byId("login-password").value,
      }),
    });
    state.token = result.access_token;
    sessionStorage.setItem("streamnet:admin-token", state.token);
    sessionStorage.removeItem("streamnet:admin-username");
    showDashboard();
    selectView("dashboard");
  } catch (error) {
    errorNode.textContent = error.message;
  } finally {
    setButtonBusy(submitButton, false);
  }
});

byId("logout-button").addEventListener("click", logout);
byId("global-operation").addEventListener("change", updateGlobalFields);
selectGlobalCategory("playlists");
byId("global-playlist-type").addEventListener("change", updateGlobalPlaylistFields);
byId("global-catalog-type").addEventListener("change", updateGlobalCatalogFields);
byId("global-target").addEventListener("change", () => {
  renderTargetDetails(defaultCatalogTargets(byId("global-operation").value));
  if (byId("global-target").value === "streamnet_tv") {
    byId("global-playlist-type").value = "streamnet_tv";
    byId("global-playlist-type").dispatchEvent(new Event("change"));
  }
});
byId("global-form").addEventListener("submit", submitGlobalMutation);
byId("rc-app-save").addEventListener("click", saveRcAppDefaults);
byId("rc-app-apply").addEventListener("click", applyRcAppSettings);
byId("rc-app-reset").addEventListener("click", () => {
  rcApp.draft = {};
  renderRcAppSettings();
});
for (const [id, load] of [
  ["global-refresh", loadGlobal],
  ["dashboard-refresh", loadDashboard],
  ["refresh-button", loadAccountsPage],
  ["sync-stats-refresh", loadSyncHealth],
  ["audits-refresh", loadAudits],
  ["settings-refresh", loadSettings],
  ["version-stats-refresh", loadVersionStatus],
  ["maintenance-refresh", loadMaintenance],
  ["account-refresh-button", () => openAccount(state.selectedAccount.account.id)],
]) {
  byId(id).addEventListener("click", async (event) => {
    const button = event.currentTarget;
    const label = button.querySelector("span");
    button.disabled = true;
    button.classList.add("is-loading");
    button.setAttribute("aria-busy", "true");
    label.textContent = "Aktualisiere...";
    if (id === "refresh-button") state.accounts.offset = 0;
    try {
      await load();
      markStand(button.closest("[id$=\"-view\"]").id);
    } catch (error) {
      showToast(error.message, "error");
    } finally {
      button.disabled = false;
      button.classList.remove("is-loading");
      button.removeAttribute("aria-busy");
      label.textContent = "Aktualisieren";
    }
  });
}
byId("clear-online-filter").addEventListener("click", () => {
  state.onlineOnly = false;
  state.accounts.offset = 0;
  loadAccounts().catch((error) => showToast(error.message, "error"));
});
byId("back-button").addEventListener("click", () => selectView("accounts"));
document.querySelectorAll("[data-goto-view]").forEach((button) => {
  button.addEventListener("click", () => selectView(button.dataset.gotoView));
});
byId("cleanup-orphan-profiles-button").addEventListener("click", cleanupOrphanProfiles);
byId("mutation-operation").addEventListener("change", updateOperationFields);
document.querySelectorAll("[data-acc-tab]").forEach((button) => {
  button.addEventListener("click", () => selectAccountTab(button.dataset.accTab));
});
selectAccountCategory("playlists");
byId("addon-url").addEventListener("blur", () => normalizeAddonLinkField());
byId("mutation-profile").addEventListener("change", () => {
  if (byId("mutation-operation").value === "delete_playlist")
    populatePlaylistSelect();
});
byId("mutation-form").addEventListener("submit", submitMutation);
byId("revoke-sessions-button").addEventListener("click", async (event) => {
  const button = event.currentTarget;
  const confirmed = await confirmAction({
    title: "Alle Sitzungen abmelden",
    message:
      "Alle gültigen Logins dieses Accounts werden abgemeldet. Geräte können sich danach erneut anmelden.",
    confirmLabel: "Sitzungen abmelden",
    danger: true,
  });
  if (!confirmed) return;
  setButtonBusy(button, true, "Wird abgemeldet…");
  try {
    const result = await api(
      `/admin-api/accounts/${encodeURIComponent(state.selectedAccount.account.id)}/sessions/revoke-all`,
      { method: "POST", body: JSON.stringify({}) },
    );
    showToast(`${result.revoked_count} Sitzung(en) abgemeldet.`);
    await openAccount(state.selectedAccount.account.id);
  } catch (error) {
    showToast(error.message, "error");
  } finally {
    setButtonBusy(button, false);
  }
});
byId("reset-offline-devices-button").addEventListener(
  "click",
  async (event) => {
    const button = event.currentTarget;
    const confirmed = await confirmDeletion({
      title: "Offline-Geräte entfernen",
      message:
        "Alle Geräte, die gerade nicht online sind, werden samt ihrer Ereignisse aus der Geräteliste gelöscht. Geräte, die jetzt online sind, bleiben. Profile, Verlauf und Logins sind nicht betroffen. Meldet sich ein Gerät später wieder, erscheint es neu.",
      confirmLabel: "Offline-Geräte entfernen",
    });
    if (!confirmed) return;
    setButtonBusy(button, true, "Wird entfernt…");
    try {
      const result = await api(
        `/admin-api/accounts/${encodeURIComponent(state.selectedAccount.account.id)}/devices/offline`,
        { method: "DELETE" },
      );
      showToast(`${result.removed_devices ?? result.removed_events ?? 0} Offline-Gerät(e) entfernt.`);
      await openAccount(state.selectedAccount.account.id);
    } catch (error) {
      showToast(error.message, "error");
    } finally {
      setButtonBusy(button, false);
    }
  },
);
byId("cleanup-devices-sessions-button").addEventListener(
  "click",
  async (event) => {
    const button = event.currentTarget;
    const confirmed = await confirmAction({
      title: "Alte Ereignisse bereinigen",
      message:
        "Pro Gerät bleibt nur der neueste Ereigniseintrag, ältere werden gelöscht (auch bei Online-Geräten). Logins werden nicht angefasst, niemand wird abgemeldet.",
      confirmLabel: "Bereinigen",
    });
    if (!confirmed) return;
    setButtonBusy(button, true, "Wird bereinigt…");
    try {
      const result = await api(
        `/admin-api/accounts/${encodeURIComponent(state.selectedAccount.account.id)}/devices/cleanup`,
        { method: "POST", body: JSON.stringify({}) },
      );
      showToast(`${result.removed_events || 0} alte Geräte-Event(s) entfernt.`);
      await openAccount(state.selectedAccount.account.id);
    } catch (error) {
      showToast(error.message, "error");
    } finally {
      setButtonBusy(button, false);
    }
  },
);
byId("delete-account-button").addEventListener("click", async (event) => {
  const button = event.currentTarget;
  const account = state.selectedAccount.account;
  const confirmed = await confirmDeletion({
    title: "Konto löschen",
    message: `Das Konto ${account.email} wird samt Cloud-Daten, Sitzungen und Verlauf endgültig gelöscht.`,
    confirmLabel: "Konto endgültig löschen",
  });
  if (!confirmed) return;
  setButtonBusy(button, true, "Wird gelöscht…");
  try {
    await api(`/admin-api/accounts/${encodeURIComponent(account.id)}`, {
      method: "DELETE",
      body: JSON.stringify({ reason: "" }),
    });
    showToast(`Konto ${account.email} wurde gelöscht.`);
    selectView("accounts");
  } catch (error) {
    showToast(error.message, "error");
  } finally {
    setButtonBusy(button, false);
  }
});
byId("copy-payload").addEventListener("click", async () => {
  await navigator.clipboard.writeText(byId("payload-json").textContent);
  showToast("Maskiertes JSON kopiert.");
});
byId("edit-payload-button").addEventListener("click", () => {
  const snapshot = state.selectedAccount?.snapshot;
  if (!snapshot) return;
  byId("payload-viewer").classList.add("hidden");
  byId("payload-edit-data").value = JSON.stringify(snapshot.payload, null, 2);
  byId("payload-edit-message").textContent = "";
  byId("payload-edit-message").className = "message";
  byId("payload-edit-form").classList.remove("hidden");
});
byId("payload-edit-cancel").addEventListener("click", () => {
  byId("payload-edit-form").classList.add("hidden");
  byId("payload-viewer").classList.remove("hidden");
});
byId("snapshot-search").addEventListener("input", (event) => {
  clearTimeout(snapshotViewer.searchTimer);
  snapshotViewer.searchTimer = setTimeout(() => {
    snapshotViewer.query = event.target.value;
    renderSnapshotTree();
  }, 180);
});
byId("snapshot-expand-all").addEventListener("click", () => {
  snapshotViewer.openDepth = Infinity;
  renderSnapshotTree();
});
byId("snapshot-collapse-all").addEventListener("click", () => {
  snapshotViewer.openDepth = 0;
  renderSnapshotTree();
});
byId("snapshot-view-toggle").addEventListener("click", () => {
  snapshotViewer.raw = !snapshotViewer.raw;
  applySnapshotViewMode();
});
byId("payload-edit-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const message = byId("payload-edit-message");
  const submitButton = event.target.querySelector('button[type="submit"]');
  message.className = "message";
  message.textContent = "Änderung wird geprüft…";
  setButtonBusy(submitButton, true, "Wird gespeichert…");
  try {
    let data;
    try {
      data = JSON.parse(byId("payload-edit-data").value);
    } catch {
      throw new Error("Ungültiges JSON.");
    }
    await api(
      `/admin-api/accounts/${encodeURIComponent(state.selectedAccount.account.id)}/snapshot`,
      {
        method: "PATCH",
        body: JSON.stringify({
          operation: "edit_payload",
          data,
          reason: byId("payload-edit-reason").value,
          expectedRevision: state.selectedAccount.snapshot.revision,
        }),
      },
    );
    byId("payload-edit-reason").value = "";
    showToast("Payload gespeichert und protokolliert.");
    await openAccount(state.selectedAccount.account.id);
  } catch (error) {
    message.className = "message error";
    message.textContent =
      error.status === 409
        ? "Der Snapshot wurde inzwischen geändert. Die Ansicht wurde neu geladen."
        : error.message;
    if (error.status === 409)
      await openAccount(state.selectedAccount.account.id);
  } finally {
    setButtonBusy(submitButton, false);
  }
});
document.querySelectorAll("[data-audit-category]").forEach((button) => {
  button.addEventListener("click", () => {
    state.audits.category = button.dataset.auditCategory;
    state.audits.offset = 0;
    document.querySelectorAll("[data-audit-category]").forEach((other) => other.setAttribute("aria-pressed", String(other === button)));
    loadAudits().catch((error) => showToast(error.message, "error"));
  });
});
let auditSearchTimer = null;
byId("audits-search").addEventListener("input", (event) => {
  clearTimeout(auditSearchTimer);
  auditSearchTimer = setTimeout(() => {
    state.audits.q = event.target.value.trim();
    state.audits.offset = 0;
    loadAudits().catch((error) => showToast(error.message, "error"));
  }, 300);
});
byId("clear-audits-button").addEventListener("click", async (event) => {
  const button = event.currentTarget;
  const confirmed = await confirmDeletion({
    title: "Audit-Protokoll leeren",
    message: "Alle Admin-Audit-Einträge werden entfernt.",
    confirmLabel: "Protokoll endgültig leeren",
  });
  if (!confirmed) return;
  setButtonBusy(button, true, "Wird geleert…");
  try {
    const result = await api("/admin-api/audits", { method: "DELETE" });
    showToast(`${result.deleted_count || 0} Audit-Eintrag/Einträge gelöscht.`);
    state.audits.offset = 0;
    await loadAudits();
  } catch (error) {
    showToast(error.message, "error");
  } finally {
    setButtonBusy(button, false);
  }
});
byId("account-search").addEventListener("input", () => {
  window.clearTimeout(state.searchTimer);
  // A search looks through all accounts, so a "devices online" filter from the dashboard must not hide hits.
  state.onlineOnly = false;
  state.accounts.offset = 0;
  state.searchTimer = window.setTimeout(
    () => loadAccounts().catch((error) => showToast(error.message, "error")),
    250,
  );
});
document.querySelectorAll(".nav-item").forEach((item) => {
  item.addEventListener("click", () => selectView(item.dataset.view));
});
document.querySelectorAll("select").forEach(enhanceSelect);

if (state.token) {
  showDashboard();
  const nav = readNav();
  selectView(["dashboard", "accounts", "sync", "versions", "maintenance", "iptv", "mail", "settings", "global", "audits"].includes(nav.view) ? nav.view : "dashboard");
  if (nav.view === "global" && document.querySelector(`[data-rc-tab="${nav.rcTab}"]`)) selectRcTab(nav.rcTab);
  if (nav.view === "accounts" && nav.accountId) {
    openAccount(nav.accountId)
      .then(() => {
        const snapshotReady = Boolean(state.selectedAccount.snapshot);
        if (nav.accountTab in accountTabPanels && (snapshotReady || !accountTabNeedsSnapshot(nav.accountTab))) {
          selectAccountTab(nav.accountTab);
        }
      })
      .catch(() => selectView("accounts"));
  }
}

// Dashboard: cards and boxes can be rearranged by dragging; the order is kept in this browser. Pointer based
// (mouse and pen; touch keeps scrolling) so it also works on buttons and links, which native drag and drop does not.
const dashboardOrderKey = "streamnet.admin.dashboardOrder.v1";
const dashboardSortGroups = [
  {
    container: "#dashboard-home-view",
    key: "page",
    items: [
      ['section[aria-labelledby="versions-title"]', "versions", ".section-heading"],
      ["#metrics", "metrics", null],
      [".device-activity-panel", "devices", ".device-activity-heading"],
      [".version-summary-panel", "version-summary", ".device-activity-heading"],
      [".dashboard-detail-grid:not(.dashboard-activity-grid)", "system-grid", null],
      [".sync-alert-panel", "sync-alert", ".device-activity-heading"],
      [".dashboard-activity-grid", "activity-grid", null],
    ],
  },
  {
    container: "#dashboard-home-view .version-grid",
    key: "versions",
    items: [
      ["#dashboard-backend-release", "backend", "self"],
      ["#dashboard-web-release", "web", "self"],
      ["#dashboard-android-release", "android", "self"],
    ],
  },
  {
    container: "#dashboard-home-view .dashboard-detail-grid:not(.dashboard-activity-grid)",
    key: "system",
    items: [
      ['[aria-labelledby="runtime-title"]', "runtime", ".section-heading"],
      ['[aria-labelledby="cloud-data-title"]', "cloud", ".section-heading"],
      ['[aria-labelledby="resources-title"]', "resources", ".section-heading"],
    ],
  },
  {
    container: "#dashboard-home-view .dashboard-activity-grid",
    key: "activity",
    items: [
      ['[aria-labelledby="recent-accounts-title"]', "accounts", ".section-heading"],
      ['[aria-labelledby="recent-audits-title"]', "audits", ".section-heading"],
    ],
  },
  // The metric cards are rebuilt on every refresh; they are tagged by their label.
  { container: "#metrics", key: "metrics", items: [] },
];
const dashboardDefaultOrder = {};
let dashboardSortDrag = null;
let dashboardResetButton = null;
// Counter-clockwise arrow ("undo"): the layout goes back to how it was delivered.
const resetLayoutIconMarkup =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8"/><path d="M3 3v5h5"/></svg>';

function readDashboardOrder() {
  try {
    const stored = JSON.parse(localStorage.getItem(dashboardOrderKey));
    return stored && typeof stored === "object" ? stored : {};
  } catch {
    return {};
  }
}

function writeDashboardOrder(order) {
  try {
    if (Object.keys(order).length) localStorage.setItem(dashboardOrderKey, JSON.stringify(order));
    else localStorage.removeItem(dashboardOrderKey);
  } catch {
    // Storage can be blocked; the order then only lasts until the page is reloaded.
  }
  dashboardResetButton?.classList.toggle("hidden", !Object.keys(order).length);
}

function dashboardSortItems(container) {
  return [...container.children].filter((child) => child.dataset.sortId);
}

function orderDashboardContainer(container, ids) {
  const items = dashboardSortItems(container);
  const rank = (element) => {
    const index = ids.indexOf(element.dataset.sortId);
    return index === -1 ? ids.length : index;
  };
  const sorted = items
    .map((element, index) => [element, index])
    .sort((a, b) => rank(a[0]) - rank(b[0]) || a[1] - b[1])
    .map(([element]) => element);
  if (sorted.every((element, index) => element === items[index])) return;
  sorted.forEach((element) => container.append(element));
}

function tagDashboardMetrics() {
  const container = byId("metrics");
  if (!container) return;
  for (const card of container.children) {
    card.dataset.sortId = card.querySelector(".metric-label")?.textContent ?? "";
    card.dataset.sortHandle = "self";
    addDashboardGrip(card, true);
  }
  const key = container.dataset.sortContainer;
  if (!(key in dashboardDefaultOrder) && container.children.length) {
    dashboardDefaultOrder[key] = dashboardSortItems(container).map((card) => card.dataset.sortId);
  }
  const saved = readDashboardOrder()[key];
  if (Array.isArray(saved)) orderDashboardContainer(container, saved);
}

function addDashboardGrip(element, onCard) {
  if (element.querySelector(":scope > .sort-grip")) return;
  const grip = document.createElement("span");
  grip.className = onCard ? "sort-grip is-card" : "sort-grip";
  grip.setAttribute("aria-hidden", "true");
  grip.title = "Ziehen, um zu verschieben";
  element.append(grip);
}

function startDashboardSort(event) {
  if (event.button !== 0 || dashboardSortDrag) return;
  const item = event.target.closest?.("[data-sort-id]");
  const container = item?.parentElement;
  if (!item || !container?.dataset.sortContainer) return;
  const handle = item.dataset.sortHandle;
  // A finger also scrolls the page, so on touch only the grip starts a drag (it has touch-action: none).
  const touch = event.pointerType === "touch";
  if (touch || handle !== "self") {
    const grip = event.target.closest(".sort-grip") || (!touch && handle ? event.target.closest(handle) : null);
    if (!grip || !item.contains(grip) || event.target.closest("button, a, input, select, textarea, label")) return;
  }
  dashboardSortDrag = { item, container, startX: event.clientX, startY: event.clientY, active: false, grabX: 0, grabY: 0 };
  document.addEventListener("pointermove", moveDashboardSort);
  document.addEventListener("pointerup", endDashboardSort);
  document.addEventListener("pointercancel", endDashboardSort);
}

function moveDashboardSort(event) {
  const drag = dashboardSortDrag;
  if (!drag) return;
  drag.x = event.clientX;
  drag.y = event.clientY;
  if (!drag.active) {
    if (Math.hypot(drag.x - drag.startX, drag.y - drag.startY) < 6) return;
    drag.active = true;
    const rect = drag.item.getBoundingClientRect();
    drag.grabX = drag.startX - rect.left;
    drag.grabY = drag.startY - rect.top;
    drag.item.classList.add("is-sorting");
    document.body.classList.add("is-sorting-active");
    drag.scrollFrame = requestAnimationFrame(autoScrollDashboardSort);
  }
  event.preventDefault();
  placeDashboardSort();
}

// Moves the dragged element to the slot under the pointer and lets it float at the pointer.
function placeDashboardSort() {
  const { item, container, x, y } = dashboardSortDrag;
  item.style.transform = "none";
  const base = item.getBoundingClientRect();
  for (const element of document.elementsFromPoint(x, y)) {
    let target = element.closest("[data-sort-id]");
    while (target && target.parentElement !== container) target = target.parentElement?.closest("[data-sort-id]") ?? null;
    if (!target || target === item) continue;
    const box = target.getBoundingClientRect();
    const sameRow = Math.abs(box.top - base.top) < 8;
    const before = sameRow ? x < box.left + box.width / 2 : y < box.top + box.height / 2;
    if (before && item.nextElementSibling !== target) container.insertBefore(item, target);
    else if (!before && target.nextElementSibling !== item) target.after(item);
    break;
  }
  item.style.transform = "none";
  const slot = item.getBoundingClientRect();
  item.style.transform =
    "translate(" + (x - dashboardSortDrag.grabX - slot.left) + "px, " + (y - dashboardSortDrag.grabY - slot.top) + "px)";
}

// The page scrolls while the pointer is held near the top or bottom edge, so boxes can be moved across the page.
function autoScrollDashboardSort() {
  const drag = dashboardSortDrag;
  if (!drag?.active) return;
  const edge = 80;
  const speed =
    drag.y < edge ? -Math.ceil((edge - drag.y) / 4) : drag.y > innerHeight - edge ? Math.ceil((drag.y - (innerHeight - edge)) / 4) : 0;
  if (speed) {
    window.scrollBy(0, speed);
    placeDashboardSort();
  }
  drag.scrollFrame = requestAnimationFrame(autoScrollDashboardSort);
}

function endDashboardSort() {
  const drag = dashboardSortDrag;
  dashboardSortDrag = null;
  document.removeEventListener("pointermove", moveDashboardSort);
  document.removeEventListener("pointerup", endDashboardSort);
  document.removeEventListener("pointercancel", endDashboardSort);
  if (!drag?.active) return;
  cancelAnimationFrame(drag.scrollFrame);
  drag.item.classList.remove("is-sorting");
  drag.item.style.transform = "";
  document.body.classList.remove("is-sorting-active");
  const stop = (clickEvent) => {
    clickEvent.preventDefault();
    clickEvent.stopPropagation();
  };
  window.addEventListener("click", stop, { capture: true, once: true });
  setTimeout(() => window.removeEventListener("click", stop, { capture: true }), 50);
  const key = drag.container.dataset.sortContainer;
  const ids = dashboardSortItems(drag.container).map((element) => element.dataset.sortId);
  const order = readDashboardOrder();
  if (JSON.stringify(ids) === JSON.stringify(dashboardDefaultOrder[key])) delete order[key];
  else order[key] = ids;
  writeDashboardOrder(order);
}

function resetDashboardOrder() {
  writeDashboardOrder({});
  for (const [key, ids] of Object.entries(dashboardDefaultOrder)) {
    const container = document.querySelector('[data-sort-container="' + key + '"]');
    if (container) orderDashboardContainer(container, ids);
  }
}

function initDashboardSorting() {
  const saved = readDashboardOrder();
  for (const group of dashboardSortGroups) {
    const container = document.querySelector(group.container);
    if (!container) continue;
    container.dataset.sortContainer = group.key;
    for (const [selector, id, handle] of group.items) {
      const element = container.querySelector(":scope > " + selector);
      if (!element) continue;
      element.dataset.sortId = id;
      if (handle) {
        element.dataset.sortHandle = handle;
        addDashboardGrip(element, handle === "self");
      }
    }
    if (group.items.length) {
      dashboardDefaultOrder[group.key] = dashboardSortItems(container).map((element) => element.dataset.sortId);
      if (Array.isArray(saved[group.key])) orderDashboardContainer(container, saved[group.key]);
    }
  }
  const description = document.querySelector("#dashboard-home-view .dashboard-panel-description");
  if (description) {
    description.append(" ", infoTip("Karten und Boxen lassen sich per Drag & Drop umsortieren: am Griff (⋮⋮) oder an der Überschrift ziehen."));
  }
  const metrics = byId("metrics");
  if (metrics) {
    tagDashboardMetrics();
    new MutationObserver(tagDashboardMetrics).observe(metrics, { childList: true });
  }
  dashboardResetButton = document.createElement("button");
  dashboardResetButton.type = "button";
  dashboardResetButton.className = "button icon-button dashboard-reset hidden";
  dashboardResetButton.title = "Anordnung zurücksetzen: Karten und Boxen wieder in der Standardreihenfolge anzeigen";
  dashboardResetButton.setAttribute("aria-label", "Anordnung zurücksetzen");
  dashboardResetButton.append(svgIcon(resetLayoutIconMarkup));
  dashboardResetButton.addEventListener("click", () => {
    resetDashboardOrder();
    showToast("Anordnung zurückgesetzt.");
  });
  byId("dashboard-header-actions").querySelector(".dashboard-updated").after(dashboardResetButton);
  dashboardResetButton.classList.toggle("hidden", !Object.keys(saved).length);
  document.addEventListener("pointerdown", startDashboardSort);
  document.addEventListener("dragstart", (event) => {
    if (event.target.closest?.('[data-sort-handle="self"]')) event.preventDefault();
  });
}

initDashboardSorting();

// Explanations sit behind a small "i" next to the heading of their card instead of as running text. Any note paragraph
// (see the selector) is hidden and its text becomes the tooltip, also when the text is filled in later by the code.
// A note with data-keep stays visible (state messages the admin has to read); a note that gets data-warn while it is
// being set is shown too (for example "pg_dump is missing").
const tippedNotes = new Map();

function noteHeading(note) {
  for (let parent = note.parentElement; parent && parent !== document.body; parent = parent.parentElement) {
    const heading = parent.querySelector("h1, h2, h3");
    if (heading) return heading;
  }
  return null;
}

function syncNoteTip(note) {
  const tip = tippedNotes.get(note);
  const text = note.textContent.replace(/\s+/g, " ").trim();
  const showText = note.dataset.warn === "1" && Boolean(text);
  note.classList.toggle("is-tipped", !showText);
  tip.hidden = showText || !text;
  tip.dataset.tip = text;
  tip.setAttribute("aria-label", text);
}

const noteObserver = new MutationObserver((records) => {
  for (const note of new Set(records.map((record) => record.target.nodeType === 1 ? record.target.closest("[data-tipped]") : record.target.parentElement?.closest("[data-tipped]")))) {
    if (note && tippedNotes.has(note)) syncNoteTip(note);
  }
});

function tipifyNote(note) {
  if (tippedNotes.has(note) || note.hasAttribute("data-keep")) return;
  // data-tip-for puts the "i" right behind the named button instead of behind the card heading.
  const anchor = note.dataset.tipFor ? document.getElementById(note.dataset.tipFor) : noteHeading(note);
  if (!anchor) return;
  const tip = infoTip("");
  tip.hidden = true;
  if (note.dataset.tipFor) anchor.after(tip);
  else anchor.append(tip);
  note.dataset.tipped = "1";
  tippedNotes.set(note, tip);
  noteObserver.observe(note, { childList: true, characterData: true, subtree: true, attributes: true, attributeFilter: ["data-warn"] });
  syncNoteTip(note);
}

document.querySelectorAll(".dashboard-note, .dashboard-panel-description, [data-acc-panel] p.rc-hint").forEach(tipifyNote);
