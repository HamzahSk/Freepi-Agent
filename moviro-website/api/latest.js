"use strict";

const RELEASES = "https://github.com/HamzahSk/Freepi-Agent/releases";
const API = "https://api.github.com/repos/HamzahSk/Freepi-Agent/releases/latest";

export function releaseMetadata(release) {
  const match = /^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/.exec(release?.tag_name);
  if (!match || release.draft || release.prerelease || !Array.isArray(release.assets)) return null;
  const [major, minor, patch] = match.slice(1).map(Number);
  const versionCode = major * 1000000 + minor * 10000 + patch * 100 + 99;
  if (minor > 99 || patch > 99 || !Number.isSafeInteger(versionCode) || versionCode > 2100000000) return null;
  const hasApk = release.assets.some((asset) => {
    const name = asset?.name;
    return typeof name === "string" && /^[a-z0-9][a-z0-9._-]{0,250}\.apk$/i.test(name) &&
      !/(?:^|[._-])debug[._-]/i.test(name) && asset.state === "uploaded" &&
      asset.browser_download_url === `${RELEASES}/download/${release.tag_name}/${name}`;
  });
  if (!hasApk) return null;
  const notes = (typeof release.body === "string" ? release.body : "")
    .split(/^#{1,3}\s+(?:Downloads|Build|Install)\s*\r?$/im)[0]
    .replace(/!\[([^\]]*)\]\([^\n)]*\)/g, "$1")
    .replace(/\[([^\]]+)\]\([^\n)]*\)/g, "$1")
    .replace(/^\s*\[[^\]]+\]:\s*https?:\/\/.*$/gm, "")
    .replace(/(?:https?:\/\/)?(?:www\.)?(?:github\.com|api\.github\.com|raw\.githubusercontent\.com)\/[^\s<>)]*/gi, "")
    .replace(/@?HamzahSk\b/gi, "")
    .replace(/^#{1,6}\s+/gm, "")
    .replace(/\*\*([^*]+)\*\*/g, "$1").replace(/`([^`]+)`/g, "$1")
    .replace(/^\s*\*?\*?Full Changelog\*?\*?:\s*$/gim, "").trim().slice(0, 24000);
  return { version: match.slice(1).join("."), versionCode, notes };
}

export function createHandler(fetchRelease = fetch) {
  return async function handler(req, res) {
    if (req.method !== "GET") {
      res.setHeader("Allow", "GET");
      return res.status(405).json({ error: "Method not allowed" });
    }
    try {
      const response = await fetchRelease(API, {
        headers: { Accept: "application/vnd.github+json", "User-Agent": "MoviRo-Website" },
        signal: AbortSignal.timeout(8000), redirect: "error",
      });
      if (!response.ok) throw new Error("Release unavailable");
      const metadata = releaseMetadata(await response.json());
      if (!metadata) throw new Error("No installable stable release");
      // Shared CDN cache avoids a GitHub lookup for every device's daily check.
      res.setHeader("Cache-Control", "public, max-age=300, s-maxage=3600, stale-while-revalidate=86400");
      return res.status(200).json(metadata);
    } catch {
      res.setHeader("Cache-Control", "public, max-age=60, s-maxage=60");
      return res.status(503).json({ error: "Release temporarily unavailable" });
    }
  };
}

export default createHandler();
