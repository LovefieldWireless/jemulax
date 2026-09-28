#!/usr/bin/env python3
"""Run a scenario across several random seeds, and say whether a difference is real.

Why you need this
-----------------
Jemula draws every random number in a simulation - backoff slots, traffic
arrival times, channel errors - from **one** ``java.util.Random``, seeded by
the ``seed`` attribute of ``<JE802StatEval>``. One stream for the whole
simulation.

That has a consequence which is easy to miss and which invalidates the most
natural way to use this simulator. Change any parameter that affects how many
random numbers get drawn - ``dot11EDCACWmin`` is the obvious one, since the
backoff draws from a different range - and every later draw in the run shifts
to a different consumer. The two runs you are comparing no longer share a
random realisation at all. What you measure is:

    (effect of the parameter you changed) + (effect of a different dice roll)

with no way to separate them from a single run.

How large is the second term? Measured on 2026-09-15 with six seeds per arm.
For ``WNMC_WiFi_Multistation`` the same scenario spanned **3.63%** of total
throughput across seeds, while the CWmin change the assignment asks about
averaged **+0.45%** with a standard deviation of **1.51%** - and came out
*negative* for two of the six seeds. The shipped ``seed="1"`` happens to give
+0.86%, nearly double the six-seed mean. A single-run comparison there cannot
support any conclusion about CWmin; roughly 44 seeds would be needed just to
establish that the effect is non-zero.

This is not a property of the simulator in general, which is the useful part.
The packet-size comparison in ``WNMC_MAC_Saturation`` (1000 byte vs 120 byte)
has a seed spread of **0.02%** against an effect of **-80%** - completely
sound from a single run. It is specifically a comparison whose parameter
changes how many random numbers get drawn that cannot be trusted from one run.

So: sweep seeds, and compare distributions rather than numbers.

Usage
-----
Spread of one scenario across seeds 1-5::

    python simulator/engine/resources/sweep_seeds.py my-simulations/scenarios/ETH_Course/WNMC_WiFi_Multistation.xml --seeds 5

Compare two scenarios properly - the thing you actually want::

    python simulator/engine/resources/sweep_seeds.py \\
        my-simulations/scenarios/ETH_Course/WNMC_WiFi_Multistation.xml \\
        my-simulations/scenarios/ETH_Course/WNMC_WiFi_Multistation_CWMin.xml \\
        --seeds 5

Reading the output
------------------
The comparison prints the per-seed difference and the overlap of the two
ranges. If the ranges overlap, the parameter's effect is smaller than the
noise at this number of seeds: either run more seeds or report that the
effect is not resolvable, but do not report the mean difference as if it
were the effect.

Requires a built distribution (``./gradlew :engine:installDist``). Runs every
scenario headlessly regardless of its ``showGui`` setting, and writes results
to a scratch directory it cleans up, so it never touches your own output.
"""
import argparse
import os
import re
import shutil
import statistics
import subprocess
import sys
import time
from pathlib import Path

RESOURCES_DIR = Path(__file__).resolve().parent
# The project folder, where runs work (my-simulations/ and results/ are there).
JEMULA802_DIR = RESOURCES_DIR.parents[2]
ENGINE_LIB = RESOURCES_DIR.parent / "build" / "install" / "engine" / "lib"
SCRATCH_RESULTS = "results_sweep_seeds_tmp_" + str(os.getpid())


def java_executable() -> str:
    """The JVM to run with: $JAVA_BIN, else $JAVA_HOME/bin/java, else PATH."""
    if os.environ.get("JAVA_BIN"):
        return os.environ["JAVA_BIN"]
    if os.environ.get("JAVA_HOME"):
        candidate = Path(os.environ["JAVA_HOME"]) / "bin" / "java"
        for suffix in ("", ".exe"):
            if candidate.with_suffix(suffix).is_file():
                return str(candidate.with_suffix(suffix))
    found = shutil.which("java")
    if not found:
        sys.exit("No java found. Set JAVA_BIN or JAVA_HOME, or put java on PATH.")
    return found


def classpath() -> str:
    jars = sorted(ENGINE_LIB.glob("*.jar"))
    if not jars:
        sys.exit("No jars under " + str(ENGINE_LIB)
                 + "\nRun  ./gradlew :engine:installDist  first.")
    return os.pathsep.join(str(j) for j in jars)


def patched(xml_text: str, seed: int) -> str:
    """Force headless, set the seed, and redirect output to the scratch dir."""
    text = re.sub(r'showGui="[^"]*"', 'showGui="false"', xml_text)
    text = re.sub(r'seed="\d+"', 'seed="' + str(seed) + '"', text, count=1)
    text = re.sub(r'Path2Results="[^"]*"', 'Path2Results="' + SCRATCH_RESULTS + '"',
                  text, count=1)
    return text


def final_throughput(results_dir: Path):
    """Overall throughput in Mb/s from the last row of total_thrp.csv."""
    csv = results_dir / "total_thrp.csv"
    if not csv.is_file():
        return None
    rows = [r for r in csv.read_text(encoding="utf-8").splitlines() if r.strip()]
    if len(rows) < 2:
        return None
    return float(rows[-1].split(",")[5])


def run_one(scenario: Path, seed: int, java: str, cp: str, timeout: int):
    """One headless run. Returns throughput in Mb/s, or None if it failed."""
    # Two things about where this temp copy goes are load-bearing, and both
    # were learned the hard way here and in _project/golden_master:
    #
    #   1. Depth. Scenarios live one level down (my-simulations/scenarios/<sub>/x.xml) and
    #      reference their DTD as "../Jemula802XmlScenarioFileConstraints.dtd".
    #      Putting the copy in my-simulations/scenarios/<sub>/.tmp/ makes that ".." resolve
    #      one directory too deep and every run dies with "cannot find the
    #      DTD". The copy has to sit at the same depth as the original, i.e.
    #      as a sibling directory of <sub>.
    #   2. Filename. Jemula names some of its own outputs after the scenario
    #      file, so renaming the input renames the outputs.
    #
    # The pid in the directory name lets two sweeps run at once without
    # deleting each other's input - the failure that produces is thoroughly
    # misleading (Java reports a missing file that is sitting on disk).
    tmp_dir = scenario.parent.parent / (".sweep-seeds-tmp-" + str(os.getpid()))
    tmp_dir.mkdir(exist_ok=True)
    tmp = tmp_dir / scenario.name
    out = JEMULA802_DIR / SCRATCH_RESULTS
    try:
        tmp.write_text(patched(scenario.read_text(encoding="utf-8"), seed),
                       encoding="utf-8")
        if out.is_dir():
            shutil.rmtree(out, ignore_errors=True)
        proc = subprocess.run(
            [java, "-Xmx1G", "-classpath", cp, "emulator.JE802Starter",
             str(tmp.relative_to(JEMULA802_DIR))],
            cwd=str(JEMULA802_DIR), capture_output=True, text=True, timeout=timeout)
        if proc.returncode != 0:
            sys.stderr.write((proc.stdout + proc.stderr)[-500:] + "\n")
            return None
        return final_throughput(out)
    except subprocess.TimeoutExpired:
        sys.stderr.write("timed out after " + str(timeout) + "s\n")
        return None
    finally:
        tmp.unlink(missing_ok=True)
        try:
            tmp_dir.rmdir()
        except OSError:
            pass
        if out.is_dir():
            shutil.rmtree(out, ignore_errors=True)


def sweep(scenario: Path, seeds, java: str, cp: str, timeout: int):
    values = {}
    for seed in seeds:
        started = time.time()
        value = run_one(scenario, seed, java, cp, timeout)
        elapsed = round(time.time() - started, 1)
        if value is None:
            print("  seed " + str(seed).rjust(3) + "   FAILED  (" + str(elapsed) + "s)",
                  flush=True)
            continue
        values[seed] = value
        print("  seed " + str(seed).rjust(3) + "   " + format(value, ".6f")
              + " Mb/s   (" + str(elapsed) + "s)", flush=True)
    return values


def describe(label: str, values) -> None:
    if not values:
        print(label + ": no successful runs")
        return
    v = list(values.values())
    mean = statistics.fmean(v)
    spread = (max(v) - min(v)) / mean * 100 if mean else float("nan")
    line = (label + ": mean " + format(mean, ".4f")
            + "   range " + format(min(v), ".4f") + " to " + format(max(v), ".4f")
            + "   spread " + format(spread, ".2f") + "%")
    if len(v) > 1:
        line += "   sd " + format(statistics.stdev(v), ".4f")
    print(line)


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Run a scenario across several seeds; optionally compare two.")
    parser.add_argument("scenario", type=Path, help="scenario XML to sweep")
    parser.add_argument("compare_with", type=Path, nargs="?",
                        help="second scenario to compare against, seed for seed")
    parser.add_argument("--seeds", default="5",
                        help="a count (e.g. 5 = seeds 1..5) or an explicit list "
                             "(e.g. 1,7,42). Default 5.")
    parser.add_argument("--timeout", type=int, default=900,
                        help="per-run timeout in seconds (default 900)")
    args = parser.parse_args()

    seeds = ([int(s) for s in args.seeds.split(",")] if "," in args.seeds
             else list(range(1, int(args.seeds) + 1)))
    # Resolve to absolute before anything: the temp copy's path is taken
    # relative to the project folder when handing it to Java, and a
    # relative scenario argument makes that impossible.
    args.scenario = args.scenario.resolve()
    if args.compare_with is not None:
        args.compare_with = args.compare_with.resolve()
    for path in (args.scenario, args.compare_with):
        if path is not None and not path.is_file():
            sys.exit("No such scenario: " + str(path))

    java, cp = java_executable(), classpath()

    print(args.scenario.name + "  (" + str(len(seeds)) + " seeds)")
    first = sweep(args.scenario, seeds, java, cp, args.timeout)
    print()
    describe(args.scenario.stem, first)

    if args.compare_with is None:
        return 0 if first else 1

    print()
    print(args.compare_with.name + "  (" + str(len(seeds)) + " seeds)")
    second = sweep(args.compare_with, seeds, java, cp, args.timeout)
    print()
    describe(args.compare_with.stem, second)

    shared = [s for s in seeds if s in first and s in second]
    if not shared:
        print("\nNo seed produced a result for both scenarios.")
        return 1

    print()
    print("per-seed difference (second vs first):")
    diffs = []
    for seed in shared:
        pct = (second[seed] - first[seed]) / first[seed] * 100
        diffs.append(pct)
        print("  seed " + str(seed).rjust(3) + "   " + format(pct, "+.2f") + "%")

    a, b = [first[s] for s in shared], [second[s] for s in shared]
    overlap = min(max(a), max(b)) - max(min(a), min(b))
    print()
    print("mean difference: " + format(statistics.fmean(diffs), "+.2f") + "%")
    if len(diffs) > 1:
        print("per-seed sd    : " + format(statistics.stdev(diffs), ".2f") + "%")
    if min(diffs) < 0 < max(diffs):
        print("\nThe difference CHANGES SIGN across seeds. At this number of seeds the"
              "\nparameter's effect is not resolvable from run-to-run variation - do not"
              "\nreport the mean difference as the effect.")
    elif overlap > 0:
        print("\nThe two ranges OVERLAP. The effect is smaller than the spread at this"
              "\nnumber of seeds; run more seeds before drawing a conclusion.")
    else:
        print("\nThe two ranges are disjoint across " + str(len(shared))
              + " seeds, so the effect is larger than"
              "\nthe run-to-run variation observed here.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
