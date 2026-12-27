#!/usr/bin/env python3
"""Generate target-tracking/nadir antenna commands from a geographic mobility trace.

Checks line of sight and the steering angle from nadir on a spherical Earth.
Matches JemulaX's geographic interpolation. No third-party packages.
"""
import argparse
import bisect
import math
from pathlib import Path

EARTH_RADIUS_M=6367444.25
def dot(a,b): return sum(x*y for x,y in zip(a,b))
def length(v): return math.sqrt(dot(v,v))
def unit(v):
    size=length(v)
    return tuple(x/size for x in v)
def surface(lat,lon):
    lat,lon=map(math.radians,(lat,lon))
    return (math.cos(lat)*math.cos(lon),math.cos(lat)*math.sin(lon),math.sin(lat))

def read_mobility(path):
    rows=[]
    for line in Path(path).read_text(encoding='utf-8').splitlines():
        data=line.split('#',1)[0].strip()
        if not data: continue
        row=tuple(map(float,data.split()))
        if len(row)!=4 or not all(math.isfinite(x) for x in row): raise ValueError('Expected finite time_s latitude longitude altitude')
        if rows and row[0]<=rows[-1][0]: raise ValueError('Mobility times must increase')
        if abs(row[1])>90 or abs(row[2])>180 or row[3]<=-EARTH_RADIUS_M: raise ValueError('Mobility coordinate out of range')
        rows.append(row)
    if len(rows)<2: raise ValueError('At least two mobility samples are needed')
    return rows

def position(rows,time,times=None):
    index=max(0,min(len(rows)-2,bisect.bisect_right(times if times is not None else [r[0] for r in rows],time)-1))
    a,b=rows[index:index+2]
    fraction=max(0,min(1,(time-a[0])/(b[0]-a[0])))
    left,right=surface(a[1],a[2]),surface(b[1],b[2])
    angle=math.acos(max(-1,min(1,dot(left,right))))
    direction=left if angle<1e-8 else unit(tuple((math.sin((1-fraction)*angle)*left[i]+math.sin(fraction*angle)*right[i])/math.sin(angle) for i in range(3)))
    radius=EARTH_RADIUS_M+a[3]+(b[3]-a[3])*fraction
    return tuple(x*radius for x in direction)

def tracking_allowed(origin,target,max_steering):
    line=tuple(target[i]-origin[i] for i in range(3))
    if length(line)<1e-9: return False
    # A target on the surface must see the satellite above its tangent plane.
    visible=dot(tuple(origin[i]-target[i] for i in range(3)),unit(target))>0
    off_nadir=math.degrees(math.acos(max(-1,min(1,dot(unit(line),tuple(-x for x in unit(origin)))))))
    return visible and off_nadir<=max_steering

def commands(rows,lat=46.8867944,lon=7.4781694,alt=0,max_steering=30,gain=20,interval=1):
    return commands_multi(rows,[dict(latitude=lat,longitude=lon,altitude_m=alt)],max_steering,gain,interval)

def commands_multi(rows,targets,max_steering=60,gain=20,interval=1):
    """Aim one beam at the eligible station closest to nadir; otherwise nadir.

    Re-evaluate each second, retaining target-to-target handoffs in the trace.
    Ties use station order. All stations must have line of sight.
    """
    if not all(math.isfinite(x) for x in (max_steering,gain,interval)):
        raise ValueError('Parameters must be finite')
    if not 0<=max_steering<90 or interval<=0 or not -300<=gain<=300:
        raise ValueError('Invalid steering limit, gain or interval')
    prepared=[]
    for target in targets:
        lat,lon,alt=target['latitude'],target['longitude'],target.get('altitude_m',0)
        if not all(math.isfinite(x) for x in (lat,lon,alt)) or not -90<=lat<=90 or not -180<=lon<=180 or alt<=-EARTH_RADIUS_M:
            raise ValueError('Target coordinates out of range')
        radial=surface(lat,lon)
        prepared.append((lat,lon,alt,radial,tuple(x*(EARTH_RADIUS_M+alt) for x in radial)))
    if not prepared: raise ValueError('At least one ground target is required')
    start,end=rows[0][0],rows[-1][0]
    count=math.ceil((end-start)/interval)
    if count>1000000: raise ValueError('Too many checks; increase sample interval')
    times=[row[0] for row in rows]
    threshold=math.cos(math.radians(max_steering))
    result=[];previous=object()
    for i in range(count+1):
        time=min(end,start+i*interval)
        origin=position(rows,time,times)
        down=tuple(-x for x in unit(origin))
        selected=None;best=-2
        for index,(lat,lon,alt,radial,target) in enumerate(prepared):
            line=tuple(target[k]-origin[k] for k in range(3))
            distance=length(line)
            if distance<1e-9 or -dot(line,radial)<=0: continue
            cosine=dot(line,down)/distance
            if cosine>=threshold and cosine>best:
                selected=index;best=cosine
        if selected!=previous or i==count:
            if selected is None: result.append((time,'enu',0,0,-1,gain))
            else:
                lat,lon,alt,_,_=prepared[selected]
                result.append((time,'target',lon,lat,alt,gain))
            previous=selected
    return result

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mobility',type=Path,required=True)
    parser.add_argument('--output',type=Path,required=True)
    parser.add_argument('--target-latitude',type=float,default=46.8867944)
    parser.add_argument('--target-longitude',type=float,default=7.4781694)
    parser.add_argument('--target-altitude-m',type=float,default=0)
    parser.add_argument('--max-steering-deg',type=float,default=30)
    parser.add_argument('--gain-dbi',type=float,default=20)
    parser.add_argument('--sample-seconds',type=float,default=1)
    args=parser.parse_args()
    try:
        result=commands(read_mobility(args.mobility),args.target_latitude,args.target_longitude,args.target_altitude_m,args.max_steering_deg,args.gain_dbi,args.sample_seconds)
    except ValueError as e: parser.error(str(e))
    lines=['# time_s mode x y z gain_dBi',
           '# enu: x=east y=north z=up (direction vector); target: x=longitude_deg y=latitude_deg z=altitude_m.',
           '# Commands are held until the next row. target direction follows the moving station continuously.',
           '# Generated from '+args.mobility.name,
           '# Track target only with line of sight and <= '+str(args.max_steering_deg)+' degrees off nadir; otherwise point down.',
           '# Transition times checked every '+str(args.sample_seconds)+' seconds. Gaussian beamwidth follows gain; legacy width is fixed.']
    lines+=['{:.9f} {} {:.10f} {:.10f} {:.3f} {:.3f}'.format(*row) for row in result]
    args.output.parent.mkdir(parents=True,exist_ok=True)
    args.output.write_bytes(('\n'.join(lines)+'\n').encode('utf-8'))
    for row in result: print(row)

if __name__=='__main__': main()
