#!/usr/bin/env python3
"""Generate a Jemula802 scenario with N sending stations from an existing one.

Why this exists in this form
---------------------------
The previous version of this file did not run at all - it raised
``SyntaxError`` on import (a stray ``1f.write(scenario)``, ``return``
statements outside any function, dedented loop bodies, and method chains
split across lines without parentheses). It also could not have produced
anything useful even after fixing the syntax, because its ``header``,
``footer`` and per-station templates were all the literal string ``"..."``,
waiting for someone to paste XML into the source.

Rather than leave a broken stub as the project's only scenario-authoring
tool, this version works by *cloning a real scenario* and rewriting its
station list. That means the templates are always valid, always current with
the DTD, and never need to be maintained by hand in this file.

Usage
-----
From the project folder:

    python simulator/engine/resources/generate_scenario.py --stations 8
    python simulator/engine/resources/generate_scenario.py --stations 8 --template my-simulations/scenarios/examples/HelloWorld_FourStations.xml -o my-simulations/scenarios/examples/my_scenario.xml

The template must contain at least one receiving station (the lowest MAC
address, which every sender targets) and at least one sending station; the
sender is the block that gets replicated. Station MAC addresses are
renumbered consecutively from the receiver's address.

Check the result before trusting it::

    python ../../_project/golden_master/run_harness.py verify

A new scenario is picked up by the harness automatically, so it needs a
baseline snapshot before ``verify`` will pass - see the "Adding a scenario"
section of the top-level README.
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

DEFAULT_TEMPLATE = Path(__file__).resolve().parents[3] / "my-simulations" / "scenarios" / "examples" / "HelloWorld_FourStations.xml"

STATION_BLOCK = re.compile(r"[ \t]*<JE802Station\b.*?</JE802Station>\s*", re.DOTALL)
MAC_ATTR = re.compile(r'(dot11MACAddress=")(\d+)(")')


def station_blocks(xml_text: str) -> list[str]:
    """Every <JE802Station>...</JE802Station> block, in document order."""
    blocks = STATION_BLOCK.findall(xml_text)
    if len(blocks) < 2:
        raise SystemExit(
            f"template needs at least 2 <JE802Station> blocks (a receiver and a "
            f"sender), found {len(blocks)}"
        )
    return blocks


def mac_of(block: str) -> int:
    match = MAC_ATTR.search(block)
    if match is None:
        raise SystemExit("a <JE802Station> block has no dot11MACAddress attribute")
    return int(match.group(2))


def with_mac(block: str, mac: int) -> str:
    return MAC_ATTR.sub(lambda m: f"{m.group(1)}{mac}{m.group(3)}", block)


def build(xml_text: str, station_count: int) -> str:
    blocks = station_blocks(xml_text)
    receiver, sender = blocks[0], blocks[1]
    base_mac = mac_of(receiver)

    senders = "".join(with_mac(sender, base_mac + i + 1) for i in range(station_count))

    # Replace the whole run of station blocks with receiver + N senders.
    first = xml_text.index(blocks[0])
    last = xml_text.index(blocks[-1]) + len(blocks[-1])
    return xml_text[:first] + receiver + senders + xml_text[last:]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--stations", type=int, required=True,
                        help="number of SENDING stations (the receiver is added on top)")
    parser.add_argument("--template", type=Path, default=DEFAULT_TEMPLATE,
                        help=f"scenario to clone (default: {DEFAULT_TEMPLATE.name})")
    parser.add_argument("-o", "--output", type=Path,
                        help="where to write (default: <template dir>/generated_<N>stations.xml)")
    args = parser.parse_args()

    if args.stations < 1:
        parser.error("--stations must be at least 1")
    if not args.template.is_file():
        parser.error(f"template not found: {args.template}")

    output = args.output or args.template.with_name(f"generated_{args.stations}stations.xml")
    output.write_text(build(args.template.read_text(encoding="utf-8"), args.stations),
                      encoding="utf-8")

    print(f"wrote {output} ({args.stations} sending stations, cloned from {args.template.name})")
    print("Remember to snapshot a baseline before running `verify` - see the README.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
