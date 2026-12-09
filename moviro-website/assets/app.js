(function () {
  "use strict";

  const REPO = "HamzahSk/Freepi-Agent";
  const RELEASES_URL = `https://github.com/${REPO}/releases`;
  const API = `https://api.github.com/repos/${REPO}/releases/latest`;
  const CACHE_KEY = "moviro.release.v2";
  const CACHE_TTL = 15 * 60 * 1000;
  const TIMEOUT = 8000;
  const LANG_KEY = "moviro.lang";
  const toggle = document.querySelector("#lang-toggle");
  const translations = Array.from(document.querySelectorAll("[data-en], [data-en-label]"), (element) => {
    const label = element.dataset.enLabel;
    const attribute = label ? "aria-label" : element.tagName === "META" ? "content" : null;
    return {
      element,
      attribute,
      id: attribute ? element.getAttribute(attribute) : element.textContent,
      en: label || element.dataset.en,
    };
  });
  let apkSize = null;

  function renderSize() {
    if (apkSize === null) return;

    const locale = document.documentElement.lang === "en" ? "en-US" : "id-ID";
    const size = (apkSize / 1_000_000).toLocaleString(locale, {
      minimumFractionDigits: 1,
      maximumFractionDigits: 1,
    });
    for (const element of document.querySelectorAll("[data-apk-size]")) {
      element.textContent = `APK ${size} MB`;
      element.hidden = false;
    }
  }

  function applyLanguage(lang) {
    document.documentElement.lang = lang;
    for (const { element, attribute, id, en } of translations) {
      const text = lang === "en" ? en : id;
      if (attribute) element.setAttribute(attribute, text);
      else element.textContent = text;
    }
    toggle.setAttribute("aria-label", lang === "en" ? "Switch to Indonesian" : "Ganti ke bahasa Inggris");
    renderSize();
  }

  function initLanguage() {
    let lang = "id";
    try {
      if (localStorage.getItem(LANG_KEY) === "en") lang = "en";
    } catch {}
    applyLanguage(lang);
    toggle.addEventListener("click", () => {
      const next = document.documentElement.lang === "id" ? "en" : "id";
      applyLanguage(next);
      try {
        localStorage.setItem(LANG_KEY, next);
      } catch {}
    });
    toggle.hidden = false;
  }

  function normalizeRelease(release) {
    const tag = release?.tag_name;
    if (typeof tag !== "string" || tag.length > 64 || tag !== tag.trim() ||
        !/^v\d+\.\d+\.\d+(?:-[A-Za-z0-9][A-Za-z0-9.-]*)?$/.test(tag) ||
        release.draft || release.prerelease || !Array.isArray(release.assets)) return null;

    const prefix = `${RELEASES_URL}/download/${tag}/`;
    let universal;
    let arm64;
    let checksums;
    for (const asset of release.assets) {
      const name = asset?.name;
      if (typeof name !== "string" || name !== name.trim() ||
          !/^[a-z0-9][a-z0-9._-]{0,127}$/i.test(name) ||
          (asset.state !== undefined && asset.state !== "uploaded")) continue;

      const url = `${prefix}${name}`;
      if (asset.browser_download_url !== url) continue;

      const safeAsset = {
        name,
        browser_download_url: url,
        size: Number.isSafeInteger(asset.size) && asset.size > 0 ? asset.size : null,
      };
      const lowerName = name.toLowerCase();
      if (lowerName === "sha256sums.txt") {
        checksums ??= safeAsset;
      } else if (lowerName.endsWith(".apk")) {
        if (/(^|[._-])universal[._-]/.test(lowerName)) universal ??= safeAsset;
        else if (/(^|[._-])arm64-v8a[._-]/.test(lowerName)) arm64 ??= safeAsset;
      }
    }
    return { tag_name: tag, assets: [universal ?? arm64, checksums].filter(Boolean) };
  }

  function readCache() {
    try {
      const cached = JSON.parse(sessionStorage.getItem(CACHE_KEY));
      if (!Number.isSafeInteger(cached?.at)) return null;
      const age = Date.now() - cached.at;
      return age >= 0 && age < CACHE_TTL ? normalizeRelease(cached.release) : null;
    } catch {
      return null;
    }
  }

  function writeCache(release) {
    try {
      sessionStorage.setItem(CACHE_KEY, JSON.stringify({ at: Date.now(), release }));
    } catch {}
  }

  function renderRelease(release) {
    const checksums = release.assets.find((asset) => asset.name.toLowerCase() === "sha256sums.txt");
    if (checksums) {
      document.querySelector("[data-checksums]").href = checksums.browser_download_url;
      document.querySelector("[data-checksum-row]").hidden = false;
    }

    const apk = release.assets.find((asset) => asset.name.toLowerCase().endsWith(".apk"));
    if (!apk) return;

    for (const element of document.querySelectorAll("[data-download]")) {
      element.href = apk.browser_download_url;
    }
    for (const element of document.querySelectorAll("[data-version]")) {
      element.textContent = release.tag_name;
      element.hidden = false;
    }
    apkSize = apk.size;
    renderSize();
    document.querySelector("[data-release-fallback]").hidden = true;
    document.querySelector("[data-release-page]").hidden = false;
  }

  async function loadRelease() {
    const cached = readCache();
    if (cached) {
      renderRelease(cached);
      return;
    }
    if (typeof fetch !== "function" || typeof AbortController !== "function") return;

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), TIMEOUT);
    let release;
    try {
      const response = await fetch(API, {
        signal: controller.signal,
        headers: { Accept: "application/vnd.github+json" },
        credentials: "omit",
        referrerPolicy: "no-referrer",
        redirect: "error",
      });
      if (!response.ok) return;
      release = normalizeRelease(await response.json());
    } catch {
      return;
    } finally {
      clearTimeout(timer);
    }

    if (!release) return;
    writeCache(release);
    renderRelease(release);
  }

  initLanguage();
  document.querySelector("#year").textContent = String(new Date().getFullYear());
  loadRelease();
})();
