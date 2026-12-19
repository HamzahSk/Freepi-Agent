#!/usr/bin/env python3
"""Pemeriksa mandiri untuk workflow opencode di repo ini.

Tidak memanggil model dan tidak butuh jaringan. Tiga lapis pemeriksaan:

1. Struktur   — file workflow & config bisa dibaca, job/step yang diharapkan ada,
                setiap skrip `run:` lulus `bash -n`, file prompt yang dirujuk ada.
                (Kalau PyYAML terpasang, YAML-nya juga diparse penuh.)
2. Konsistensi— nama agent, model default, versi opencode, env yang diteruskan, dan
                guardrail permission cocok antara config dan workflow.
3. Perilaku   — potongan skrip paling rawan dijalankan dengan fixture: routing
                `/oc`, deteksi tag `<opencode>` di prompt.md, ekstraksi rencana dari
                event JSON (termasuk fallback), pemilihan komentar rencana terakhir,
                dan `render-config.mjs`.

Pemakaian:
    python3 .github/opencode/scripts/self-check.py [-v]

Exit code 0 berarti semua pemeriksaan lulus (jumlahnya dicetak di akhir).
"""

from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
WORKFLOW_DIR = REPO / ".github/workflows"
INTERACTIVE = WORKFLOW_DIR / "opencode.yml"
BATCH = WORKFLOW_DIR / "opencode-run.yml"
CONFIG = REPO / ".github/opencode/opencode.json"
BATCH_JOBS: dict[str, list[dict[str, str]]] = {}
RENDER = REPO / ".github/opencode/scripts/render-config.mjs"

VERBOSE = "-v" in sys.argv
failures: list[str] = []
checks = 0


def ok(message: str) -> None:
    global checks
    checks += 1
    if VERBOSE:
        print(f"  ok   {message}")


def fail(message: str) -> None:
    global checks
    checks += 1
    failures.append(message)
    print(f"  FAIL {message}")


def check(condition: bool, message: str) -> bool:
    ok(message) if condition else fail(message)
    return condition


def section(name: str) -> None:
    print(f"\n== {name}")


# --------------------------------------------------------------------------- #
# Parser minimal untuk blok `run:` (tanpa dependensi). Cukup untuk file di repo
# ini: job di kolom 2, step `- name:` di kolom 6, `run:` di kolom 8.
# --------------------------------------------------------------------------- #
JOB_RE = re.compile(r"^  ([A-Za-z0-9_-]+):\s*$")
STEP_RE = re.compile(r"^      - name:\s*(.+?)\s*$")
RUN_BLOCK_RE = re.compile(r"^        run:\s*[|>][-+]?\s*$")
RUN_INLINE_RE = re.compile(r"^        run:\s*(.+)$")


def parse_workflow(path: Path) -> dict[str, list[dict[str, str]]]:
    jobs: dict[str, list[dict[str, str]]] = {}
    current_job: str | None = None
    current_step: dict[str, str] | None = None
    lines = path.read_text(encoding="utf-8").splitlines()
    index = 0

    while index < len(lines):
        line = lines[index]

        job_match = JOB_RE.match(line)
        if job_match and not line.startswith("      "):
            # Hanya anggap job kalau kita sudah melewati bagian `jobs:`.
            if "jobs:" in "\n".join(lines[:index]):
                current_job = job_match.group(1)
                jobs.setdefault(current_job, [])
                current_step = None
        elif STEP_RE.match(line) and current_job:
            name = STEP_RE.match(line).group(1).strip().strip('"').strip("'")
            current_step = {"name": name}
            jobs[current_job].append(current_step)
        elif RUN_BLOCK_RE.match(line) and current_step is not None:
            block: list[str] = []
            index += 1
            while index < len(lines):
                raw = lines[index]
                if raw.strip() == "":
                    block.append("")
                    index += 1
                    continue
                indent = len(raw) - len(raw.lstrip())
                if indent <= 8:
                    break
                block.append(raw)
                index += 1
            indents = [len(b) - len(b.lstrip()) for b in block if b.strip()]
            cut = min(indents) if indents else 0
            current_step["run"] = "\n".join(b[cut:] if b else "" for b in block) + "\n"
            continue
        elif RUN_INLINE_RE.match(line) and current_step is not None:
            current_step["run"] = RUN_INLINE_RE.match(line).group(1)

        index += 1

    return jobs


def step_run(jobs: dict[str, list[dict[str, str]]], job: str, name: str) -> str:
    for step in jobs.get(job, []):
        if step.get("name") == name and "run" in step:
            return step["run"]
    raise KeyError(f"step {job} › {name} dengan blok run tidak ditemukan")


def run_bash(script: str, env_extra: dict[str, str], cwd: Path) -> subprocess.CompletedProcess:
    env = {**os.environ, **env_extra}
    return subprocess.run(["bash", "-c", script], cwd=cwd, env=env, text=True, capture_output=True)


def read_outputs(path: Path) -> dict[str, str]:
    if not path.exists():
        return {}
    return dict(line.split("=", 1) for line in path.read_text().splitlines() if "=" in line)


# --------------------------------------------------------------------------- #
# 1. Struktur
# --------------------------------------------------------------------------- #
def structure() -> tuple[dict[str, list[dict[str, str]]], dict[str, list[dict[str, str]]]]:
    section("Struktur workflow")

    interactive = parse_workflow(INTERACTIVE)
    batch = parse_workflow(BATCH)

    check({"route", "opencode"} <= set(interactive), f"opencode.yml punya job route+opencode (dapat {sorted(interactive)})")
    check({"precheck", "plan", "apply"} <= set(batch), f"opencode-run.yml punya job precheck+plan+apply (dapat {sorted(batch)})")

    # YAML penuh kalau PyYAML tersedia (opsional, tanpa auto-install).
    try:
        import yaml  # noqa: PLC0415

        for path in (INTERACTIVE, BATCH):
            try:
                yaml.safe_load(path.read_text(encoding="utf-8"))
                ok(f"{path.name} valid menurut PyYAML")
            except Exception as error:  # noqa: BLE001
                fail(f"{path.name} bukan YAML valid: {error}")
    except ImportError:
        print("  (PyYAML tidak ada — validasi YAML penuh dilewati; GitHub tetap memvalidasi saat push)")

    # Semua skrip run harus sintaks bash yang valid.
    for label, jobs in (("opencode.yml", interactive), ("opencode-run.yml", batch)):
        for job, steps in jobs.items():
            for step in steps:
                script = step.get("run")
                if not script:
                    continue
                result = subprocess.run(["bash", "-n"], input=script, text=True, capture_output=True)
                check(
                    result.returncode == 0,
                    f"{label} › {job} › {step['name']}: bash -n bersih"
                    + ("" if result.returncode == 0 else f" ({result.stderr.strip()[:160]})"),
                )

    # Config + file yang dirujuk.
    try:
        config = json.loads(CONFIG.read_text(encoding="utf-8"))
        ok("opencode.json valid JSON")
    except Exception as error:  # noqa: BLE001
        fail(f"opencode.json bukan JSON valid: {error}")
        return interactive, batch

    for raw in config.get("instructions", []):
        check((REPO / raw).is_file(), f"instructions ada: {raw}")

    for agent_name, agent in (config.get("agent") or {}).items():
        prompt = (agent or {}).get("prompt") or ""
        for token in re.findall(r"\{file:([^}]+)\}", prompt):
            path = Path(token) if token.startswith("/") else (CONFIG.parent / token).resolve()
            check(path.is_file(), f"prompt agent {agent_name} ada: {token}")

    return interactive, batch


# --------------------------------------------------------------------------- #
# 1b. Dokumen kontrak agent
# --------------------------------------------------------------------------- #
def docs() -> None:
    section("Dokumen kontrak agent")

    root = (REPO / "AGENTS.md").read_text(encoding="utf-8")
    arena_path = REPO / ".github/arena/AGENTS.md"
    opencode_path = REPO / ".github/opencode/AGENTS.md"

    check(opencode_path.is_file(), ".github/opencode/AGENTS.md ada (kontrak agent CI)")
    check(arena_path.is_file(), ".github/arena/AGENTS.md ada (kontrak agent Arena)")
    if arena_path.is_file():
        arena = arena_path.read_text(encoding="utf-8")
        for phrase, label in (
            ("gh pr merge", "perintah merge eksplisit"),
            ("--auto", "larangan --auto"),
            ("Ringkasan", "format body PR"),
            ("git push origin", "aturan push per branch sesi"),
        ):
            check(phrase in arena, f"kontrak Arena memuat {label}")

    check(".github/arena/AGENTS.md" in root, "AGENTS.md root merujuk kontrak Arena")
    check(".github/opencode/AGENTS.md" in root, "AGENTS.md root merujuk kontrak opencode")


# --------------------------------------------------------------------------- #
# 2. Konsistensi
# --------------------------------------------------------------------------- #
def consistency() -> None:
    section("Konsistensi config ↔ workflow")

    config = json.loads(CONFIG.read_text(encoding="utf-8"))
    agents = set(config.get("agent") or {})
    interactive_text = INTERACTIVE.read_text(encoding="utf-8")
    batch_text = BATCH.read_text(encoding="utf-8")

    check(bool(config.get("model")), f"config punya model default: {config.get('model')}")
    check({"ci-plan", "ci-apply"} <= agents, f"agent ci-plan & ci-apply ada (dapat {sorted(agents)})")
    check(config.get("default_agent") == "ci-plan", "default_agent = ci-plan (aman: read-only)")

    # api.xingchiapi.com menonaktifkan /v1/chat/completions; hanya /v1/responses yang
    # dilayani, jadi untuk base URL itu provider wajib memakai SDK OpenAI (Responses).
    provider_id = (config.get("model") or "/").split("/")[0]
    provider = (config.get("provider") or {}).get(provider_id) or {}
    npm = provider.get("npm")
    default_base = re.search(r"OPENCODE_BASE_URL: \$\{\{[^}]*\}\}", interactive_text)
    default_base = re.search(r"'https?://[^']+'", default_base.group(0)) if default_base else None
    default_base = default_base.group(0).strip("'") if default_base else ""
    check(
        npm in {"@ai-sdk/openai", "@ai-sdk/openai-compatible"},
        f"provider '{provider_id}' memakai SDK yang dikenal: {npm}",
    )
    check(
        "xingchiapi" not in default_base or npm == "@ai-sdk/openai",
        f"base URL default ({default_base or '-'}) butuh Responses API → npm {npm}",
    )

    for label, text in (("opencode.yml", interactive_text), ("opencode-run.yml", batch_text)):
        for used in sorted(set(re.findall(r"--agent\s+(\S+)", text))):
            check(used in agents, f"{label}: agent '{used}' ada di config")

    # Peran tiap fase harus tepat: rencana pakai ci-plan, implementasi pakai ci-apply.
    plan_run = step_run(BATCH_JOBS, "plan", "Jalankan opencode (plan)")
    apply_run = step_run(BATCH_JOBS, "apply", "Jalankan opencode (apply)")
    check("--agent ci-plan" in plan_run, "fase rencana memakai agent ci-plan")
    check("--agent ci-apply" in apply_run, "fase implementasi memakai agent ci-apply")
    check("--auto" in apply_run, "fase implementasi memakai --auto (approval lewat environment)")
    check("--auto" not in plan_run, "fase rencana tidak memakai --auto")

    # Kegagalan harus terlihat sebagai annotation, bukan cuma di log mentah.
    for label, script in (("rencana", plan_run), ("implementasi", apply_run)):
        check("2>&1 | tee" in script, f"fase {label}: stderr ikut terekam di log")
        check("set +e" in script, f"fase {label}: `set +e` dipasang sebelum perintah opencode")
        check(
            "report-failure.sh" in script,
            f"fase {label}: kegagalan dilaporkan lewat report-failure.sh",
        )

    npm_version = re.search(r'OPENCODE_VERSION: "([\d.]+)"', batch_text)
    action_version = re.search(r"anomalyco/opencode/github@v([\d.]+)", interactive_text)
    check(npm_version is not None, "workflow batch mem-pin versi opencode (npm)")
    check(action_version is not None, "workflow interaktif mem-pin ref action")
    if npm_version and action_version:
        check(
            npm_version.group(1) == action_version.group(1),
            f"versi opencode konsisten (npm {npm_version.group(1)} = action {action_version.group(1)})",
        )

    for label, text in (("opencode.yml", interactive_text), ("opencode-run.yml", batch_text)):
        for var in ("OPENCODE_BASE_URL", "OPENCODE_API_KEY", "OPENCODE_MODEL", "GITHUB_MCP_TOKEN"):
            check(var in text, f"{label}: env {var} diteruskan")

    permission = config.get("permission") or {}
    edit_rule = permission.get("edit") or {}
    bash_rules = permission.get("bash") or {}
    check(isinstance(edit_rule, dict) and edit_rule.get("*") == "deny", "permission.edit default deny")
    check(bash_rules.get("*") == "deny", "permission.bash default deny")
    for blocked in ("git push*", "git commit*", "curl*", "gh pr create*"):
        check(bash_rules.get(blocked) == "deny", f"bash menolak '{blocked}'")

    mcp = (config.get("mcp") or {}).get("github") or {}
    headers = mcp.get("headers") or {}
    check(headers.get("X-MCP-Readonly") == "true", "MCP github dipaksa read-only")
    check("pull_requests" in (headers.get("X-MCP-Toolsets") or ""), "MCP github membuka toolset pull_requests")
    check(((config.get("mcp") or {}).get("github-write") or {}).get("enabled") is False, "MCP github-write mati secara default")

    # Kegagalan channel interaktif harus terlihat di issue/PR, bukan hanya di tab Actions.
    check(
        "Lapor kegagalan ke issue/PR" in interactive_text and "if: failure()" in interactive_text,
        "opencode.yml: kegagalan dilaporkan sebagai komentar di issue/PR",
    )

    # Kontrak PR harus ikut dimuat agent.
    check(
        ".github/opencode/AGENTS.md" in (config.get("instructions") or []),
        "AGENTS.md (aturan PR) ada di instructions",
    )


# --------------------------------------------------------------------------- #
# 3. Perilaku
# --------------------------------------------------------------------------- #
def behavior(
    interactive: dict[str, list[dict[str, str]]], batch: dict[str, list[dict[str, str]]]
) -> None:
    section("Perilaku skrip (fixture)")

    # 3a. Routing komentar /oc → mode + agent.
    route = step_run(interactive, "route", "Tentukan mode & agent")
    cases = {
        "/oc": ("plan", "ci-plan"),
        "/oc apply": ("apply", "ci-apply"),
        "/oc kerjakan rapikan cache": ("apply", "ci-apply"),
        "/oc plan selidiki subtitle": ("plan", "ci-plan"),
        "tolong ya /oc review pr ini": ("plan", "ci-plan"),
        "/opencode fix bug": ("plan", "ci-plan"),
    }
    with tempfile.TemporaryDirectory() as tmp:
        tmpdir = Path(tmp)
        for body, (want_mode, want_agent) in cases.items():
            out = tmpdir / "gh_output"
            out.write_text("")
            result = run_bash(route, {"GITHUB_OUTPUT": str(out), "BODY": body, "ALLOWED": "true"}, tmpdir)
            got = read_outputs(out)
            check(
                result.returncode == 0 and got.get("mode") == want_mode and got.get("agent") == want_agent,
                f"routing {body!r} → {want_mode}/{want_agent}",
            )

        out = tmpdir / "denied"
        out.write_text("")
        run_bash(route, {"GITHUB_OUTPUT": str(out), "BODY": "/oc apply", "ALLOWED": "false"}, tmpdir)
        check(read_outputs(out).get("enabled") == "false", "routing menolak komentator tanpa izin")

    # 3b. Deteksi tag <opencode> di prompt.md.
    tags = (
        step_run(batch, "precheck", "Deteksi tag <opencode> / <oc> di prompt.md")
        .replace("${{ github.event_name }}", "push")
        .replace("${{ inputs.phase }}", "both")
    )
    tag_cases = {
        "tugas\n<opencode>\n": ("true", "plan"),
        "tugas\n<opencode: apply>\n": ("true", "apply"),
        "tugas\n<oc>\n": ("true", "plan"),
        "tugas\n<codex>\n": ("false", "plan"),
    }
    with tempfile.TemporaryDirectory() as tmp:
        tmpdir = Path(tmp)
        for text, (want_enabled, want_phase) in tag_cases.items():
            (tmpdir / "prompt.md").write_text(text)
            out = tmpdir / "gh_output"
            out.write_text("")
            result = run_bash(tags, {"GITHUB_OUTPUT": str(out)}, tmpdir)
            got = read_outputs(out)
            check(
                result.returncode == 0
                and got.get("enabled") == want_enabled
                and got.get("phase") == want_phase,
                f"tag {text.strip()!r} → enabled={want_enabled} phase={want_phase}",
            )

        (tmpdir / "prompt.md").unlink()
        out = tmpdir / "missing"
        out.write_text("")
        run_bash(tags, {"GITHUB_OUTPUT": str(out)}, tmpdir)
        check(read_outputs(out).get("enabled") == "false", "prompt.md tidak ada → dilewati, bukan crash")

    # 3c. Ekstraksi rencana dari event JSON opencode.
    plan_step = step_run(batch, "plan", "Jalankan opencode (plan)")
    match = re.search(r"python3 - \"\$RUNNER_TEMP/opencode/plan-events\.jsonl\".*?<<'PY'\n(.*?)\nPY\n", plan_step, re.S)
    if check(match is not None, "blok ekstraksi rencana ditemukan di workflow"):
        extract = match.group(1)
        with tempfile.TemporaryDirectory() as tmp:
            tmpdir = Path(tmp)
            events = tmpdir / "events.jsonl"
            plan = tmpdir / "plan.md"

            events.write_text(
                "\n".join(
                    [
                        json.dumps({"type": "step_start", "part": {}}),
                        json.dumps({"type": "text", "part": {"type": "text", "text": "<!-- opencode-plan -->"}}),
                        json.dumps({"type": "text", "part": {"type": "text", "text": "## Ringkasan\nakar masalah"}}),
                        "baris rusak",
                    ]
                )
            )
            result = subprocess.run(["python3", "-", str(events), str(plan)], input=extract, text=True, capture_output=True)
            content = plan.read_text() if plan.exists() else ""
            check(result.returncode == 0, f"ekstraksi rencana jalan ({result.stderr.strip()[:120]})")
            check("<!-- opencode-plan -->" in content and "akar masalah" in content, "event teks digabung jadi rencana")
            check("baris rusak" not in content, "baris non-JSON tidak mengotori rencana")

            events.write_text(json.dumps({"type": "step_start", "part": {}}))
            plan.unlink()
            result = subprocess.run(["python3", "-", str(events), str(plan)], input=extract, text=True, capture_output=True)
            check(
                result.returncode == 0 and plan.exists() and "tidak tertangkap" in plan.read_text(),
                "fallback dipakai saat tidak ada event teks",
            )

    # 3d. Pemilihan komentar rencana terakhir (mode apply di issue/PR).
    pick = step_run(interactive, "opencode", "Ambil rencana terakhir (mode apply)")
    with tempfile.TemporaryDirectory() as tmp:
        tmpdir = Path(tmp)
        (tmpdir / "opencode").mkdir()
        comments = tmpdir / "comments.json"
        comments.write_text(
            json.dumps(
                [
                    {"body": "halo"},
                    {"body": "<!-- opencode-plan -->\nrencana v1"},
                    {"body": "<!-- opencode-report -->\nlaporan"},
                    {"body": "<!-- opencode-plan -->\nrencana v2"},
                ]
            )
        )
        script = re.sub(r'gh api --paginate .*', f'cp "{comments}" "$RUNNER_TEMP/opencode/comments.json"', pick)
        env_file = tmpdir / "github_env"
        env_file.write_text("")
        result = run_bash(
            script,
            {"RUNNER_TEMP": str(tmpdir), "GITHUB_ENV": str(env_file), "REPO": "owner/repo", "NUMBER": "1"},
            tmpdir,
        )
        plan_path = tmpdir / "opencode" / "plan.md"
        check(result.returncode == 0, "pemilihan rencana jalan")
        check(plan_path.exists() and "rencana v2" in plan_path.read_text(), "komentar rencana terbaru terpilih")
        check("OPENCODE_PLAN_FILE=" in env_file.read_text(), "OPENCODE_PLAN_FILE diekspor")

    # 3e. report-failure.sh mengeluarkan annotation tanpa membocorkan token.
    with tempfile.TemporaryDirectory() as tmp:
        tmpdir = Path(tmp)
        log = tmpdir / "run.log"
        log.write_text("baris biasa\n\nProviderModelNotFoundError: model tidak dikenal\n")
        result = run_bash(
            f'bash "{REPO}/.github/opencode/scripts/report-failure.sh" 1 "{log}" "opencode (plan)"',
            {
                "HOME": str(tmpdir),
                "OPENCODE_MODEL": "agentrouter/gpt-6.3-astra",
                "OPENCODE_BASE_URL": "https://api.example.test/v1",
                "OPENCODE_API_KEY": "rahasia-jangan-bocor",
                "GITHUB_MCP_TOKEN": "",
            },
            tmpdir,
        )
        output = result.stdout
        check(result.returncode == 0, "report-failure.sh keluar dengan 0")
        check("::error::opencode (plan) gagal (exit 1)" in output, "report-failure: judul annotation benar")
        check("ProviderModelNotFoundError" in output, "report-failure: baris error terakhir ikut dilaporkan")
        check("api-key=ada" in output and "mcp-token=kosong" in output, "report-failure: status kredensial (ada/kosong)")
        check("rahasia-jangan-bocor" not in output, "report-failure: nilai token tidak bocor")

        def hints(text: str) -> str:
            log.write_text(text)
            result = run_bash(
                f'bash "{REPO}/.github/opencode/scripts/report-failure.sh" 1 "{log}" "opencode (plan)"',
                {"HOME": str(tmpdir), "OPENCODE_MODEL": "agentrouter/gpt-6.3-astra", "OPENCODE_API_KEY": "x"},
                tmpdir,
            )
            return result.stdout

        out = hints("本站已停用 /v1/chat/completions 接口，请改用 /v1/responses")
        check("OPENCODE_PROVIDER_NPM=@ai-sdk/openai" in out, "report-failure: petunjuk Responses API muncul")

        out = hints("本站 OpenAI 模型仅支持最新官方交互式编程客户端使用")
        check(
            "hanya melayani klien resmi" in out and "Jangan memalsukan header" in out,
            "report-failure: petunjuk provider khusus klien resmi muncul",
        )

        out = hints('{"error":{"message":"401 Unauthorized"}}')
        check("Periksa secret OPENCODE_API_KEY" in out, "report-failure: petunjuk kredensial muncul")

    # 3f. render-config.mjs
    with tempfile.TemporaryDirectory() as tmp:
        tmpdir = Path(tmp)
        plan_file = tmpdir / "plan.md"
        plan_file.write_text("rencana uji\n")

        def render(extra: dict[str, str]) -> dict:
            out_dir = Path(tempfile.mkdtemp(dir=tmpdir))
            result = run_bash(
                f'node "{RENDER}"',
                {
                    "GITHUB_WORKSPACE": str(REPO),
                    "RUNNER_TEMP": str(out_dir),
                    "GITHUB_MCP_TOKEN": "dummy",
                    **extra,
                },
                REPO,
            )
            target = out_dir / "opencode.config.json"
            if not target.exists():
                fail(f"render-config tidak menghasilkan config ({result.stderr.strip()[:160]})")
                return {}
            return json.loads(target.read_text())

        base = render({})
        check(base.get("model") == json.loads(CONFIG.read_text())["model"], "render: model default dipakai")
        check("github" in (base.get("mcp") or {}), "render: MCP aktif saat token ada")
        check(
            str(REPO) in (base.get("agent", {}).get("ci-plan", {}).get("prompt") or ""),
            "render: referensi {file:} dijadikan absolut",
        )

        override = render({"OPENCODE_MODEL": "agentrouter/model-lain"})
        check(override.get("model") == "agentrouter/model-lain", "render: OPENCODE_MODEL menimpa model")

        compat = render({"OPENCODE_PROVIDER_NPM": "@ai-sdk/openai-compatible"})
        check(
            compat.get("provider", {}).get("agentrouter", {}).get("npm") == "@ai-sdk/openai-compatible",
            "render: OPENCODE_PROVIDER_NPM menimpa paket SDK provider",
        )

        no_token = render({"GITHUB_MCP_TOKEN": ""})
        check(not (no_token.get("mcp") or {}), "render: MCP dimatikan saat token kosong")

        with_plan = render({"OPENCODE_PLAN_FILE": str(plan_file)})
        apply_prompt = with_plan.get("agent", {}).get("ci-apply", {}).get("prompt") or ""
        check(
            "Rencana yang disetujui" in apply_prompt and f"{{file:{plan_file.resolve()}}}" in apply_prompt,
            "render: rencana disuntik ke ci-apply",
        )


# --------------------------------------------------------------------------- #
def main() -> int:
    print(f"self-check opencode · repo: {REPO}")
    if not shutil.which("node"):
        fail("node tidak ditemukan (dibutuhkan render-config.mjs)")
    if not shutil.which("bash"):
        fail("bash tidak ditemukan")

    interactive, batch = structure()
    BATCH_JOBS.update(batch)
    consistency()
    docs()
    behavior(interactive, batch)

    print()
    if failures:
        print(f"GAGAL: {len(failures)} dari {checks} pemeriksaan")
        for item in failures:
            print(f"  - {item}")
        return 1
    print(f"LULUS: {checks} pemeriksaan")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
