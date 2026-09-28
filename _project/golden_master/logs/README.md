# Archived harness run logs

Output from `run_harness.py` runs during the modernization work — one file
per baseline or verify. Kept as the evidence behind the "verified clean"
claims in `_project/PLAN.md`, which records outcomes but not the raw runs.

Nothing reads these. They are safe to delete; they live in a subdirectory
only so `_project/golden_master/` stays legible, since 60+ loose `.log`
files made it hard to spot the harness itself among them.

The two most recent runs are left in the parent directory, where the harness
writes them.
