#!/usr/bin/env python3
"""Generate the non-polar 64-plane JemulaX constellation and its real traces.

Two Walker Delta groups: 53:48/48/13 and 72:16/16/5. Each group spans
360 degrees in RAAN. All orbit dynamics use generate_orbit_trace.
"""
import argparse
from copy import deepcopy
import json
import math
from pathlib import Path
import xml.etree.ElementTree as ET
from generate_orbit_trace import orbit, EARTH_RADIUS_M
from generate_antenna_trace import commands_multi

NAME='JemulaX_Constellation_64'
COUNT=64
SHELLS=[dict(name='mid-latitude',count=48,inclination_deg=53,phasing=13,node_offset_deg=0,phase_offset_deg=0),
        dict(name='high-latitude',count=16,inclination_deg=72,phasing=5,node_offset_deg=3.75,phase_offset_deg=11.25)]
PLANE_OFFSET=.664512451

# Illustrative city-centre locations; Hawaii is represented by Honolulu.
GROUND_STATIONS=[
    dict(name='Bern',latitude=46.8867944,longitude=7.4781694,altitude_m=0,mac_address=1),
    dict(name='Madrid',latitude=40.4168,longitude=-3.7038,altitude_m=0,mac_address=66),
    dict(name='Oslo',latitude=59.9139,longitude=10.7522,altitude_m=0,mac_address=67),
    dict(name='Hawaii',latitude=21.3069,longitude=-157.8583,altitude_m=0,mac_address=68),
    dict(name='San Francisco',latitude=37.7749,longitude=-122.4194,altitude_m=0,mac_address=69),
    dict(name='New York',latitude=40.7128,longitude=-74.0060,altitude_m=0,mac_address=70),
    dict(name='Seattle',latitude=47.6062,longitude=-122.3321,altitude_m=0,mac_address=71),
    dict(name='Austin',latitude=30.2672,longitude=-97.7431,altitude_m=0,mac_address=72),
    dict(name='Mexico City',latitude=19.4326,longitude=-99.1332,altitude_m=0,mac_address=73),
    dict(name='Buenos Aires',latitude=-34.6037,longitude=-58.3816,altitude_m=0,mac_address=74),
    dict(name='Tokyo',latitude=35.6762,longitude=139.6503,altitude_m=0,mac_address=75),
    dict(name='Seoul',latitude=37.5665,longitude=126.9780,altitude_m=0,mac_address=76),
    dict(name='Sydney',latitude=-33.8688,longitude=151.2093,altitude_m=0,mac_address=77),
]


def specifications():
    specs=[]
    for shell in SHELLS:
        for i in range(shell['count']):
            specs.append(dict(name=f'Sat{len(specs)+1:02d}',plane=len(specs)+1,
                shell=shell['name'],shell_plane=i+1,inclination_deg=shell['inclination_deg'],
                plane_offset_deg=PLANE_OFFSET+shell['node_offset_deg']+i*360/shell['count'],
                phase_deg=-10+shell['phase_offset_deg']+i*shell['phasing']*360/shell['count']))
    return specs

def unit(sample):
    latitude,longitude=map(math.radians,sample[1:3])
    return (math.cos(latitude)*math.cos(longitude),math.cos(latitude)*math.sin(longitude),math.sin(latitude))

def visibility_report(traces,grid_size=1024,time_steps=32):
    """Equal-area Fibonacci grid, sampled in time; geometry only, not RF coverage."""
    grid=[]
    for i in range(grid_size):
        z=1-2*(i+.5)/grid_size
        angle=i*math.pi*(3-math.sqrt(5))
        grid.append((math.sqrt(1-z*z)*math.cos(angle),math.sqrt(1-z*z)*math.sin(angle),z))
    radius=EARTH_RADIUS_M+traces[0][0][3]
    elevations=[0,10,25]
    thresholds=[math.cos(math.acos(EARTH_RADIUS_M/radius*math.cos(math.radians(e)))-math.radians(e)) for e in elevations]
    band=math.sin(math.radians(max(shell['inclination_deg'] for shell in SHELLS)))
    per_elevation=[[] for _ in elevations]
    per_band=[[] for _ in elevations]
    for step in range(time_steps):
        index=round(step*(len(traces[0])-1)/time_steps)
        satellites=[unit(trace[index]) for trace in traces]
        totals=[0]*len(elevations);bands=[0]*len(elevations);band_total=0
        for point in grid:
            best=max(sum(a*b for a,b in zip(point,sat)) for sat in satellites)
            in_band=abs(point[2])<=band
            band_total+=in_band
            for k,threshold in enumerate(thresholds):
                if best>=threshold:
                    totals[k]+=1
                    bands[k]+=in_band
        for k in range(len(elevations)):
            per_elevation[k].append(totals[k]/grid_size)
            per_band[k].append(bands[k]/band_total)
    return dict(method=f'Equal-area Fibonacci grid; {time_steps} times over one orbit. Geometric elevation only; antenna beams and link budget excluded.',
        grid_points=grid_size,time_steps=time_steps,latitude_band_deg=[-72,72],
        by_minimum_elevation=[dict(elevation_deg=e,mean_global_fraction=sum(per_elevation[k])/time_steps,
            minimum_sampled_global_fraction=min(per_elevation[k]),mean_band_fraction=sum(per_band[k])/time_steps,
            minimum_sampled_band_fraction=min(per_band[k])) for k,e in enumerate(elevations)])

def generate(root,include_visibility=False):
    trace_dir=root/'my-simulations/scenarios/traces'/NAME
    trace_dir.mkdir(parents=True,exist_ok=True)
    source=root/'my-simulations/scenarios/examples/JemulaX_Bern_Satellite_Pass.xml'
    tree=ET.parse(source);scenario=tree.getroot()
    stations=scenario.findall('JE802Station');template=deepcopy(stations[1]);scenario.remove(stations[1])
    control=scenario.find('JE802Control')
    scenario.find('JEWirelessChannels').set('timeOfFlight','true')
    control.find('JE802StatEval').set('Path2Results','results/'+NAME)
    animation=control.find('JE802Animation')
    animation.set('title','JemulaX · 64 satellites · 48 at 53 degrees + 16 at 72 degrees')
    # Invert the engine's existing geographic-offset mapping exactly; these
    # offsets are coordinate inputs, not flat-Earth distances between cities.
    base_lat=float(animation.get('baseLatitude'));base_lon=float(animation.get('baseLongitude'))
    for site in GROUND_STATIONS[1:]:
        ground=deepcopy(stations[0]);ground.set('earthName','Ground Station '+site['name'])
        mobility=ground.find('JE802Mobility')
        mobility.set('xLocation',str(math.radians(site['longitude']-base_lon)*EARTH_RADIUS_M*math.cos(math.radians(base_lat))))
        mobility.set('yLocation',str(math.radians(site['latitude']-base_lat)*EARTH_RADIUS_M))
        mobility.set('zLocation',str(site['altitude_m']))
        ground.find('.//MIB802.11-1999').set('dot11MACAddress',str(site['mac_address']))
        scenario.insert(list(scenario).index(scenario.find('JEWirelessChannels')),ground)

    # Ten-second activity samples separate the twenty-second Bern packet cadence.
    animation.set('trajectoryInterval_ms','10000')
    control.set('showGui','true')
    all_traces=[];metadata=[]
    for index,spec in enumerate(specifications()):
        samples,elements=orbit(inclination=spec['inclination_deg'],plane_offset=spec['plane_offset_deg'],phase=spec['phase_deg'],sample_count=1000)
        all_traces.append(samples)
        prefix=trace_dir/spec['name']
        header='# time_s latitude_deg longitude_deg altitude_m\n# Circular two-body orbit; Earth rotation included. Generated by tools/generate_constellation.py\n'
        # Bytes keep LF line endings on Windows too.
        prefix.with_suffix('.txt').write_bytes((header+''.join('{:.9f} {:.10f} {:.10f} {:.3f}\n'.format(*p) for p in samples)).encode('utf-8'))
        antenna=commands_multi(samples,GROUND_STATIONS,max_steering=60)
        antenna_path=prefix.with_name(spec['name']+'_antenna.txt')
        antenna_path.write_bytes(('# time_s mode x y z gain_dBi\n# Track the station closest to nadir within 60 degrees and line of sight; otherwise nadir.\n'+''.join('{:.9f} {} {:.10f} {:.10f} {:.3f} {:.3f}\n'.format(*row) for row in antenna)).encode('utf-8'))
        station=deepcopy(template);station.set('earthName',spec['name'])
        station.find('JE802Mobility').set('traceFile',prefix.with_suffix('.txt').relative_to(root).as_posix())
        station.find('.//JEAntenna').set('traceFile',antenna_path.relative_to(root).as_posix())
        station.find('.//MIB802.11-1999').set('dot11MACAddress',str(index+2))
        # Fixed PHY mode; only recalculate radio settings once per orbit.
        station.find('.//JE802Mlme').set('ComputingInterval_ms',str(elements['duration_ms']))
        scenario.insert(list(scenario).index(scenario.find('JEWirelessChannels')),station)
        metadata.append(dict(**spec,mac_address=index+2,raan_epoch_relative_deg=elements['raan_epoch_relative_deg'],samples=len(samples)))
    beacon_phase=0
    for ground in scenario.findall('JE802Station'):
        if ground.get('earthModel')=='groundStation':
            ground.find('.//JE802Mlme').set('ComputingInterval_ms',str(elements['duration_ms']))
            ground.find('JE802SME').attrib.update(role='ap',beaconEnabled='true',
                beaconInterval_ms='1000',beaconSize_byte='1000',beaconCw='0',
                beaconStart_ms=str(beacon_phase))
            beacon_phase+=71
    # Add traffic after cloning the ground stations so only the intended sources transmit.
    # CBR generates its first packet one interval after start. Include 600 s.
    traffic=ET.Element('JE802TrafficGen',dict(AC='2',DA='2',EvalDelay='true',
        EvalThrp='true',EvalOffer='true',HistogramMax_ms='100',HistogramNumOfBins='100',
        isTcpTraffic='false',max_packet_size_byte='1000',mean_load_Mbps='0.0004',
        port='47768197',starttime_ms='0',stoptime_ms='600000.001',type='cbr'))
    scenario.find('JE802Station').insert(0,traffic)
    scenario.find('JE802Station').insert(0,ET.Comment(' 1000 bytes at 0.0004 Mbps: packets at 20, 40, ..., 600 s. Stop just after the final generation event. '))
    # Send DATA directly even when the satellite cannot complete an RTS handshake.
    scenario.find('JE802Station').find('.//MIB802.11-1999').set('dot11RTSThreshold','2346')
    madrid=next(station for station in scenario.findall('JE802Station')
        if station.get('earthName')=='Ground Station Madrid')
    madrid_traffic=deepcopy(traffic)
    madrid_traffic.set('port','47768198')
    madrid.insert(0,madrid_traffic)
    madrid.find('.//MIB802.11-1999').set('dot11RTSThreshold','2346')
    # Illustrative link settings shared with the paired Madrid timing examples.
    for endpoint in (madrid,next(station for station in scenario.findall('JE802Station')
            if station.get('earthName')=='Sat01')):
        endpoint.find('.//MIB802.11abgn').set('dot11CurrentTransmitPowerLevel_dBm','50')
    ET.indent(tree,space='  ')
    xml=ET.tostring(scenario,encoding='unicode')
    output=root/'my-simulations/scenarios/examples'/f'{NAME}.xml'
    output.write_bytes(('<?xml version="1.0" encoding="utf-8"?>\n<!DOCTYPE JE802 SYSTEM "../Jemula802XmlScenarioFileConstraints.dtd">\n<!-- Generated by tools/generate_constellation.py. 64 distinct planes; one satellite per plane. Bern and Madrid send to Sat01 every 20 s for 10 min. -->\n'+xml+'\n').encode('utf-8'))
    report=dict(name=NAME,satellites=COUNT,orbital_planes=COUNT,satellites_per_plane=1,
        altitude_m=550000,shells=[dict(**shell,walker_delta=f"{shell['inclination_deg']}:{shell['count']}/{shell['count']}/{shell['phasing']}") for shell in SHELLS],
        ground_stations=GROUND_STATIONS,antenna_target_policy='Eligible station closest to nadir; one beam per satellite; otherwise nadir',
        samples_per_satellite=1000,antenna_steering_limit_deg=60,period_s=elements['period_s'],duration_ms=elements['duration_ms'],
        epoch=control.get('startDateTime',animation.get('trajectoryEpoch')),model=elements['model'],limitations=elements['limitations'],
        description='Synthetic constellation for geometry visualization. No continuous-service, collision-avoidance or radio-link validation.',
        orbits=metadata)
    if include_visibility: report['visibility']=visibility_report(all_traces)
    (trace_dir/'constellation.json').write_bytes((json.dumps(report,indent=2)+'\n').encode('utf-8'))
    print(json.dumps({key:value for key,value in report.items() if key!='orbits'},indent=2))

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root',type=Path,default=Path(__file__).resolve().parents[1])
    parser.add_argument('--visibility-report',action='store_true',help='Optionally run sampled global geometric visibility analysis')
    args=parser.parse_args()
    generate(args.root,args.visibility_report)
