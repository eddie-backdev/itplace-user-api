#!/usr/bin/env python3
"""Run frozen local benefit source modes using MapLatencyRunner."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
CORPUS = ROOT / "scripts/benchmarks/benefit-source-corpus.tsv"
RUNNER = ROOT / "scripts/loadtest/MapLatencyRunner.java"
API_PATH = "/api/v1/maps/stores/in-view/previews/compact?minLat=37.52000&maxLat=37.53000&minLng=127.07000&maxLng=127.08000&limit=2000"
DEFAULT_MODES = ("cached", "direct", "direct", "cached")
MODE_PROPERTIES = {
    "cached": ("separate", "cached", False),
    "direct": ("separate", "direct", False),  # legacy separate-transaction path
    "legacy": ("separate", "direct", False),
    "joined": ("joined-read", "cached", False),
    "single": ("separate", "cached", True),
}


def sha256(path):
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def wait_ready(url, process):
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError("API process exited before readiness")
        try:
            with urllib.request.urlopen(url + API_PATH, timeout=2) as response:
                if response.status == 200:
                    response.read()
                    return
        except Exception:
            time.sleep(1)
    raise TimeoutError("API readiness probe timed out")


def container_cpu_usage_usec(name):
    try:
        lines = subprocess.check_output([
            "docker", "exec", name, "cat", "/sys/fs/cgroup/cpu.stat",
        ], text=True, stderr=subprocess.DEVNULL, timeout=2).splitlines()
    except (OSError, subprocess.SubprocessError):
        return None
    for line in lines:
        key, _, value = line.partition(" ")
        if key == "usage_usec":
            try:
                return int(value)
            except ValueError:
                return None
    return None


def container_cgroup_value(name, filename):
    try:
        value = subprocess.check_output([
            "docker", "exec", name, "cat", f"/sys/fs/cgroup/{filename}",
        ], text=True, stderr=subprocess.DEVNULL, timeout=2).strip()
        return value or None
    except (OSError, subprocess.SubprocessError):
        return None


def snapshot():
    pg_sql = "select json_build_object('xact_commit',xact_commit,'xact_rollback',xact_rollback,'tup_returned',tup_returned,'blks_hit',blks_hit,'blks_read',blks_read) from pg_stat_database where datname='benefitbench';"
    pg = subprocess.check_output([
        "docker", "exec", "itplace-benefit-benchmark-pg", "psql", "-At",
        "-U", "bench", "-d", "benefitbench", "-c", pg_sql,
    ], text=True)
    redis = subprocess.check_output([
        "docker", "exec", "itplace-benefit-benchmark-redis", "redis-cli", "--raw", "INFO", "stats",
    ], text=True)
    commands = subprocess.check_output([
        "docker", "exec", "itplace-benefit-benchmark-redis", "redis-cli", "--raw", "INFO", "commandstats",
    ], text=True)
    dbsize = int(subprocess.check_output([
        "docker", "exec", "itplace-benefit-benchmark-redis", "redis-cli", "--raw", "DBSIZE",
    ], text=True).strip())
    stats = {}
    for line in redis.splitlines():
        if line.startswith(("keyspace_hits:", "keyspace_misses:", "total_commands_processed:")):
            key, value = line.split(":", 1)
            stats[key] = int(value)
    command_calls = {}
    for line in commands.splitlines():
        if line.startswith("cmdstat_"):
            name, fields = line.split(":", 1)
            call = next((part.split("=", 1)[1] for part in fields.split(",") if part.startswith("calls=")), "0")
            command_calls[name.removeprefix("cmdstat_")] = int(call)
    def cgroup_stats(name):
        return {
            "container_cpu_usage_usec": container_cpu_usage_usec(name),
            "cpu_max": container_cgroup_value(name, "cpu.max"),
            "cpuset_cpus_effective": container_cgroup_value(name, "cpuset.cpus.effective"),
            "memory_max": container_cgroup_value(name, "memory.max"),
        }

    return {
        "postgres": {**json.loads(pg), **cgroup_stats("itplace-benefit-benchmark-pg")},
        "redis": {**stats, "command_calls": command_calls, "dbsize": dbsize,
                  **cgroup_stats("itplace-benefit-benchmark-redis")},
    }


def canonical_json(value):
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def normalize_response(value, sort_tiers=False):
    if isinstance(value, dict):
        result = {
            key: normalize_response(item, sort_tiers)
            for key, item in value.items()
            if key.lower() != "timestamp"
        }
        if sort_tiers and isinstance(result.get("tierBenefit"), list):
            result["tierBenefit"] = sorted(result["tierBenefit"], key=canonical_json)
        return result
    if isinstance(value, list):
        return [normalize_response(item, sort_tiers) for item in value]
    return value


def postflight_check(base, corpus_entries, private_dir):
    routes = {}
    for group, path in corpus_entries:
        try:
            request = urllib.request.Request(base + path, headers={"Accept-Encoding": "identity"})
            with urllib.request.urlopen(request, timeout=15) as response:
                status = response.status
                body = response.read()
            private_path = private_dir / f"{group}.json"
            private_path.write_bytes(body)
            payload = json.loads(body)
            data = payload.get("data") or {}
            stores = data.get("stores") or []
            partners = data.get("partners") or []
            strict = normalize_response(payload)
            semantic = normalize_response(payload, sort_tiers=True)
            routes[group] = {
                "http_status": status,
                "body_bytes": len(body),
                "strict_sha256": hashlib.sha256(canonical_json(strict)).hexdigest(),
                "tier_order_normalized_sha256": hashlib.sha256(canonical_json(semantic)).hexdigest(),
                "store_ids": [store.get("storeId") for store in stores],
                "store_partner_ids": [store.get("partnerId") for store in stores],
                "partner_ids": [partner.get("partnerId") for partner in partners],
                "store_count": len(stores),
                "partner_count": len(partners),
                "private_body_path": str(private_path),
            }
        except Exception as exc:  # Preserve the load result if a postflight probe fails.
            routes[group] = {"error_type": type(exc).__name__}
    return routes


def postflight_parity(current, reference):
    result = {}
    for group, row in current.items():
        other = reference.get(group, {})
        if "error_type" in row or "error_type" in other:
            result[group] = {"postflight_error": True}
            continue
        result[group] = {
            "strict_sha_equal": row["strict_sha256"] == other.get("strict_sha256"),
            "tier_order_normalized_sha_equal": row["tier_order_normalized_sha256"] == other.get("tier_order_normalized_sha256"),
            "store_ids_equal": row["store_ids"] == other.get("store_ids"),
            "store_partner_ids_equal": row["store_partner_ids"] == other.get("store_partner_ids"),
            "partner_ids_equal": row["partner_ids"] == other.get("partner_ids"),
        }
    return result


def api_environment(db_pool_size, log_path):
    env = os.environ.copy()
    env.update({
        "SPRING_PROFILES_ACTIVE": "local,loadtest",
        "PG_URL": "jdbc:postgresql://127.0.0.1:15432/benefitbench",
        "PG_USERNAME": "bench", "PG_PASSWORD": "",
        "PG_REPLICA_URL": "jdbc:postgresql://127.0.0.1:15432/benefitbench",
        "PG_REPLICA_USERNAME": "bench", "PG_REPLICA_PASSWORD": "",
        "PG_SOURCE_MAX_POOL_SIZE": str(db_pool_size), "PG_REPLICA_MAX_POOL_SIZE": str(db_pool_size),
        "REDIS_HOST": "127.0.0.1", "REDIS_PORT": "16379", "REDIS_PASSWORD": "",
        "MONGODB_URI": "mongodb://127.0.0.1:27018/benefitbench",
        "JWT_SECRET": "benchmark-only-local-placeholder-0000000000000000",
        "OPENAI_API_KEY": "benchmark-placeholder", "KAKAO_CLIENT_ID": "benchmark-placeholder",
        "KAKAO_CLIENT_SECRET": "benchmark-placeholder", "MAIL_USERNAME": "benchmark-placeholder",
        "MAIL_PASSWORD": "benchmark-placeholder", "ELASTICSEARCH_HOST": "127.0.0.1",
        "ELASTICSEARCH_USERNAME": "benchmark-placeholder", "ELASTICSEARCH_PASSWORD": "benchmark-placeholder",
        "GOOGLE_RECAPTCHA_SECRET": "benchmark-placeholder",
        "MAP_CLUSTER_SNAPSHOT_ENABLED": "false", "MAP_CLUSTER_SUMMARY_REFRESH_ENABLED": "false",
        "LOG_PATH": str(log_path),
    })
    return env


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, default=ROOT / "build/libs/application.jar")
    parser.add_argument("--runner-java-home", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--duration", type=int, default=30)
    parser.add_argument("--warmup", type=int, default=15)
    parser.add_argument("--concurrency", type=int, default=4)
    parser.add_argument("--db-pool-size", type=int, default=8)
    parser.add_argument("--postflight-check", action="store_true")
    parser.add_argument("--port", type=int, default=18080)
    parser.add_argument(
        "--modes",
        default=",".join(DEFAULT_MODES),
        help="comma-separated run order: cached, direct/legacy, joined, single (default: cached,direct,direct,cached)",
    )
    args = parser.parse_args()
    if args.db_pool_size < 1:
        parser.error("db-pool-size must be positive")

    jar = args.jar.resolve()
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    Path("/tmp/itplace-benefit-benchmark/logs").mkdir(parents=True, exist_ok=True)
    if not jar.is_file() or not CORPUS.is_file() or not RUNNER.is_file():
        parser.error("jar, corpus, and MapLatencyRunner must exist")
    java = args.runner_java_home / "bin/java"
    javac = args.runner_java_home / "bin/javac"
    if not java.is_file() or not javac.is_file():
        parser.error("runner JDK must contain bin/java and bin/javac")

    base = f"http://127.0.0.1:{args.port}"
    modes = tuple(mode.strip() for mode in args.modes.split(",") if mode.strip())
    if not modes or any(mode not in MODE_PROPERTIES for mode in modes):
        parser.error("modes must contain cached, direct, legacy, joined, or single")
    run_summaries = []
    previous_postflight = {}
    with tempfile.TemporaryDirectory(prefix="benefit-source-runner-") as tmp:
        classes = Path(tmp)
        subprocess.run([str(javac), "-d", str(classes), str(RUNNER)], check=True)
        for round_number, mode in enumerate(modes, 1):
            read_mode, benefit_source, single_query_enabled = MODE_PROPERTIES[mode]
            log_dir = Path("/tmp/itplace-benefit-benchmark") / f"c{args.concurrency}-p{args.db_pool_size}"
            log_dir.mkdir(parents=True, exist_ok=True)
            app_log_dir = log_dir / "spring"
            app_log_dir.mkdir(parents=True, exist_ok=True)
            log = (log_dir / f"api-{round_number}-{mode}.log").open("wb")
            command = [
                shutil.which("java") or "java", "-jar", str(jar),
                f"--server.port={args.port}", "--spring.flyway.enabled=false",
                "--spring.jpa.hibernate.ddl-auto=none",
                f"--app.map.store-preview-benefit-read-mode={read_mode}",
                f"--app.map.partner-benefits-source={benefit_source}",
                f"--app.map.store-preview-single-query-enabled={str(single_query_enabled).lower()}",
            ]
            process = subprocess.Popen(command, env=api_environment(args.db_pool_size, app_log_dir), stdout=log, stderr=subprocess.STDOUT)
            try:
                wait_ready(base, process)
                before = snapshot()
                result_path = output / f"run-{round_number}-{mode}.json"
                subprocess.run([
                    str(java), "-Xms256m", "-Xmx1g", "-cp", str(classes), "MapLatencyRunner",
                    "--base-url", base, "--corpus", str(CORPUS), "--concurrency", str(args.concurrency),
                    "--duration", str(args.duration), "--warmup", str(args.warmup),
                    "--seed", "20261110", "--timeout", "15", "--accept-encoding", "identity",
                    "--output", str(result_path),
                ], check=True)
                after = snapshot()
                runner = json.loads(result_path.read_text())
                postflight = None
                postflight_reference_mode = None
                if args.postflight_check and mode in ("cached", "single"):
                    corpus_entries = []
                    for line in CORPUS.read_text().splitlines():
                        if line and not line.startswith("#"):
                            group, path = line.split("\t", 1)
                            corpus_entries.append((group, path))
                    private_dir = log_dir / "postflight" / f"round-{round_number}-{mode}"
                    private_dir.mkdir(parents=True, exist_ok=True)
                    postflight = postflight_check(base, corpus_entries, private_dir)
                    postflight_reference_mode = "single" if mode == "cached" else "cached"
                    reference = previous_postflight.get(postflight_reference_mode)
                    if reference is not None:
                        postflight = {
                            "routes": postflight,
                            "compared_to_mode": postflight_reference_mode,
                            "parity": postflight_parity(postflight, reference),
                        }
                    previous_postflight[mode] = postflight.get("routes", postflight)
                combined = {
                    "round": round_number, "mode": mode, "jar_sha256": sha256(jar),
                    "concurrency": args.concurrency, "db_pool_size": args.db_pool_size,
                    "store_preview_benefit_read_mode": read_mode,
                    "partner_benefits_source": benefit_source,
                    "store_preview_single_query_enabled": single_query_enabled,
                    "postflight": postflight,
                    "corpus_sha256": sha256(CORPUS), "source_sha256": {
                        "PartnerBenefitCacheService.java": sha256(ROOT / "src/main/java/com/itplace/userapi/map/service/PartnerBenefitCacheService.java"),
                        "PartnerBenefitDirectRepository.java": sha256(ROOT / "src/main/java/com/itplace/userapi/benefit/repository/PartnerBenefitDirectRepository.java"),
                        "PartnerBenefitDirectRow.java": sha256(ROOT / "src/main/java/com/itplace/userapi/benefit/repository/PartnerBenefitDirectRow.java"),
                        "StoreRepository.java": sha256(ROOT / "src/main/java/com/itplace/userapi/map/repository/StoreRepository.java"),
                        "StorePreviewQueryService.java": sha256(ROOT / "src/main/java/com/itplace/userapi/map/service/StorePreviewQueryService.java"),
                        "StorePreviewSql.java": sha256(ROOT / "src/main/java/com/itplace/userapi/map/repository/StorePreviewSql.java"),
                        "StorePreviewSingleQueryRepository.java": sha256(ROOT / "src/main/java/com/itplace/userapi/map/repository/StorePreviewSingleQueryRepository.java"),
                        "StoreServiceImpl.java": sha256(ROOT / "src/main/java/com/itplace/userapi/map/service/StoreServiceImpl.java"),
                        "application.yml": sha256(ROOT / "src/main/resources/application.yml"),
                    },
                    "stats_before": before, "stats_after": after, "runner": runner,
                }
                path = output / f"evidence-{round_number}-{mode}.json"
                path.write_text(json.dumps(combined, indent=2) + "\n")
                measurement = runner["measurement"]
                print(f"round {round_number}/{len(modes)} {mode}: completed={measurement['completed']} errors={measurement['errors']} p95_ms={measurement['p95_ms']}", flush=True)
                run_summaries.append(str(path))
            finally:
                process.terminate()
                try:
                    process.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
                log.close()

    (output / "runs.json").write_text(json.dumps(run_summaries, indent=2) + "\n")


if __name__ == "__main__":
    main()
