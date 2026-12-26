(function () {
  "use strict";

  const REPO = "HamzahSk/Freepi-Agent";
  const RELEASES_URL = `https://github.com/${REPO}/releases`;
  const API = `https://api.github.com/repos/${REPO}/releases`;
  const CACHE_KEY = "moviro.releases.v3";
  const CACHE_TTL = 15 * 60 * 1000;
  const TIMEOUT = 12000;
  const LANG_KEY = "moviro.lang";
  const toggle = document.querySelector("#lang-toggle");
  const list = document.querySelector("[data-releases]");
  const status = document.querySelector("[data-release-status]");
  const retry = document.querySelector("[data-release-retry]");
  const translations = Array.from(document.querySelectorAll("[data-en], [data-en-label], [data-en-alt]"), (element) => {
    const label = element.dataset.enLabel;
    const attribute = label ? "aria-label" : element.dataset.enAlt ? "alt" : element.tagName === "META" ? "content" : null;
    return { element, attribute, id: attribute ? element.getAttribute(attribute) : element.textContent, en: label || element.dataset.enAlt || element.dataset.en };
  });
  let releases = [];
  let loadState = "loading";
  let loading = false;

  function text(id, en) { return document.documentElement.lang === "en" ? en : id; }
  function sizeLabel(size) {
    if (size === null) return text("Ukuran tidak tersedia", "Size unavailable");
    return `${(size / 1_000_000).toLocaleString(document.documentElement.lang === "en" ? "en-US" : "id-ID", {
      minimumFractionDigits: 1, maximumFractionDigits: 1,
    })} MB`;
  }
  function node(tag, content, className) {
    const element = document.createElement(tag);
    if (content !== undefined) element.textContent = content;
    if (className) element.className = className;
    return element;
  }

  function applyLanguage(lang) {
    document.documentElement.lang = lang;
    for (const { element, attribute, id, en } of translations) {
      if (attribute) element.setAttribute(attribute, lang === "en" ? en : id);
      else element.textContent = lang === "en" ? en : id;
    }
    toggle.setAttribute("aria-label", text("Ganti ke bahasa Inggris", "Switch to Indonesian"));
    renderReleases();
  }

  function initLanguage() {
    let lang = "id";
    try { if (localStorage.getItem(LANG_KEY) === "en") lang = "en"; } catch {}
    applyLanguage(lang);
    toggle.addEventListener("click", () => {
      const next = document.documentElement.lang === "id" ? "en" : "id";
      applyLanguage(next);
      try { localStorage.setItem(LANG_KEY, next); } catch {}
    });
    toggle.hidden = false;
  }

  function normalizeRelease(release) {
    const tag = release?.tag_name;
    if (typeof tag !== "string" || tag.length > 128 ||
        !/^v?\d+\.\d+\.\d+(?:-[A-Za-z0-9][A-Za-z0-9.-]*)?(?:\+[A-Za-z0-9][A-Za-z0-9.-]*)?$/.test(tag) ||
        release.draft || !Array.isArray(release.assets)) return null;
    const assets = [];
    const names = new Set();
    for (const asset of release.assets) {
      const name = asset?.name;
      if (typeof name !== "string" || !/^[a-z0-9][a-z0-9._-]{0,254}$/i.test(name) ||
          (asset.state !== undefined && asset.state !== "uploaded") || names.has(name)) continue;
      if (!/\.apk$/i.test(name) && !/^moviro-desktop-windows-.*\.zip$/i.test(name) && name.toLowerCase() !== "sha256sums.txt") continue;
      // Only link to uploaded assets belonging to this exact release and repository.
      const url = `${RELEASES_URL}/download/${encodeURIComponent(tag)}/${encodeURIComponent(name)}`;
      if (asset.browser_download_url !== url) continue;
      names.add(name);
      assets.push({ name, browser_download_url: url, size: Number.isSafeInteger(asset.size) && asset.size > 0 ? asset.size : null });
    }
    const published = typeof release.published_at === "string" && Number.isFinite(Date.parse(release.published_at))
      ? release.published_at : null;
    return {
      tag_name: tag, prerelease: release.prerelease === true, published_at: published,
      body: typeof release.body === "string" ? release.body : "", assets,
    };
  }

  function versionParts(release) {
    return release.tag_name.replace(/^v/, "").split("+")[0].split(/-(.*)/s);
  }
  function compareVersions(a, b) {
    const [baseA, preA] = versionParts(a);
    const [baseB, preB] = versionParts(b);
    const left = baseA.split(".").map(Number), right = baseB.split(".").map(Number);
    for (let i = 0; i < 3; i++) if (left[i] !== right[i]) return right[i] - left[i];
    if (!preA || !preB) return preA ? 1 : preB ? -1 : 0;
    const x = preA.split("."), y = preB.split(".");
    for (let i = 0; i < Math.max(x.length, y.length); i++) {
      if (x[i] === y[i]) continue;
      if (x[i] === undefined) return 1;
      if (y[i] === undefined) return -1;
      const nx = /^\d+$/.test(x[i]), ny = /^\d+$/.test(y[i]);
      if (nx && ny) return Number(y[i]) - Number(x[i]);
      if (nx !== ny) return nx ? 1 : -1;
      return x[i] < y[i] ? 1 : -1;
    }
    return 0;
  }
  function orderedReleases(items) {
    return Array.from(new Map(items.map((item) => [item.tag_name, item])).values()).sort(compareVersions);
  }

  function variant(asset) {
    const name = asset.name.toLowerCase();
    for (const abi of ["universal", "arm64-v8a", "armeabi-v7a", "x86_64", "x86"]) {
      if (new RegExp(`(?:^|[._-])${abi}[._-]`).test(name)) return abi;
    }
    return null;
  }
  function isDebugApk(asset) { return /(?:^|[._-])debug[._-]/i.test(asset.name); }
  function desktopAsset(release) {
    return release?.assets.find((asset) => /^moviro-desktop-windows-.*\.zip$/i.test(asset.name)) || null;
  }
  function apkAssets(release) {
    const order = ["universal", "arm64-v8a", "armeabi-v7a", "x86_64", "x86", null];
    return release.assets.filter((asset) => /\.apk$/i.test(asset.name))
      .sort((a, b) => Number(isDebugApk(a)) - Number(isDebugApk(b)) || order.indexOf(variant(a)) - order.indexOf(variant(b)) || a.name.localeCompare(b.name));
  }
  function variantLabel(asset) {
    const label = ({
      universal: text("Universal · Semua arsitektur", "Universal · All architectures"),
      "arm64-v8a": "ARM64 · arm64-v8a", "armeabi-v7a": "ARM 32-bit · armeabi-v7a",
      x86_64: "Intel 64-bit · x86_64", x86: "Intel 32-bit · x86",
    })[variant(asset)] || text("APK · Arsitektur tidak ditentukan", "APK · Architecture unspecified");
    return isDebugApk(asset) ? `Debug · ${label}` : label;
  }

  function changelog(body) {
    // Generated release bodies append download/build metadata after the actual changelog.
    const notes = body.split(/^#{1,3}\s+(?:Downloads|Build|Install)\s*\r?$/im)[0];
    return notes
      .replace(/!\[([^\]]*)\]\([^\n)]*\)/g, "$1")
      .replace(/\[([^\]]+)\]\([^\n)]*\)/g, "$1")
      .replace(/^\s*\[[^\]]+\]:\s*https?:\/\/.*$/gm, "")
      .replace(/(?:https?:\/\/)?(?:www\.)?(?:github\.com|api\.github\.com|raw\.githubusercontent\.com)\/[^\s<>)]*/gi, "")
      .replace(/@?HamzahSk\b/gi, "")
      .replace(/\*\*([^*]+)\*\*/g, "$1").replace(/`([^`]+)`/g, "$1")
      .replace(/^\s*\*?\*?Full Changelog\*?\*?:\s*$/gim, "").trim();
  }
  function appendNotes(parent, body) {
    const value = changelog(body);
    if (!value) { parent.append(node("p", text("Catatan rilis belum tersedia.", "Release notes are not available yet."))); return; }
    // Render text with native DOM nodes; release Markdown/HTML never becomes executable HTML.
    for (const block of value.split(/\n\s*\n/)) {
      const heading = /^(#{1,6})\s+(.+)$/.exec(block.trim());
      parent.append(node(heading ? "h4" : "p", heading ? heading[2] : block.trim()));
    }
  }

  function readCache() {
    try {
      const cached = JSON.parse(sessionStorage.getItem(CACHE_KEY));
      const age = Date.now() - cached.at;
      if (!Number.isSafeInteger(cached.at) || age < 0 || age >= CACHE_TTL || !Array.isArray(cached.releases)) return [];
      return orderedReleases(cached.releases.map(normalizeRelease).filter(Boolean));
    } catch { return []; }
  }
  function writeCache(items) {
    try { sessionStorage.setItem(CACHE_KEY, JSON.stringify({ at: Date.now(), releases: items })); } catch {}
  }

  function renderReleases() {
    const openTags = new Set(Array.from(list.querySelectorAll("details[open]"), (item) => item.dataset.tag));
    list.replaceChildren();
    const latest = releases.find((release) => !release.prerelease && !versionParts(release)[1]);
    for (const release of releases) {
      const card = node("article", undefined, "release-card");
      const header = node("header", undefined, "release-header");
      header.append(node("h3", `MoviRo ${release.tag_name}`, "mono"));
      if (release === latest) header.append(node("span", text("Stabil terbaru", "Latest stable"), "release-badge"));
      else if (release.prerelease || versionParts(release)[1]) header.append(node("span", text("Prarilis · Uji coba", "Prerelease · Preview"), "release-badge release-preview"));
      else header.append(node("span", text("Stabil", "Stable"), "release-badge"));
      if (release.published_at) {
        const date = node("time", new Intl.DateTimeFormat(document.documentElement.lang === "en" ? "en-GB" : "id-ID", {
          day: "numeric", month: "long", year: "numeric", timeZone: "UTC",
        }).format(new Date(release.published_at)));
        date.dateTime = release.published_at;
        header.append(date);
      }
      card.append(header);
      const apks = apkAssets(release);
      if (apks.length) {
        const assets = node("ul", undefined, "release-assets");
        for (const asset of apks) {
          const recommended = release === latest && variant(asset) === "universal" && !isDebugApk(asset);
          const item = node("li", undefined, isDebugApk(asset) ? "release-debug" : recommended ? "release-recommended" : undefined);
          const link = node("a", undefined, "release-apk");
          link.href = asset.browser_download_url;
          link.rel = "noreferrer";
          if (recommended) link.append(node("span", text("Direkomendasikan", "Recommended"), "apk-recommendation"));
          link.append(node("strong", variantLabel(asset)), node("span", asset.name, "mono"),
            node("span", `${text("Unduh", "Download")} · ${sizeLabel(asset.size)}`));
          if (variant(asset) === "universal") {
            link.append(node("span", text("Pilih ini jika belum tahu arsitektur perangkatmu.", "Choose this if you are unsure of your device architecture."), "apk-guidance"));
          } else if (variant(asset) === "arm64-v8a") {
            link.append(node("span", text("Untuk kebanyakan perangkat Android modern dengan dukungan aplikasi ARM 64-bit.", "For most modern Android devices that support 64-bit ARM apps."), "apk-guidance"));
          }
          link.setAttribute("aria-label", `${recommended ? text("Direkomendasikan · ", "Recommended · ") : ""}${text("Unduh", "Download")} MoviRo ${release.tag_name} · ${variantLabel(asset)} · ${sizeLabel(asset.size)}`);
          item.append(link);
          assets.append(item);
        }
        card.append(assets);
      } else card.append(node("p", text("Belum ada APK pada rilis ini.", "No APK is attached to this release yet."), "muted"));
      const desktop = desktopAsset(release);
      if (desktop) {
        const assets = node("ul", undefined, "release-assets");
        const item = node("li", undefined, release === latest ? "release-recommended" : undefined);
        const link = node("a", undefined, "release-apk");
        link.href = desktop.browser_download_url;
        link.rel = "noreferrer";
        if (release === latest) link.append(node("span", text("Baru · Desktop", "New · Desktop"), "apk-recommendation"));
        link.append(node("strong", text("Windows Desktop · ZIP", "Windows Desktop · ZIP")), node("span", desktop.name, "mono"),
          node("span", `${text("Unduh", "Download")} · ${sizeLabel(desktop.size)}`),
          node("span", text("Ekstrak ZIP lalu jalankan MoviRoDesktop.exe. Tanpa installer.", "Extract the ZIP and run MoviRoDesktop.exe. No installer needed."), "apk-guidance"));
        link.setAttribute("aria-label", `${text("Unduh", "Download")} MoviRo Desktop ${release.tag_name} · Windows · ${sizeLabel(desktop.size)}`);
        item.append(link);
        assets.append(item);
        card.append(assets);
      }
      const checksums = release.assets.find((asset) => asset.name.toLowerCase() === "sha256sums.txt");
      if (checksums) {
        const link = node("a", text("Unduh SHA256SUMS.txt", "Download SHA256SUMS.txt"), "release-link");
        link.href = checksums.browser_download_url;
        link.rel = "noreferrer";
        card.append(link);
      }
      const details = node("details", undefined, "release-notes");
      details.dataset.tag = release.tag_name;
      details.open = openTags.has(release.tag_name) || (openTags.size === 0 && release === latest);
      details.append(node("summary", text("Catatan perubahan", "Changelog")));
      const notes = node("div", undefined, "release-notes-body");
      appendNotes(notes, release.body);
      details.append(notes);
      card.append(details);
      list.append(card);
    }

    // Primary buttons choose a stable APK; prereleases remain explicit choices in the list.
    const primary = latest && apkAssets(latest).find((asset) => !isDebugApk(asset));
    for (const element of document.querySelectorAll("[data-download]")) element.href = primary ? primary.browser_download_url : "#rilis";
    const desktopPrimary = latest && desktopAsset(latest);
    for (const element of document.querySelectorAll("[data-download-desktop]")) element.href = desktopPrimary ? desktopPrimary.browser_download_url : "#rilis";
    for (const element of document.querySelectorAll("[data-version]")) {
      element.textContent = latest ? latest.tag_name : "";
      element.hidden = !latest;
    }
    for (const element of document.querySelectorAll("[data-apk-size]")) {
      element.textContent = primary ? `APK ${sizeLabel(primary.size)}` : "";
      element.hidden = !primary || primary.size === null;
    }
    document.querySelector("[data-release-fallback]").hidden = !!primary;
    const checksums = latest?.assets.find((asset) => asset.name.toLowerCase() === "sha256sums.txt");
    document.querySelector("[data-checksum-row]").hidden = !checksums;
    if (checksums) document.querySelector("[data-checksums]").href = checksums.browser_download_url;

    const messages = {
      loading: text("Memeriksa daftar rilis…", "Checking releases…"),
      cached: text("Menampilkan data tersimpan; memeriksa pembaruan…", "Showing saved releases; checking for updates…"),
      partial: text("Sebagian rilis sudah dimuat; memuat versi lainnya…", "Some releases loaded; fetching more versions…"),
      ready: text(`${releases.length} versi dirilis · Catatan perubahan dari rilis resmi.`, `${releases.length} released versions · Changelog from official releases.`),
      empty: text("Belum ada versi yang dirilis.", "No versions have been released yet."),
      error: releases.length ? text("Pembaruan daftar belum berhasil. Data di bawah mungkin belum lengkap atau terbaru. Coba lagi.", "Could not refresh releases. The list below may be incomplete or out of date. Try again.")
        : text("Daftar rilis belum bisa dimuat. Periksa koneksi lalu coba lagi.", "Could not load releases. Check your connection and try again."),
    };
    status.textContent = messages[loadState];
    retry.hidden = loadState !== "error";
    retry.disabled = loading;
  }

  async function loadReleases() {
    if (loading) return;
    loading = true;
    loadState = releases.length ? "cached" : "loading";
    renderReleases();
    const collected = [];
    try {
      for (let page = 1; ; page++) {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), TIMEOUT);
        let data;
        try {
          const response = await fetch(`${API}?per_page=100&page=${page}`, {
            signal: controller.signal, headers: { Accept: "application/vnd.github+json" },
            credentials: "omit", referrerPolicy: "no-referrer", redirect: "error", cache: "no-cache",
          });
          if (!response.ok) throw new Error("Release request failed");
          data = await response.json();
          if (!Array.isArray(data)) throw new Error("Invalid releases response");
        } finally { clearTimeout(timer); }
        collected.push(...data.map(normalizeRelease).filter(Boolean));
        releases = orderedReleases(collected);
        if (data.length < 100) break;
        loadState = "partial";
        renderReleases();
      }
      loadState = releases.length ? "ready" : "empty";
      writeCache(releases);
    } catch { loadState = "error"; }
    finally { loading = false; renderReleases(); }
  }

  releases = readCache();
  initLanguage();
  document.querySelector("#year").textContent = String(new Date().getFullYear());
  retry.addEventListener("click", loadReleases);
  loadReleases();
})();
