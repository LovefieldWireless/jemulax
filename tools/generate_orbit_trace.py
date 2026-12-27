#!/usr/bin/env python3
"""Generate a circular two-body orbit as a JemulaX geographic mobility trace.

Earth-fixed spherical coordinates, with Earth rotation. No third-party packages.
The spherical radius matches simulator/engine/src/util/Vector3d.java.
"""
import argparse
import json
import math
from pathlib import Path

EARTH_RADIUS_M = 6367444.25
MU_M3_S2 = 3.986004418e14
EARTH_ROTATION_RAD_S = 7.2921150e-5

def orbit(latitude=46.8867944, longitude=7.4781694, altitude=550000,
          inclination=86, step=60, plane_offset=0, phase=0, fine_window=None, fine_step=1, sample_count=None):
    """Return samples and elements. Initial unshifted motion is northbound.

    The inertial axes coincide with Earth-fixed axes at epoch. Plane offset and
    orbital phase are in degrees and permit future multi-plane constellations.
    """
    values=(latitude,longitude,altitude,inclination,step,plane_offset,phase)
    if not all(math.isfinite(x) for x in values):
        raise ValueError('All orbit parameters must be finite')
    if not -89.999999 < latitude < 89.999999 or not -180 <= longitude <= 180:
        raise ValueError('Start latitude/longitude out of range (poles excluded)')
    if not 0 < inclination < 180 or abs(latitude) > min(inclination,180-inclination):
        raise ValueError('Inclination cannot reach the requested start latitude')
    if altitude <= 0 or step <= 0:
        raise ValueError('Altitude and sample interval must be positive')
    if fine_window is not None:
        if not math.isfinite(fine_window) or not 0<fine_window<180 or not math.isfinite(fine_step) or not 0<fine_step<=step:
            raise ValueError('Fine window must be between 0 and 180 degrees; fine interval must be positive and no larger than the coarse interval')
    radius=EARTH_RADIUS_M+altitude
    n=math.sqrt(MU_M3_S2/radius**3)
    period=2*math.pi/n
    duration_ms=round(period*1000)
    if math.ceil(period/step)+1 > 10000:
        raise ValueError('Too many samples; increase --sample-seconds')
    lat,lon=map(math.radians,(latitude,longitude))
    radial=(math.cos(lat)*math.cos(lon),math.cos(lat)*math.sin(lon),math.sin(lat))
    north=(-math.sin(lat)*math.cos(lon),-math.sin(lat)*math.sin(lon),math.cos(lat))
    east=(-math.sin(lon),math.cos(lon),0)
    eastward=math.cos(math.radians(inclination))/math.cos(lat)
    northward=math.sqrt(max(0,1-eastward**2))
    tangent=tuple(northward*north[i]+eastward*east[i] for i in range(3))
    def rotate_z(v,angle):
        c,s=math.cos(angle),math.sin(angle)
        return (c*v[0]-s*v[1],s*v[0]+c*v[1],v[2])
    radial=rotate_z(radial,math.radians(plane_offset))
    tangent=rotate_z(tangent,math.radians(plane_offset))
    normal=(radial[1]*tangent[2]-radial[2]*tangent[1],
            radial[2]*tangent[0]-radial[0]*tangent[2],
            radial[0]*tangent[1]-radial[1]*tangent[0])
    node=(-normal[1],normal[0],0)
    raan=math.degrees(math.atan2(node[1],node[0]))%360
    times=[i*step for i in range(math.ceil((duration_ms/1000)/step))]
    times.append(duration_ms/1000)
    if sample_count is not None:
        if not isinstance(sample_count,int) or not 2<=sample_count<=10000:
            raise ValueError('Sample count must be an integer between 2 and 10000')
        if fine_window is not None:
            raise ValueError('Sample count cannot be combined with adaptive sampling')
        step=(duration_ms/1000)/(sample_count-1)
        times=[i*step for i in range(sample_count-1)]+[duration_ms/1000]
    fine_intervals=[]
    def fixed_at(t):
        angle=n*t+math.radians(phase)
        inertial=tuple(radial[i]*math.cos(angle)+tangent[i]*math.sin(angle) for i in range(3))
        return rotate_z(inertial,-EARTH_ROTATION_RAD_S*t)
    if fine_window is not None:
        if math.ceil(period/fine_step)>1000000:
            raise ValueError('Too many adaptive checks; increase --fine-sample-seconds')
        target=(math.cos(lat)*math.cos(lon),math.cos(lat)*math.sin(lon),math.sin(lat))
        threshold=math.cos(math.radians(fine_window))
        dense=[]
        for i in range(math.ceil((duration_ms/1000)/fine_step)):
            t=i*fine_step
            fixed=fixed_at(t)
            if sum(a*b for a,b in zip(fixed,target))>=threshold:
                dense.append(t)
                if not fine_intervals or t-fine_intervals[-1][1]>fine_step*1.001:
                    fine_intervals.append([t,t])
                else: fine_intervals[-1][1]=t
        times=sorted(set(times+dense))
        if len(times)>10000: raise ValueError('Too many adaptive samples; increase the fine interval')
    samples=[]
    for t in times:
        angle=n*t+math.radians(phase)
        inertial=tuple(radial[i]*math.cos(angle)+tangent[i]*math.sin(angle) for i in range(3))
        fixed=rotate_z(inertial,-EARTH_ROTATION_RAD_S*t)
        samples.append((t,math.degrees(math.atan2(fixed[2],math.hypot(fixed[0],fixed[1]))),
                        math.degrees(math.atan2(fixed[1],fixed[0])),altitude))
    return samples, dict(model='circular two-body, rotating spherical Earth',
        earth_radius_m=EARTH_RADIUS_M, mu_m3_s2=MU_M3_S2,
        earth_rotation_rad_s=EARTH_ROTATION_RAD_S, altitude_m=altitude,
        semi_major_axis_m=radius,eccentricity=0,inclination_deg=inclination,
        raan_epoch_relative_deg=raan,plane_offset_deg=plane_offset,phase_deg=phase,
        inertial_frame='Earth-fixed axes frozen at epoch; RAAN is epoch-relative, not J2000',
        period_s=period,duration_ms=duration_ms,speed_m_s=math.sqrt(MU_M3_S2/radius),
        sample_interval_s=step,samples=len(samples),
        fine_sampling=None if fine_window is None else dict(interval_s=fine_step,
            angular_radius_deg=fine_window,latitude_deg=latitude,longitude_deg=longitude,
            intervals_s=fine_intervals),
        limitations='No J2, drag, maneuvers, terrain, or TLE/SGP4 fitting')

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--output',type=Path,required=True)
    p.add_argument('--metadata',type=Path)
    p.add_argument('--sample-count',type=int,help='Exact number of evenly spaced positions, including both endpoints')
    p.add_argument('--latitude',type=float,default=46.8867944)
    p.add_argument('--longitude',type=float,default=7.4781694)
    p.add_argument('--altitude-m',type=float,default=550000)
    p.add_argument('--inclination-deg',type=float,default=86)
    p.add_argument('--sample-seconds',type=float,default=60)
    p.add_argument('--plane-offset-deg',type=float,default=0)
    p.add_argument('--phase-deg',type=float,default=0)
    p.add_argument('--fine-window-deg',type=float,help='Earth-centred angular radius around the reference station for dense sampling')
    p.add_argument('--fine-sample-seconds',type=float,default=1)
    args=p.parse_args()
    try:
        samples,metadata=orbit(args.latitude,args.longitude,args.altitude_m,args.inclination_deg,
                               args.sample_seconds,args.plane_offset_deg,args.phase_deg,args.fine_window_deg,args.fine_sample_seconds,args.sample_count)
    except ValueError as e:
        p.error(str(e))
    lines=['# time_s latitude_deg longitude_deg altitude_m',
           '# Circular two-body orbit; Earth-fixed positions include Earth rotation.',
           '# Inertial axes coincide with Earth-fixed axes at epoch.',
           '# Generated by tools/generate_orbit_trace.py; not a measured satellite ephemeris.',
           '# period_s={period_s:.9f} inclination_deg={inclination_deg:g} altitude_m={altitude_m:g}'.format(**metadata),
           '# No J2/drag; see companion JSON for constants and orbital parameters.']
    lines += ['{:.9f} {:.10f} {:.10f} {:.3f}'.format(*sample) for sample in samples]
    args.output.parent.mkdir(parents=True,exist_ok=True)
    # Bytes keep LF line endings on Windows too.
    args.output.write_bytes(('\n'.join(lines)+'\n').encode('utf-8'))
    if args.metadata:
        args.metadata.write_bytes((json.dumps(metadata,indent=2)+'\n').encode('utf-8'))
    print(json.dumps(metadata,indent=2))

if __name__=='__main__':
    main()
