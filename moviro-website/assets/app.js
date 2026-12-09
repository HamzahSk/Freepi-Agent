/* MoviRo landing page — release lookup, download links, language switch.
   No build step, no dependencies. Everything here runs in the browser. */
(function () {
  "use strict";

  // ---------------------------------------------------------------- config
  // The release repository. Kept here only; nothing on the page prints it.
  const REPO = "HamzahSk/Freepi-Agent";
  const API = "https://api.github.com/repos/" + REPO + "/releases/latest";
  const LATEST_PAGE = "https://github.com/" + REPO + "/releases/latest";
  const CACHE_KEY = "moviro.release.v1";
  const CACHE_TTL = 15 * 60 * 1000; // 15 minutes, keeps us far from API limits
  const TIMEOUT = 8000;

  const $ = (sel, root) => (root || document).querySelector(sel);
  const $$ = (sel, root) => Array.prototype.slice.call((root || document).querySelectorAll(sel));

  // ------------------------------------------------------------- language
  const LANG_KEY = "moviro.lang";
  const texts = new WeakMap(); // element -> original (Indonesian) innerHTML

  function applyLang(lang) {
    const isEn = lang === "en";
    document.documentElement.lang = isEn ? "en" : "id";
    document.documentElement.dataset.lang = lang;

    $$("[data-en]").forEach((el) => {
      if (!texts.has(el)) texts.set(el, el.innerHTML);
      const id = texts.get(el);
      const en = el.getAttribute("data-en");
      el.innerHTML = isEn ? en : id;
    });

    const toggle = $("#lang-toggle");
    if (toggle) {
      toggle.classList.toggle("is-en", isEn);
      toggle.setAttribute("aria-label", isEn ? "Switch to Indonesian" : "Ganti ke bahasa Inggris");
    }
    try { localStorage.setItem(LANG_KEY, lang); } catch (e) { /* private mode */ }
  }

  function initLang() {
    let saved = null;
    try { saved = localStorage.getItem(LANG_KEY); } catch (e) { /* ignore */ }
    const browser = (navigator.language || "id").toLowerCase().indexOf("en") === 0 ? "en" : "id";
    const start = saved === "en" || saved === "id" ? saved : browser;
    applyLang(start);

    const toggle = $("#lang-toggle");
    if (toggle) {
      toggle.addEventListener("click", () => {
        applyLang(document.documentElement.dataset.lang === "en" ? "id" : "en");
      });
    }
  }

  // -------------------------------------------------------------- releases
  function readCache() {
    try {
      const raw = sessionStorage.getItem(CACHE_KEY);
      if (!raw) return null;
      const parsed = JSON.parse(raw);
      if (!parsed || !parsed.at || Date.now() - parsed.at > CACHE_TTL) return null;
      return parsed.release;
    } catch (e) { return null; }
  }

  function writeCache(release) {
    try { sessionStorage.setItem(CACHE_KEY, JSON.stringify({ at: Date.now(), release: release })); } catch (e) { /* ignore */ }
  }

  function pickApk(assets) {
    const apks = (assets || []).filter((a) => /\.apk$/i.test(a.name || ""));
    if (!apks.length) return null;
    const rank = (name) => {
      const n = (name || "").toLowerCase();
      if (n.indexOf("universal") > -1) return 0;    // works on every device
      if (n.indexOf("arm64") > -1) return 1;        // practically every modern phone
      if (n.indexOf("armeabi") > -1) return 2;
      if (n.indexOf("x86") > -1) return 3;
      return 4;
    };
    return apks.slice().sort((a, b) => rank(a.name) - rank(b.name))[0];
  }

  function formatSize(bytes) {
    if (!bytes || bytes < 0) return null;
    const mb = bytes / (1024 * 1024);
    const lang = document.documentElement.dataset.lang === "en" ? "en-US" : "id-ID";
    const n = mb.toLocaleString(lang, { minimumFractionDigits: 1, maximumFractionDigits: 1 });
    return "APK " + n + " MB";
  }

  function applyRelease(release) {
    if (!release) return;
    const version = (release.tag_name || "").replace(/^v/i, "");
    const apk = pickApk(release.assets);
    const sums = (release.assets || []).filter((a) => /sha256sums\.txt$/i.test(a.name || ""))[0];
    const url = apk ? apk.browser_download_url : release.html_url || LATEST_PAGE;

    $$("[data-version]").forEach((el) => { el.textContent = "v" + version; });

    const sizeText = apk ? formatSize(apk.size) : null;
    if (sizeText) $$("[data-apk-size]").forEach((el) => { el.textContent = sizeText; });

    $$("[data-download]").forEach((a) => {
      a.href = url;
      a.setAttribute("rel", "noopener");
      a.setAttribute("download", "");
      if (apk && apk.name) a.setAttribute("title", apk.name);
    });

    const checksums = $("[data-checksums]");
    if (checksums) {
      if (sums && sums.browser_download_url) {
        checksums.href = sums.browser_download_url;
      } else {
        const line = checksums.closest(".checksum");
        if (line) line.hidden = true;
      }
    }

    const app = document.querySelector('script[type="application/ld+json"]');
    if (app) {
      try {
        const data = JSON.parse(app.textContent);
        data.softwareVersion = version || data.softwareVersion;
        data.downloadUrl = url;
        app.textContent = JSON.stringify(data);
      } catch (e) { /* keep static JSON-LD */ }
    }
  }

  function loadRelease() {
    // Safe default first: the button already works without JavaScript.
    $$("[data-download]").forEach((a) => {
      if (!a.getAttribute("href") || a.getAttribute("href").charAt(0) === "#") a.href = LATEST_PAGE;
    });

    const cached = readCache();
    if (cached) { applyRelease(cached); return; }

    const canFetch = typeof fetch === "function" && typeof AbortController === "function";
    if (!canFetch) return;

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), TIMEOUT);
    fetch(API, { signal: controller.signal, headers: { Accept: "application/vnd.github+json" } })
      .then((res) => (res.ok ? res.json() : null))
      .then((release) => {
        if (!release || release.draft) return;
        writeCache(release);
        applyRelease(release);
      })
      .catch(() => { /* offline or rate limited: keep the safe defaults */ })
      .then(() => clearTimeout(timer));
  }

  // ------------------------------------------------------------------ misc
  function initYear() {
    const el = $("#year");
    if (el) el.textContent = String(new Date().getFullYear());
  }

  function init() {
    initLang();
    initYear();
    loadRelease();
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();
