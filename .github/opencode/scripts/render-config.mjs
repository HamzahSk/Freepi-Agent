#!/usr/bin/env node
/**
 * Merender konfigurasi opencode untuk satu run CI.
 *
 * Basis konfigurasi ada di `.github/opencode/opencode.json` (satu sumber kebenaran).
 * Script ini hanya menambahkan hal-hal yang bergantung pada environment runner:
 *
 *   OPENCODE_MODEL        menimpa `model` (mis. "agentrouter/gpt-6.3-astra")
 *   OPENCODE_PROVIDER_NPM menimpa paket SDK provider (mis. "@ai-sdk/openai" untuk
 *                         Responses API, "@ai-sdk/openai-compatible" untuk
 *                         chat/completions). Kosong = pakai isi opencode.json
 *   GITHUB_MCP_TOKEN      kalau kosong, entri MCP `github` dibuang supaya opencode
 *                         tidak mencoba konek dengan token kosong
 *   OPENCODE_MCP_WRITE    "true" -> MCP `github-write` (non read-only) diaktifkan
 *   OPENCODE_PLAN_FILE    path berisi rencana yang disetujui; isinya disuntikkan ke
 *                         agent `ci-apply` lewat {file:...} (tidak pernah di-inline
 *                         ke JSON, jadi aman dari substitusi/escape)
 *   OPENCODE_CONFIG       (output) path hasil render, juga ditulis ke $GITHUB_ENV
 *
 * Pemakaian:
 *   node .github/opencode/scripts/render-config.mjs [--print]
 */
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import process from "node:process";

const repoRoot = process.env.GITHUB_WORKSPACE || process.cwd();
const basePath = process.env.OPENCODE_BASE_CONFIG || path.join(repoRoot, ".github/opencode/opencode.json");
const outDir = process.env.RUNNER_TEMP || os.tmpdir();
const outPath = path.join(outDir, "opencode.config.json");

const log = (msg) => console.log(`[opencode-config] ${msg}`);
const die = (msg) => {
  console.error(`[opencode-config] error: ${msg}`);
  process.exit(1);
};

let raw;
try {
  raw = fs.readFileSync(basePath, "utf8");
} catch (error) {
  die(`tidak bisa membaca ${basePath}: ${error.message}`);
}

let config;
try {
  config = JSON.parse(raw);
} catch (error) {
  die(`${basePath} bukan JSON valid: ${error.message}`);
}

const report = [];

/**
 * `{file:...}` di-resolve relatif terhadap folder file config. Karena hasil render
 * ditulis ke $RUNNER_TEMP, semua referensi relatif harus dijadikan absolut dulu —
 * kalau tidak opencode akan mencari $RUNNER_TEMP/prompts/plan.md dan gagal.
 */
const baseDir = path.dirname(path.resolve(basePath));
function absolutize(value) {
  if (typeof value === "string") {
    return value.replace(/\{file:([^}]+)\}/g, (token, rawPath) => {
      const filePath = rawPath.trim();
      if (filePath.startsWith("~/") || filePath.startsWith("/")) return token;
      const absolute = path.resolve(baseDir, filePath);
      return `{file:${absolute}}`;
    });
  }
  if (Array.isArray(value)) return value.map(absolutize);
  if (value && typeof value === "object") {
    for (const key of Object.keys(value)) value[key] = absolutize(value[key]);
    return value;
  }
  return value;
}
absolutize(config);

// 1. Model
const model = (process.env.OPENCODE_MODEL || "").trim();
if (model) {
  if (!model.includes("/")) die(`OPENCODE_MODEL harus "provider/model", dapat: ${model}`);
  config.model = model;
  report.push(`model        : ${model} (dari OPENCODE_MODEL)`);
} else {
  report.push(`model        : ${config.model} (default dari opencode.json)`);
}

// 2. Paket SDK provider (menentukan endpoint: /responses vs /chat/completions)
const providerNpm = (process.env.OPENCODE_PROVIDER_NPM || "").trim();
if (providerNpm) {
  if (!providerNpm.startsWith("@") && !providerNpm.includes("/")) {
    die(`OPENCODE_PROVIDER_NPM harus nama paket npm, dapat: ${providerNpm}`);
  }
  const providerId = String(config.model || "").split("/")[0];
  const provider = config.provider?.[providerId];
  if (!provider) die(`provider '${providerId}' tidak ada di ${basePath}; tidak bisa menimpa npm`);
  provider.npm = providerNpm;
  report.push(`provider npm : ${providerNpm} (dari OPENCODE_PROVIDER_NPM)`);
} else {
  const providerId = String(config.model || "").split("/")[0];
  report.push(`provider npm : ${config.provider?.[providerId]?.npm || "-"} (default dari opencode.json)`);
}

// 3. MCP GitHub
const mcpToken = (process.env.GITHUB_MCP_TOKEN || "").trim();
if (!mcpToken) {
  delete config.mcp?.github;
  delete config.mcp?.["github-write"];
  report.push("mcp github   : nonaktif (GITHUB_MCP_TOKEN kosong)");
} else {
  const write = ["1", "true", "yes", "on"].includes((process.env.OPENCODE_MCP_WRITE || "").toLowerCase());
  if (!write) delete config.mcp?.["github-write"];
  else if (config.mcp?.["github-write"]) config.mcp["github-write"].enabled = true;
  report.push(`mcp github   : aktif (toolsets read-only${write ? " + entri github-write" : ""})`);
}

// 4. Rencana yang disetujui -> prompt agent ci-apply
const planFile = (process.env.OPENCODE_PLAN_FILE || "").trim();
if (planFile) {
  if (!fs.existsSync(planFile) || fs.statSync(planFile).size === 0) {
    log(`OPENCODE_PLAN_FILE ${planFile} tidak ada/kosong; ci-apply jalan tanpa rencana eksplisit`);
    report.push("rencana      : tidak ada (ci-apply menyusun sendiri)");
  } else {
    const absolutePlan = path.resolve(planFile);
    const promptFile = path.resolve(baseDir, "prompts/apply.md");
    config.agent = config.agent || {};
    config.agent["ci-apply"] = config.agent["ci-apply"] || { description: "CI implementer", mode: "primary" };
    config.agent["ci-apply"].prompt =
      `{file:${promptFile}}\n\n---\n\n` +
      `## Rencana yang disetujui pengguna\n\n` +
      `Rencana di bawah ini sudah disetujui. Ikuti urutannya; boleh menyimpang hanya ` +
      `kalau kamu menemukan bukti konkret di repo yang membantah rencana, dan sebutkan ` +
      `deviasi itu di laporan akhir.\n\n` +
      `{file:${absolutePlan}}`;
    log(`rencana disuntikkan ke ci-apply dari ${absolutePlan} (prompt dasar ${promptFile})`);
    report.push(`rencana      : disuntikkan dari ${path.basename(absolutePlan)}`);
  }
}

// 5. Tulis hasil + ekspor path
fs.mkdirSync(outDir, { recursive: true });
fs.writeFileSync(outPath, `${JSON.stringify(config, null, 2)}\n`, { mode: 0o600 });
report.push(`config       : ${outPath}`);

if (process.env.GITHUB_ENV) {
  fs.appendFileSync(process.env.GITHUB_ENV, `OPENCODE_CONFIG=${outPath}\n`);
}

for (const line of report) log(line);

if (process.env.GITHUB_STEP_SUMMARY) {
  fs.appendFileSync(
    process.env.GITHUB_STEP_SUMMARY,
    [
      "#### Konfigurasi opencode",
      "",
      "| item | nilai |",
      "| --- | --- |",
      ...report.map((line) => {
        const [key, ...rest] = line.split(":");
        return `| \`${key.trim()}\` | ${rest.join(":").trim().replace(/\|/g, "\\|")} |`;
      }),
      "",
    ].join("\n"),
  );
}

if (process.argv.includes("--print")) {
  console.log(JSON.stringify(config, null, 2));
}
