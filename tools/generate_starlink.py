#!/usr/bin/env python3
"""Generate an offline, real-orbit Starlink geometry scenario from a dated GP JSON snapshot.

Install tools/requirements-starlink.txt first. No catalogue entries are silently dropped.
Run the generated XML normally; radioEnabled=false bypasses the pairwise radio table.
"""
import argparse
from copy import deepcopy
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import xml.etree.ElementTree as ET

import numpy as np
from sgp4 import omm
from sgp4.api import Satrec, jday, SGP4_ERRORS
from sgp4.propagation import gstime
from generate_constellation import GROUND_STATIONS
from generate_orbit_trace import EARTH_RADIUS_M

SOURCE = 'https://celestrak.org/NORAD/elements/gp.php?GROUP=starlink&FORMAT=json'


def geodetic(ecef):
    """ECEF metres to WGS84 geodetic latitude/longitude/height, including poles."""
    x, y, z = ecef.T
    a, e2 = 6378137.0, 6.6943799901413165e-3
    p = np.hypot(x, y)
    lat = np.arctan2(z, p * (1 - e2))
    for _ in range(8):
        n = a / np.sqrt(1 - e2 * np.sin(lat) ** 2)
        lat = np.arctan2(z + e2 * n * np.sin(lat), p)
    height = p * np.cos(lat) + z * np.sin(lat) - a * np.sqrt(1 - e2 * np.sin(lat) ** 2)
    return np.column_stack((np.degrees(lat), np.degrees(np.arctan2(y, x)), height))


def propagate(record, epoch, offsets):
    satellite = Satrec()
    omm.initialize(satellite, record)
    jd, fraction = jday(epoch.year, epoch.month, epoch.day, epoch.hour, epoch.minute,
                        epoch.second + epoch.microsecond / 1e6)
    fractions = fraction + offsets / 86400
    errors, positions, _ = satellite.sgp4_array(np.full(len(offsets), jd), fractions)
    failed = np.flatnonzero(errors)
    if len(failed):
        i = int(failed[0])
        raise ValueError(f"{record['OBJECT_NAME']} / {record['NORAD_CAT_ID']} at +{offsets[i]} s: "
                         + SGP4_ERRORS[int(errors[i])])
    theta = np.array([gstime(jd + f) for f in fractions])
    c, s = np.cos(theta), np.sin(theta)
    ecef = np.column_stack((c * positions[:, 0] + s * positions[:, 1],
                           -s * positions[:, 0] + c * positions[:, 1], positions[:, 2])) * 1000
    if not np.isfinite(ecef).all():
        raise ValueError(f"Nonfinite position for {record['OBJECT_NAME']}")
    return geodetic(ecef)


def write_orbit_paths(records, epoch, folder):
    """Real SGP4 forecasts for one revolution, in TEME metres for orbit display."""
    jd, fraction = jday(epoch.year, epoch.month, epoch.day, epoch.hour, epoch.minute,
                        epoch.second + epoch.microsecond / 1e6)
    partial = []
    with (folder / 'orbit-paths.json').open('w', encoding='utf-8', newline='\n') as out:
        out.write('[')
        for i, row in enumerate(records):
            sat = Satrec()
            omm.initialize(sat, row)
            offsets = np.linspace(0, 86400 / float(row['MEAN_MOTION']), 65)
            errors, positions, _ = sat.sgp4_array(np.full(65, jd), fraction + offsets / 86400)
            bad = np.flatnonzero((errors != 0) | ~np.isfinite(positions).all(axis=1))
            count = int(bad[0]) if len(bad) else 65
            if count < 65:
                partial.append(row['OBJECT_NAME'])
            if i:
                out.write(',')
            json.dump(np.rint(positions[:count] * 1000).astype(np.int64).ravel().tolist(), out, separators=(',', ':'))
        out.write(']')
    return dict(orbitPathFrame='TEME metres; displayed at the current GMST Earth rotation',
                orbitSamples=65, partialOrbitPaths=partial)


def generate(root, catalogue, epoch, duration=600, step=10, limit=None):
    records = json.loads(catalogue.read_text(encoding='utf-8'))
    records.sort(key=lambda row: int(row['NORAD_CAT_ID']))
    if not records or len({int(row['NORAD_CAT_ID']) for row in records}) != len(records):
        raise ValueError('Catalogue must contain unique NORAD identifiers')
    provenance_path = catalogue.with_suffix('.metadata.json')
    provenance = json.loads(provenance_path.read_text(encoding='utf-8')) if provenance_path.exists() else {}
    digest = hashlib.sha256(catalogue.read_bytes()).hexdigest()
    if provenance and provenance['sha256'] != digest:
        raise ValueError('Catalogue does not match its provenance SHA256')
    total = len(records)
    if limit:
        records = records[:limit]
    name = 'JemulaX_Starlink_Real' + (f'_{len(records)}' if limit else '')
    trace_dir = root / 'my-simulations/scenarios/traces' / name
    trace_dir.mkdir(parents=True, exist_ok=True)
    tree = ET.parse(root / 'my-simulations/scenarios/examples/JemulaX_Bern_Satellite_Pass.xml')
    scene = tree.getroot()
    old = scene.findall('JE802Station')
    ground_template, satellite_template = deepcopy(old[0]), deepcopy(old[1])
    for node in old:
        scene.remove(node)
    control = scene.find('JE802Control')
    control.set('startDateTime', epoch.isoformat().replace('+00:00', 'Z'))
    control.set('showGui', 'false')
    control.set('EmulationDuration_ms', str(round(duration * 1000)))
    stats = control.find('JE802StatEval')
    stats.set('Path2Results', 'results/' + name)
    stats.set('EvaluationInterval_ms', str(round(duration * 1000)))
    animation = control.find('JE802Animation')
    animation.attrib.update(generateGoogleEarth='true', exportTrajectory='true', satelliteDisplay='points',
                            showHeatmaps='false', showBuildings='false', trajectoryInterval_ms=str(step * 1000),
                            title=f'Starlink - {len(records):,} real catalogue satellites - no radio',
                            catalogueMetadata=(trace_dir / 'manifest.json').relative_to(root).as_posix())
    scene.find('JEWirelessChannels').attrib.update(radioEnabled='false', recordSpectrum='false')
    offsets = np.arange(0, duration, step, dtype=float)
    offsets = np.append(offsets, duration)

    def add(node, address):
        for traffic in node.findall('JE802TrafficGen'):
            node.remove(traffic)
        node.find('.//MIB802.11-1999').attrib.update(dot11MACAddress=str(address), dot11BroadcastAddress='65535')
        node.find('.//JE802Mlme').set('ComputingInterval_ms', str(round(duration * 1000) + 1))
        antenna = node.find('.//JEAntenna')
        antenna.attrib.pop('traceFile', None)
        scene.insert(list(scene).index(scene.find('JEWirelessChannels')), node)

    for index, record in enumerate(records, 1):
        samples = propagate(record, epoch, offsets)
        path = trace_dir / f"NORAD_{record['NORAD_CAT_ID']}.txt"
        with path.open('w', encoding='utf-8', newline='\n') as out:
            out.write('# time_s latitude_deg longitude_deg altitude_m\n# CelesTrak GP / SGP4, WGS84 geodetic\n')
            for t, sample in zip(offsets, samples):
                out.write(f'{t:.6f} {sample[0]:.9f} {sample[1]:.9f} {sample[2]:.3f}\n')
        node = deepcopy(satellite_template)
        node.set('earthName', f"{record['OBJECT_NAME']} (NORAD {record['NORAD_CAT_ID']})")
        node.find('JE802Mobility').attrib.update(isMobile='true', interpolationInterval_ms=str(step * 1000),
                                                traceFile=path.relative_to(root).as_posix())
        add(node, index)
        if index % 1000 == 0:
            print(f'Propagated {index}/{len(records)}', flush=True)
    base_lat, base_lon = float(animation.get('baseLatitude')), float(animation.get('baseLongitude'))
    for i, site in enumerate(GROUND_STATIONS, len(records) + 1):
        node = deepcopy(ground_template)
        node.set('earthName', 'Ground Station ' + site['name'])
        node.find('JE802Mobility').attrib.update(isMobile='false',
            xLocation=str(np.radians(site['longitude'] - base_lon) * EARTH_RADIUS_M * np.cos(np.radians(base_lat))),
            yLocation=str(np.radians(site['latitude'] - base_lat) * EARTH_RADIUS_M), zLocation=str(site['altitude_m']))
        add(node, i)
    report = dict(source=SOURCE, snapshot=catalogue.name,
        retrievedUtc=provenance.get('retrievedUtc'),
        sha256=hashlib.sha256(catalogue.read_bytes()).hexdigest(), catalogueCount=total,
        simulatedSatellites=len(records), skipped=0, groundStations=len(GROUND_STATIONS),
        epoch=epoch.isoformat(), durationSeconds=duration, sampleSeconds=step,
        elementEpochMinimum=min(r['EPOCH'] for r in records), elementEpochMaximum=max(r['EPOCH'] for r in records),
        propagation='SGP4/WGS72; TEME to Earth-fixed using GMST/UTC; WGS84 geodetic coordinates',
        limitations=['No Earth orientation/polar motion correction; UTC used for UT1.',
                     'Public GP predictions, not operator ephemerides; no maneuvers predicted.',
                     'Viewer interpolates Cartesian positions between samples.',
                     'Radio disabled: no MAC traffic, path loss, interference, or network coverage model.'])
    report.update(write_orbit_paths(records, epoch, trace_dir))
    (trace_dir / 'manifest.json').write_bytes((json.dumps(report, indent=2) + '\n').encode('utf-8'))
    output = root / 'my-simulations/scenarios/examples' / (name + '.xml')
    ET.indent(tree, space='  ')
    output.write_bytes(('<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!DOCTYPE JE802 SYSTEM "../Jemula802XmlScenarioFileConstraints.dtd">\n'
        '<!-- Generated from the pinned real GP catalogue by tools/generate_starlink.py. -->\n'
        + ET.tostring(scene, encoding='unicode') + '\n').encode('utf-8'))
    print(json.dumps(report, indent=2), flush=True)
    print(output, flush=True)
    return output, report


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument('--catalogue', type=Path)
    parser.add_argument('--epoch', default='2026-12-16T12:00:00Z')
    parser.add_argument('--duration', type=float, default=600)
    parser.add_argument('--step', type=float, default=10)
    parser.add_argument('--orbits-only', action='store_true', help='Add orbit paths to an existing generated scene')
    parser.add_argument('--limit', type=int, help='Optional small benchmark; defaults to the complete catalogue')
    args = parser.parse_args()
    if args.duration <= 0 or args.step <= 0 or args.step > args.duration or args.limit is not None and args.limit <= 0:
        parser.error('duration, step and limit must be positive, with step <= duration')
    epoch = datetime.fromisoformat(args.epoch.replace('Z', '+00:00'))
    if epoch.tzinfo is None:
        parser.error('epoch requires a timezone')
    catalogue = args.catalogue or args.root / 'my-simulations/scenarios/catalogues/starlink-2026-12-16.json'
    if args.orbits_only:
        folder = args.root / 'my-simulations/scenarios/traces/JemulaX_Starlink_Real'
        report = json.loads((folder / 'manifest.json').read_text(encoding='utf-8'))
        if report['sha256'] != hashlib.sha256(catalogue.read_bytes()).hexdigest() or report['epoch'] != epoch.isoformat():
            parser.error('Existing scene catalogue/epoch does not match')
        rows = sorted(json.loads(catalogue.read_text(encoding='utf-8')), key=lambda row: int(row['NORAD_CAT_ID']))
        report.update(write_orbit_paths(rows, epoch, folder))
        (folder / 'manifest.json').write_bytes((json.dumps(report, indent=2) + '\n').encode('utf-8'))
        print('Orbit paths generated:', len(rows), 'partial forecasts:', report['partialOrbitPaths'])
    else:
        generate(args.root, catalogue, epoch.astimezone(timezone.utc), args.duration, args.step, args.limit)
