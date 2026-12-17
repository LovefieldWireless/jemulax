#!/usr/bin/env python3
"""Check the completed Madrid runs and plot their actual TX and RX times."""
import csv
import json
from pathlib import Path

RESULTS = Path(__file__).resolve().parents[1] / "results"
PREFIX = "JemulaX_Sat01_Madrid_"


def rows(data, values, fields):
    columns = data[fields]
    flat = data[values]
    return [dict(zip(columns, flat[i:i + len(columns)], strict=True))
            for i in range(0, len(flat), len(columns))]


def require(valid, message):
    if not valid:
        raise ValueError(message)


def read_run(suffix):
    directory = RESULTS / (PREFIX + suffix)
    script = (directory / "timeline.js").read_text(encoding="utf-8")
    data = json.loads(script.split(" = ", 1)[1].strip().removesuffix(";"))
    require(data["spectrumEndMs"] == 220 and data["spectrumCutMs"] is None
            and not data["skipped"], "Missing or truncated packet/spectrum recording")
    require((directory / data["animationFile"]).is_file(), "Run has not finished exporting")
    frames = rows(data, "frames", "frameFields")
    signals = rows(data, "spectrum", "spectrumFields")
    txops = rows(data, "txops", "txopFields")
    require(len(frames) == len(signals) == 80 and len(txops) == 20,
            f"{suffix} needs 20 successful RTS/CTS/DATA/ACK exchanges")
    with (directory / "total_thrp.csv").open(encoding="utf-8") as source:
        totals = list(csv.reader(source))[-1]
        require(float(totals[2]) == 20 and float(totals[4]) == 20000,
                f"{suffix} delivery totals do not match the two 10-packet bursts")

    exchanges = []
    for i, txop in enumerate(txops):
        sender, peer = (2, 66) if i < 10 else (66, 2)
        block = []
        for j, kind in enumerate(("rts", "cts", "data", "ack")):
            tx, rx = frames[4*i+j], signals[4*i+j]
            source, destination = (sender, peer) if j % 2 == 0 else (peer, sender)
            require(data["stations"][tx["row"]] == rx["source"] == source
                    and rx["receiver"] == destination and tx["seq"] == rx["seq"] == i % 10
                    and data["labels"][tx["label"]] == data["labels"][int(rx["type"])] == kind
                    and tx["dur"] == rx["dur"] and rx["power_mW"] > 0,
                    f"{suffix} exchange {i+1} has an unexpected {kind} frame")
            # Integer microseconds keep narrow control frames and SIFS exact.
            sent, received, duration = [round(ms * 1000) for ms in (tx["t"], rx["t"], tx["dur"])]
            require(received > sent if suffix == "ToF" else received == sent, "Unexpected flight time")
            require(not block or sent == block[-1][1] + block[-1][2] + 16, "Response did not follow SIFS")
            block.append([sent, received, duration])
        end = block[-1][1] + block[-1][2]
        require(round(txop["t"] * 1000) == block[0][0]
                and round(txop["dur"] * 1000) == end - block[0][0]
                and (i+1)*10000 <= block[0][0] < end <= (i+2)*10000,
                f"{suffix} exchange {i+1} failed to finish before the next packet")
        exchanges.append(block)
    return exchanges


def main():
    runs = [read_run(s) for s in ("ToF", "NoToF")]
    require(all(a[0][0] == b[0][0] for a, b in zip(*runs)), "RTS start times differ")
    template = Path(__file__).with_name("madrid-timelines.html").read_text(encoding="utf-8")
    page = RESULTS / (PREFIX + "compare.html")
    page.write_text(template.replace("__RUNS__", json.dumps(runs)), encoding="utf-8")
    print(f"Verified 20 exchanges per run. Comparison saved to {page}")


if __name__ == "__main__":
    main()
