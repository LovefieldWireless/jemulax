#!/usr/bin/env python3
"""Golden-master regression harness for Jemula802 scenarios.

Two modes:
  baseline  - run every known-good scenario, snapshot its result folder as
              the accepted "truth" under _project/golden_master/baseline/.
  verify    - rerun every scenario and diff its output against that baseline,
              failing loudly on any mismatch.

Why this exists: every refactor/cleanup/optimization in this project must be
behavior-preserving (see ../GUIDE.md rule 1). This is the thing that proves it.

Notes on comparison:
  - .csv files are compared line-for-line, exact match required.
  - .m files are compared the same way except lines matching
    `% Result "..." <timestamp>.` are ignored (the only non-deterministic
    content Jemula emits - a wall-clock timestamp comment).
  - .kml files are compared exactly (observed deterministic given a fixed
    seed - no timestamps found in them).
  - Scenarios in EXPECTED_TO_FAIL are allowed to raise (currently: the one
    referencing a NameOfAlgorithm class that only exist in the separate
    "Jemula Changes" overlay, not yet folded into this tree).

Usage:
  python run_harness.py baseline [--quick] [--no-rebuild]
  python run_harness.py verify [--quick] [--no-rebuild]
  python run_harness.py --self-test    # check the comparison logic itself

--quick skips WNMC_WiFi_Multistation_Long.xml (37 stations, 400s simulated -
by far the slowest scenario, ~5-8 minutes of the run's ~10 total) for fast
iteration while developing a change. Always run a full pass (no --quick)
before considering a change verified - GUIDE.md rule 2.

--no-rebuild skips the automatic `./gradlew :engine:installDist` this
script otherwise always runs first. Found the hard way during this
project's own modernization: the classpath below points at Gradle's build
output, not source, so without a rebuild step this harness would happily
report "clean" against stale bytecode after an edit - a silent false
negative that defeats the whole point of the harness. Only pass
--no-rebuild if you've just rebuilt yourself and want to save the ~1s.
"""
import atexit
import re
import shutil
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
JEMULA_DIR = REPO_ROOT / "simulator" / "kernel"
JEMULA802_DIR = REPO_ROOT / "simulator" / "engine"
# Runs work in the project folder, as the console and the Docker image do:
# my-simulations/ and results/ are there.
RUN_DIR = REPO_ROOT
BASELINE_DIR = Path(__file__).resolve().parent / "baseline"
import os
import shutil


def _find_java() -> str:
    """The java used to run scenarios.

    This used to be one hardcoded absolute path to JDK 18, so the harness only
    ran on the single machine that happened to have exactly that JDK; anywhere
    else it died with a bare WinError 2 that says nothing about the cause. The
    build no longer pins a JDK either, so neither does this: JAVA_BIN wins if
    set, then JAVA_HOME, then whatever is on PATH.
    """
    explicit = os.environ.get("JAVA_BIN")
    if explicit:
        return explicit
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidate = Path(java_home) / "bin" / ("java.exe" if os.name == "nt" else "java")
        if candidate.exists():
            return str(candidate)
    found = shutil.which("java")
    if found:
        return found
    raise SystemExit(
        "No java found. Set JAVA_BIN to a java executable, set JAVA_HOME, "
        "or put java on PATH."
    )


JAVA_EXE = _find_java()

SCENARIOS_DIR = REPO_ROOT / "my-simulations" / "scenarios"
# Directory holding the throwaway headless-patched copy of whichever
# scenario is currently running - see run_scenario() for the full rationale.
# Its *location* is load-bearing in two ways, both verified against the tree:
#   1. Real scenarios all live exactly one level down (my-simulations/scenarios/<sub>/x.xml)
#      and reference their DTD as "../Jemula802XmlScenarioFileConstraints.dtd".
#      Putting this dir at the same depth (my-simulations/scenarios/.harness-tmp/x.xml) makes
#      that same relative path still resolve to my-simulations/scenarios/<the DTD>.
#   2. The copy keeps the original *filename*, because Jemula names some of
#      its own outputs after the scenario file (the results dir gets a
#      <scenario>.kml and a copy of <scenario>.xml). Renaming the input would
#      rename those outputs and show up as spurious MISSING/EXTRA file
#      mismatches against the baseline - which is exactly what a first
#      attempt at this fix did, caught by the very next verify run.
# Scenario basenames are unique across subdirectories (checked), so one flat
# temp dir cannot collide.
HARNESS_TMP_DIR = SCENARIOS_DIR / ".harness-tmp"

SCENARIOS = sorted(
    p for p in SCENARIOS_DIR.glob("**/*.xml") if HARNESS_TMP_DIR not in p.parents
)

EXPECTED_TO_FAIL = {
    # WNMC_Resource_Sharing.xml uses NameOfAlgorithm="MYALG"/"YOURALG", which
    # don't exist anywhere in this repo (only "WNMC_MYALG.java" in the
    # separate, not-yet-folded-in "Jemula Changes" overlay does). This USED
    # TO silently substitute a no-op "None" algorithm and "succeed" with
    # plausible-looking results for an algorithm that was never actually
    # used (see _project/notes/inventory.md, bug #2) - fixed in Phase 2:
    # JE802_11Mlme.java's ClassNotFoundException/NoClassDefFoundError
    # handlers now call error() (-> JEmulaFatalException) instead of
    # silently falling back, so this scenario now correctly fails until the
    # "Jemula Changes" overlay is folded in. Expected, not a regression.
    "WNMC_Resource_Sharing.xml",
}
# WNMC_Moving_Stations.xml's mobility-trace-fallback crash (bug #1 in
# inventory.md - a hardcoded personal path, "H:/MobilitySim/Ugur_test/
# Filter_0", that existed nowhere but the original developer's machine) is
# FIXED as of Phase 2: JE802MobilitySimTraceParser now falls back to the
# bundled samples under resources/traces/. This scenario runs cleanly now
# and gets a real baseline snapshot like everything else - no longer listed
# here.

# Jemula stamps a java.util.Date.toString() timestamp into .m files twice:
# once in the header comment (`% Result "name". Mon Sep 07 22:49:12 CEST
# 2026.`) and once trailing the closing `];` of the data matrix (`]; % Mon
# Sep 07 22:49:25 CEST 2026`). Strip just the timestamp *suffix*, not the
# whole line, since the second occurrence shares a line with real content
# (`];`) that must still be compared.
JAVA_DATE_SUFFIX = re.compile(
    r'(Mon|Tue|Wed|Thu|Fri|Sat|Sun) \w{3} \d{1,2} \d{2}:\d{2}:\d{2} \S+ \d{4}\.?\s*$'
)

# Points at the Gradle-produced distribution (`./gradlew :engine:installDist`)
# rather than a hand-maintained jar list - this is what actually proves the
# Ant -> Gradle migration (Phase 1) didn't change behavior, and it's the same
# artifact the Docker image (Phase 4) will run.
# Computed lazily (see refresh_classpath(), called from main() after the
# rebuild step) rather than at import time - otherwise a first-ever run
# against an empty/missing build/install dir would freeze CLASSPATH at ""
# even after rebuild() populates it.
_ENGINE_LIB_DIR = JEMULA802_DIR / "build" / "install" / "engine" / "lib"
CLASSPATH = ""


LOCK_PATH = Path(__file__).resolve().parent / ".harness.lock"


def _pid_is_alive(pid: int) -> bool:
    """True if a process with this pid currently exists."""
    if sys.platform == "win32":
        out = subprocess.run(["tasklist", "/FI", f"PID eq {pid}", "/NH"],
                             capture_output=True, text=True)
        return str(pid) in out.stdout
    try:
        os.kill(pid, 0)
    except (ProcessLookupError, PermissionError) as exc:
        return isinstance(exc, PermissionError)
    return True


def acquire_lock() -> None:
    """Refuse to start if another harness run is already in flight.

    run_scenario()'s docstring has always warned that two concurrent runs
    corrupt each other - same per-scenario results directory, same temp
    scenario filename. Nothing enforced it, and the failure it produces is
    thoroughly misleading: the two runs delete each other's temp scenario, so
    Java reports "cannot find the file specified" for a scenario that is
    sitting on disk, and the natural reading is a harness path bug rather
    than a second process. It cost a full verify to diagnose. A comment
    telling a human not to do something is not a safeguard when the thing
    doing it is an automated agent that has forgotten about its own earlier
    background run.

    A stale lock (holder no longer alive) is taken over rather than treated
    as an error, so a killed run does not wedge the harness permanently.
    """
    if LOCK_PATH.exists():
        try:
            holder = int(LOCK_PATH.read_text(encoding="utf-8").split()[0])
        except (ValueError, IndexError):
            holder = -1
        if holder > 0 and holder != os.getpid() and _pid_is_alive(holder):
            print(f"[lock] another harness run is already in flight (pid {holder}).\n"
                  f"       Concurrent runs corrupt each other's results - see\n"
                  f"       run_scenario()'s docstring. Wait for it to finish, or\n"
                  f"       kill pid {holder} and delete {LOCK_PATH.name}.")
            sys.exit(3)
        print(f"[lock] taking over a stale lock from dead pid {holder}", flush=True)
    LOCK_PATH.write_text(f"{os.getpid()}\n", encoding="utf-8")


def release_lock() -> None:
    """Drop this run's lock, but never someone else's."""
    try:
        if LOCK_PATH.exists() and LOCK_PATH.read_text(encoding="utf-8").split()[0] == str(os.getpid()):
            LOCK_PATH.unlink(missing_ok=True)
    except (OSError, IndexError):
        pass


def rmtree_robust(path: Path, attempts: int = 5) -> None:
    """shutil.rmtree that tolerates Windows' asynchronous file deletion.

    A verify died mid-run with FileNotFoundError raised from inside rmtree:
    a results file vanished between the directory listing and the unlink.
    On Windows a delete only completes once the last handle closes, so a
    just-exited JVM (or a virus scanner, or the search indexer) is enough to
    make a single rmtree pass race with itself. The harness is the instrument
    that decides whether a change shipped, so it crashing halfway leaves no
    verdict at all - worth a retry loop.
    """
    for attempt in range(attempts):
        try:
            shutil.rmtree(path)
            return
        except FileNotFoundError:
            if not path.exists():
                return  # someone else finished the job; that is the desired state
        except (PermissionError, OSError):
            if attempt == attempts - 1:
                raise
        time.sleep(0.2 * (attempt + 1))
    if path.exists():
        shutil.rmtree(path, ignore_errors=True)


def sweep_harness_temp_files() -> None:
    """Delete any scenario copies left behind by a previously killed run.

    Safe only because acquire_lock() has already established that no other
    run is in flight - without that, this deletes the *live* temp scenario of
    a concurrent run.
    """
    if not HARNESS_TMP_DIR.is_dir():
        return
    for stale in HARNESS_TMP_DIR.glob("*.xml"):
        stale.unlink(missing_ok=True)
        print(f"[sweep] removed leftover harness temp file: "
              f"{stale.relative_to(RUN_DIR)}", flush=True)


def refresh_classpath():
    global CLASSPATH
    CLASSPATH = ";".join(str(p) for p in _ENGINE_LIB_DIR.glob("*.jar"))
    if not CLASSPATH:
        print(f"[rebuild] No jars found under {_ENGINE_LIB_DIR} - the build "
              "didn't produce a distribution (or --no-rebuild was passed on "
              "a machine that's never built). Aborting instead of letting "
              "every scenario fail one-by-one with a confusing "
              "ClassNotFoundException.")
        sys.exit(2)


def force_headless(xml_text: str) -> str:
    """Return xml_text with showGui="true" forced to "false" inside JE802Control.

    Only the run's GUI flag changes - everything that affects numeric output
    (seed, durations, phy/mac parameters, ...) is left untouched.

    There are TWO independent GUI toggles in a Jemula scenario, easy to miss
    since only one is on the top-level <JE802Control> element:
    - JE802Control@showGui: the live per-station packet timeline window.
    - JE802Mlme@ShowPlot (one per station, can differ per station): a
      JFreeChart plot of that station's algorithm parameters, wired up
      independently of showGui. WNMC_Moving_Stations.xml has showGui="false"
      but one station's ShowPlot="true" - that alone was enough to spawn a
      Swing/JFreeChart window and keep the JVM alive forever (a non-daemon
      AWT thread), which looked like a hang and cost real debugging time
      before this fix. Force both off for headless harness runs.
    """
    xml_text = re.sub(r'(<JE802Control\b[^>]*\bshowGui=")true(")', r'\g<1>false\2', xml_text, count=1)
    xml_text = re.sub(r'(<JE802Mlme\b[^>]*\bShowPlot=")true(")', r'\g<1>false\2', xml_text)
    return xml_text


def get_results_path(xml_text: str) -> str:
    root = ET.fromstring(xml_text)
    stat_eval = root.find(".//JE802StatEval")
    return stat_eval.get("Path2Results")


def run_scenario(scenario_path: Path) -> tuple[bool, str, Path | None]:
    """Run one scenario headlessly. Returns (succeeded, log_text, results_dir_or_None).

    The headless-patched scenario is written to a throwaway sibling file and
    Java is pointed at that, rather than overwriting the real (git-tracked)
    scenario and restoring it in a `finally`. The overwrite-and-restore
    approach worked right up until something killed the harness mid-run:
    the restore never happened and a tracked scenario file was left
    truncated to 0 bytes in the working tree, which then broke every
    subsequent run with a confusing "no element found" XML parse error.
    A temp file makes the worst case a harmless leftover instead of a
    corrupted repo.

    Note this does NOT make the harness safe to run twice at once: both runs
    would still write the same per-scenario results directory (and the same
    temp filename), so they would corrupt each other's output. Nor is it safe
    to run a Gradle build while a verify is in flight - scenarios execute
    against build/install/engine/lib, so a rebuild mid-run swaps the jar and
    the earlier scenarios end up compared against different bytecode than the
    later ones. One at a time.

    See HARNESS_TMP_DIR for why the copy goes where it goes and why it keeps
    the original filename - both are load-bearing, not cosmetic.
    """
    original_text = scenario_path.read_text(encoding="utf-8")
    patched_text = force_headless(original_text)
    results_rel = get_results_path(patched_text)
    results_dir = RUN_DIR / results_rel if results_rel else None
    HARNESS_TMP_DIR.mkdir(parents=True, exist_ok=True)
    patched_path = HARNESS_TMP_DIR / scenario_path.name

    try:
        # Not every writer in Jemula truncates its output before writing
        # (JEStatsOutput does; JE802TCPRetransmissionEval does not - it opens
        # in append mode with no "clear at start of run" step, a real, minor
        # production bug found via exactly this gap: two harness runs in a
        # row without this cleanup silently doubled its .txt files, which
        # first looked like a false regression). Always start from a clean
        # results directory so the harness's own runs can never do the same.
        if results_dir is not None and results_dir.is_dir():
            rmtree_robust(results_dir)

        patched_path.write_text(patched_text, encoding="utf-8")
        rel_scenario = patched_path.relative_to(RUN_DIR)
        proc = subprocess.run(
            [JAVA_EXE, "-Xmx1G", "-classpath", CLASSPATH, "emulator.JE802Starter", str(rel_scenario)],
            cwd=str(RUN_DIR),
            capture_output=True, text=True, timeout=900,  # 04_long needs headroom (37 stations, 400s simulated)
        )
        log = proc.stdout + proc.stderr
        succeeded = proc.returncode == 0 and results_dir is not None and results_dir.is_dir()
        return succeeded, log, results_dir if results_dir and results_dir.is_dir() else None
    except subprocess.TimeoutExpired as e:
        return False, f"TIMEOUT after {e.timeout}s", None
    finally:
        patched_path.unlink(missing_ok=True)


def compare_file(baseline_file: Path, current_file: Path) -> list[str]:
    """Compare one result file against its baseline.

    Bytes first. That is not an optimisation - it is the only comparison that
    is correct for the binary artifacts in the baseline (.kmz archives, and
    the .png/.jpg/.dae models copied beside them). The text path below reads
    with errors="replace", which maps every undecodable byte to U+FFFD, so two
    *different* binaries routinely collapse to the same string and compared
    equal. That was a silent false pass for every binary file the harness has
    ever checked; it did not bite only because the model and texture files
    never change.

    If the bytes match, nothing else needs saying. If they differ, fall
    through to the line-based comparison, which exists for two reasons: .m
    files carry a wall-clock timestamp that is a legitimate difference, and a
    first-differing-line message is far more useful than "these bytes differ".
    """
    problems = []
    b_bytes = baseline_file.read_bytes()
    c_bytes = current_file.read_bytes()
    if b_bytes == c_bytes:
        return problems

    try:
        b_text = b_bytes.decode("utf-8")
        c_text = c_bytes.decode("utf-8")
    except UnicodeDecodeError:
        # Genuinely binary and genuinely different - no line diff to give.
        problems.append(
            f"binary content differs: {baseline_file.name} "
            f"({len(b_bytes)} vs {len(c_bytes)} bytes)")
        return problems

    b_lines = b_text.splitlines()
    c_lines = c_text.splitlines()
    if baseline_file.suffix == ".m":
        b_lines = [JAVA_DATE_SUFFIX.sub("", l).rstrip() for l in b_lines]
        c_lines = [JAVA_DATE_SUFFIX.sub("", l).rstrip() for l in c_lines]
    if b_lines != c_lines:
        problems.append(f"content differs: {baseline_file.name} ({len(b_lines)} vs {len(c_lines)} lines)")
        for i, (b, c) in enumerate(zip(b_lines, c_lines)):
            if b != c:
                problems.append(f"  first diff at line {i+1}:\n    baseline: {b!r}\n    current : {c!r}")
                break
    return problems


def compare_dirs(baseline_dir: Path, current_dir: Path) -> list[str]:
    problems = []
    baseline_files = {p.relative_to(baseline_dir) for p in baseline_dir.rglob("*") if p.is_file()}
    current_files = {p.relative_to(current_dir) for p in current_dir.rglob("*") if p.is_file()}
    for missing in sorted(baseline_files - current_files):
        problems.append(f"MISSING file (present in baseline, not in current run): {missing}")
    for extra in sorted(current_files - baseline_files):
        problems.append(f"EXTRA file (not in baseline): {extra}")
    for common in sorted(baseline_files & current_files):
        problems.extend(compare_file(baseline_dir / common, current_dir / common))
    return problems


QUICK_SKIP = {"WNMC_WiFi_Multistation_Long.xml"}  # 37 stations, 400s simulated - by far the slowest


def rebuild():
    """Rebuild the engine distribution this harness's CLASSPATH points at.

    See the --no-rebuild note in this module's docstring for why this is
    not optional by default.
    """
    gradlew = str(REPO_ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
    print("[rebuild] ./gradlew :engine:installDist ...", flush=True)
    proc = subprocess.run([gradlew, ":engine:installDist"], cwd=str(REPO_ROOT))
    if proc.returncode != 0:
        print("[rebuild] FAILED - aborting, results would be stale/wrong.")
        sys.exit(2)


def _make_stdout_encoding_proof() -> None:
    """Stop the harness from dying while it reports a failure.

    A verify run mismatched, reached the "Mismatches:" block, and then died
    with a UnicodeEncodeError: Windows consoles default to cp1252, and the
    diff text it was printing contained a character outside that codepage.
    The mismatch detail - the entire reason the run existed - was lost, and
    the traceback pointed at the print statement rather than at anything
    real.

    A test harness must never fail while describing a failure, so replace
    unencodable characters instead of raising. Python 3.7+ can reconfigure
    the existing streams in place; if that is unavailable for any reason,
    carrying on unprotected is still better than refusing to run.
    """
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(errors="replace")
        except (AttributeError, ValueError):
            pass


def self_test(quiet: bool = False) -> int:
    """Check the comparison logic this harness's verdicts rest on.

    The harness is the instrument that decides whether a change shipped, and
    it is code, so it can be wrong. It was: compare_file used to read every
    result with errors="replace", which maps each undecodable byte to U+FFFD,
    so two DIFFERENT binaries collapsed to the same string and compared equal.
    That is a false pass - the worst failure mode an instrument has, because
    nothing in the output says it happened.

    These cases would have caught it. Run with `--self-test`; no lock is taken
    and no scenario is executed, so it is safe to run at any time.
    """
    failures = []

    def check(name, condition):
        if not quiet or not condition:
            print(("  PASS  " if condition else "  FAIL  ") + name, flush=True)
        if not condition:
            failures.append(name)

    with tempfile.TemporaryDirectory() as tmp:
        d = Path(tmp)

        # The regression: distinct bytes that both decode to U+FFFD.
        a, b = d / "a.kmz", d / "b.kmz"
        a.write_bytes(b"PK" + bytes([0x03, 0x04, 0x80]) + b"payload")
        b.write_bytes(b"PK" + bytes([0x03, 0x04, 0x81]) + b"payload")
        check("differing binaries are reported as different", bool(compare_file(a, b)))

        same = d / "same.kmz"
        same.write_bytes(a.read_bytes())
        check("identical binaries are reported as identical", not compare_file(a, same))

        # .m files carry a wall-clock timestamp, which is a legitimate diff.
        m1, m2 = d / "r1.m", d / "r2.m"
        m1.write_text('% Result "x". Mon Sep 07 22:49:12 CEST 2026.\nv = [1 2 3];\n', encoding="utf-8")
        m2.write_text('% Result "x". Tue Sep 08 09:15:44 CEST 2026.\nv = [1 2 3];\n', encoding="utf-8")
        check("a .m differing only by its timestamp is not a mismatch", not compare_file(m1, m2))

        m3 = d / "r3.m"
        m3.write_text('% Result "x". Mon Sep 07 22:49:12 CEST 2026.\nv = [1 2 4];\n', encoding="utf-8")
        check("a .m differing in its data IS a mismatch", bool(compare_file(m1, m3)))

        # Text files still get a useful line diff.
        c1, c2 = d / "r1.csv", d / "r2.csv"
        c1.write_text("t,v\n0,1\n", encoding="utf-8")
        c2.write_text("t,v\n0,2\n", encoding="utf-8")
        problems = compare_file(c1, c2)
        check("a differing .csv names the first differing line",
              bool(problems) and any("line 2" in p for p in problems))

        # Appearing and vanishing files are noticed, not just changed ones.
        base, cur = d / "base", d / "cur"
        (base / "sub").mkdir(parents=True)
        (cur / "sub").mkdir(parents=True)
        (base / "only_in_baseline.csv").write_text("x", encoding="utf-8")
        (cur / "only_in_current.csv").write_text("x", encoding="utf-8")
        dir_problems = compare_dirs(base, cur)
        check("a file missing from the run is reported",
              any("MISSING" in p for p in dir_problems))
        check("a file the run added is reported",
              any("EXTRA" in p for p in dir_problems))

    if failures:
        print("SELF-TEST FAILED: " + str(len(failures)) + " check(s) - "
              "the harness cannot be trusted until these pass")
        return 1
    if not quiet:
        print("self-test: all checks passed")
    return 0


def main():
    _make_stdout_encoding_proof()
    args = sys.argv[1:]
    if "--self-test" in args:
        sys.exit(self_test())
    quick = "--quick" in args
    args = [a for a in args if a != "--quick"]
    no_rebuild = "--no-rebuild" in args
    args = [a for a in args if a != "--no-rebuild"]
    if len(args) != 1 or args[0] not in ("baseline", "verify"):
        print(__doc__)
        sys.exit(2)
    mode = args[0]

    # Check the instrument before trusting its verdict. This costs a fraction
    # of a second and closes the gap that made Phase 33 possible: compare_file
    # had a false pass on binary files for the whole life of the project, and
    # a harness that is wrong in that direction says nothing about itself -
    # every run looks exactly like a clean one. Aborting here beats producing
    # a confident "19 ok" from logic that cannot tell two files apart.
    if self_test(quiet=True) != 0:
        print("[self-test] FAILED - refusing to run, because a broken harness "
              "reports success and failure identically. "
              "Run `python run_harness.py --self-test` for the detail.")
        sys.exit(4)

    acquire_lock()
    atexit.register(release_lock)

    sweep_harness_temp_files()
    if not no_rebuild:
        rebuild()
    refresh_classpath()

    scenarios = [s for s in SCENARIOS if not (quick and s.name in QUICK_SKIP)]
    total = len(scenarios)
    ok, failed, expected_fail_ok, expected_fail_unexpectedly_passed = 0, 0, 0, 0
    mismatches = []

    for scenario_path in scenarios:
        name = scenario_path.name
        # Every progress line flushes, including the results below. Only the
        # "scenario starting" half used to, and stdout is block-buffered when
        # redirected to a file - so a run watched through its log appeared to
        # sit on one scenario for many minutes and then jump several at once.
        # That is indistinguishable from a hang, and a hung harness is exactly
        # what you go looking for in that log.
        print(f"[{mode}] {scenario_path.relative_to(RUN_DIR)} ...", end=" ", flush=True)
        succeeded, log, results_dir = run_scenario(scenario_path)

        if name in EXPECTED_TO_FAIL:
            if succeeded:
                print("UNEXPECTEDLY PASSED (was documented as expected-to-fail - update EXPECTED_TO_FAIL)", flush=True)
                expected_fail_unexpectedly_passed += 1
            else:
                print("failed as expected (documented)", flush=True)
                expected_fail_ok += 1
            continue

        if not succeeded:
            print("FAILED TO RUN", flush=True)
            print(log[-2000:])
            failed += 1
            continue

        scenario_baseline_dir = BASELINE_DIR / scenario_path.stem
        if mode == "baseline":
            if scenario_baseline_dir.exists():
                shutil.rmtree(scenario_baseline_dir)
            shutil.copytree(results_dir, scenario_baseline_dir)
            print("snapshotted", flush=True)
            ok += 1
        else:
            if not scenario_baseline_dir.exists():
                print(f"NO BASELINE FOUND at {scenario_baseline_dir} - run `baseline` mode first")
                failed += 1
                continue
            problems = compare_dirs(scenario_baseline_dir, results_dir)
            if problems:
                print("MISMATCH", flush=True)
                mismatches.append((name, problems))
                failed += 1
            else:
                print("match", flush=True)
                ok += 1

    print()
    print("=" * 70)
    print(f"{mode}: {ok} ok, {failed} failed, {expected_fail_ok} expected-failures confirmed, "
          f"{expected_fail_unexpectedly_passed} expected-failures now passing (total scenarios: {total})")
    if mismatches:
        print()
        print("Mismatches:")
        for name, problems in mismatches:
            print(f"  {name}:")
            for p in problems:
                print(f"    {p}")
    print("=" * 70)
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
