// Right-handed Cartesian coordinates in metres. The scene stays Earth-fixed.
// Moving the camera and sky into this frame keeps local geometry accurate.
const PI = Math.PI, TAU = 2*PI, DEG = PI/180, SPIN = 7.2921150e-5;
const A = 6378137, B = 6356752.314245, E2 = 1 - B*B/(A*A);
const X = [1,0,0], Y = [0,1,0], Z = [0,0,1], ZERO = [0,0,0], IDENTITY = [X,Y,Z];
const dot = (a,b) => a[0]*b[0]+a[1]*b[1]+a[2]*b[2];
const cross = (a,b) => [a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]];
const sub = (a,b) => [a[0]-b[0],a[1]-b[1],a[2]-b[2]];
const mul = (a,s) => [a[0]*s,a[1]*s,a[2]*s];
const add = (a,b,s=1) => [a[0]+b[0]*s,a[1]+b[1]*s,a[2]+b[2]*s];
const lengthOf = a => Math.sqrt(dot(a,a));
const unit = a => mul(a,1/(lengthOf(a)||1));
const clamp = (x,min,max) => Math.min(max,Math.max(min,x));
const rotateZ = ([x,y,z],t) => [x*Math.cos(t)-y*Math.sin(t),x*Math.sin(t)+y*Math.cos(t),z];
const rotateX = ([x,y,z],t) => [x,y*Math.cos(t)-z*Math.sin(t),y*Math.sin(t)+z*Math.cos(t)];
const apply = (basis,v) => add(add(mul(basis[0],v[0]),basis[1],v[1]),basis[2],v[2]);
const rotationZ = angle => IDENTITY.map(v=>rotateZ(v,angle));

// Instant.toString() includes up to nine decimal digits. Date.parse alone
// would merge distinct mobility samples inside the same millisecond.
function utcMillis(instant) {
  const fraction=instant.match(/\.(\d+)Z$/);
  return fraction ? Date.parse(instant.slice(0,fraction.index)+'Z')+Number('0.'+fraction[1])*1000 : Date.parse(instant);
}

function ecef(longitude,latitude,height=0) {
  const lon=longitude*DEG, lat=latitude*DEG, sin=Math.sin(lat);
  const n=A/Math.sqrt(1-E2*sin*sin), r=(n+height)*Math.cos(lat);
  return [r*Math.cos(lon), r*Math.sin(lon), (n*(1-E2)+height)*sin];
}

function enu(p) {
  const up=unit([p[0],p[1],p[2]/(1-E2)]);
  const east=Math.hypot(p[0],p[1])<1e-6 ? Y : unit(cross(Z,up));
  return [east,cross(up,east),up];
}

// Web Mercator coordinates at a point on WGS84, computed in double precision.
// Use this same reference for the ground ray and each raster's texture origin.
function mapFrame(center) {
  const axes=enu(center), up=axes[2];
  const sin=up[2], cos=Math.hypot(up[0],up[1]);
  const prime=A/Math.sqrt(1-E2*sin*sin);
  const point=[prime*up[0],prime*up[1],prime*(1-E2)*sin];
  const x=A*Math.atan2(up[1],up[0]), y=A*Math.asinh(sin/cos);
  return {axes,point,prime,sin,cos,x,y};
}

// Convert a map drag in screen pixels into a displacement on the local
// tangent plane. The vertical scale accounts for foreshortening at the
// centre, with a limit to avoid large jumps near the horizon.
function panGround(point,dx,dy,metresPerPixel,azimuth,elevation) {
  const across=-dx*metresPerPixel,along=dy*metresPerPixel/Math.max(.2,Math.sin(elevation));
  const c=Math.cos(azimuth),s=Math.sin(azimuth);
  const [east,north]=enu(point);
  const offset=add(add(point,east,across*c+along*s),north,along*c-across*s);
  // Project back to the ellipsoid after each step, including at the date line.
  return mapFrame(offset).point;
}

// Nearest positive intersection with WGS84. Scale Z to turn it into a sphere.
function earthHit(p,ray) {
  const z=A*A/(B*B)-1;
  const a=dot(ray,ray)+z*ray[2]*ray[2], b=dot(p,ray)+z*p[2]*ray[2];
  const c=dot(p,p)+z*p[2]*p[2]-A*A;
  const d=b*b-a*c;
  return d>=0 && b<0 ? (-b-Math.sqrt(d))/a : Infinity;
}

// Low-precision solar coordinates and sidereal time, UTC approximating UT1.
// https://aa.usno.navy.mil/faq/sun_approx and /faq/GAST
function skyAt(utc) {
  const days=(utc-Date.UTC(2000,0,1,12))/86400000;
  const anomaly=(357.529+.98560028*days)*DEG;
  const lon=(280.459+.98564736*days+1.915*Math.sin(anomaly)+.020*Math.sin(2*anomaly))*DEG;
  const tilt=(23.439-.00000036*days)*DEG;
  const gmst=((280.46061837+360.98564736629*days+.000387933*(days/36525)**2)%360)*DEG;
  const sun=rotateZ(rotateX([Math.cos(lon),Math.sin(lon),0],tilt),-gmst);
  return {sun,tilt,gmst};
}

function sampleIndex(times,t) {
  let lo=0,hi=times.length-1;
  while(lo<hi) {
    const mid=(lo+hi+1)>>1;
    if(times[mid]<=t) lo=mid;
    else hi=mid-1;
  }
  return lo;
}

function positionAt(track,t,i=sampleIndex(track.times,t)) {
  const {times,xyz}=track, j=i*3;
  const a=[xyz[j],xyz[j+1],xyz[j+2]];
  if(track.step) return track.inertial ? rotateZ(a,SPIN*(times[i]-t)) : a;
  if(i===times.length-1) return a;
  const fraction=clamp((t-times[i])/(times[i+1]-times[i]),0,1);
  for(let k=0;k<3;k++) a[k]+=(xyz[j+3+k]-a[k])*fraction;
  return a;
}

// An orbital period closes in inertial space. On the rotating globe the
// endpoints may be thousands of kilometres apart. Allow for rounded samples.
function completeOrbit(track,start,end) {
  const {times,orbit}=track;
  if(!track.satellite || !track.inertial || track.step || !orbit || times.length<4 ||
     Math.abs(times[0]-start)>.001 || Math.abs(times.at(-1)-end)>.001) return false;
  const first=orbit.slice(0,3);
  return lengthOf(sub(first,orbit.slice(-3)))<10 &&
    dot(first,rotateZ(positionAt(track,(start+end)/2),SPIN*(start+end)/2))<0;
}

// Keep the slider in recorded time. Only a complete orbit can advance the
// scene clock beyond the recording, including reverse and multi-period steps.
function advancePlayback(state,seconds,start,end,continuous) {
  state.t+=seconds;
  if(state.t>=start && state.t<end) return;
  if(!state.loop) {
    state.t=clamp(state.t,start,end);
    state.playing=false;
    return;
  }
  const laps=Math.floor((state.t-start)/(end-start));
  state.t-=laps*(end-start);
  if(continuous) state.lap+=laps;
}

function frameAt(track,t) {
  const p=track.position, axes=enu(p);
  if(track.times.length===1) return axes;
  // Use neighbouring samples for stepped tracks, even between held positions.
  const i=Math.min(sampleIndex(track.times,t),track.times.length-2);
  const t0=track.step ? track.times[i] : Math.max(track.times[0],t-.25);
  const t1=track.step ? track.times[i+1] : Math.min(track.times.at(-1),t+.25);
  const velocity=sub(positionAt(track,t1),positionAt(track,t0));
  if(track.satellite) {
    const up=unit(p), inertial=add(velocity,cross(Z,p),SPIN*(t1-t0));
    const right=unit(cross(inertial,up));
    if(lengthOf(right)>.99) return [right,cross(up,right),up];
  } else if(track.kind==='mobile') {
    const east=dot(velocity,axes[0]), north=dot(velocity,axes[1]);
    if(Math.hypot(east,north)>1e-5) track.walking=Math.atan2(north,east);
    return rotationZ(track.walking||0).map(v=>apply(axes,v));
  }
  return axes;
}

// Estimate steering only in the orbit preview. Use the example constellation's
// 60-degree limit and the positions of stations on the rotating Earth.
function previewTarget(position,stations) {
  const down=mul(unit(position),-1);
  let best=Math.cos(60*DEG), target=null;
  for(const station of stations) {
    const line=sub(station.position,position);
    if(dot(line,station.position)>=0) continue;
    const cosine=dot(unit(line),down);
    if(cosine>best) {best=cosine;target=station.position;}
  }
  return target;
}

// Evaluate recorded windows at absolute scene time, so seeking, reverse playback
// and orbit previews cannot invent transmissions or replay them in a later orbit.
function beamVisible(track,mode,t) {
  if(mode==='off') return false;
  if(mode==='always') return true;
  const windows=track.activity||[], ms=t*1000;
  let lo=0, hi=windows.length;
  while(lo<hi) {
    const mid=(lo+hi)>>>1;
    if(windows[mid][0]<=ms) lo=mid+1;
    else hi=mid;
  }
  return lo>0 && ms<windows[lo-1][1];
}

// The antenna schedule uses simulation milliseconds, independent of the
// evaluation window. A target command overrides the local ENU direction.
function beamAt(track,t,previewStations) {
  const {data,commands,position}=track;
  const ms=1000*(track.step ? track.times[sampleIndex(track.times,t)] : t);
  const command=!previewStations && commands.length && commands[0][0]<=ms ? commands[sampleIndex(track.commandTimes,ms)] : null;
  const gain=Number(command ? command[5] : data.gain_dBi);
  const half=data.antennaPattern==='gaussian' ? Math.sqrt(4*Math.log(2)/10**(gain/10)) : Number(data.beamHalfAngle_deg)*DEG;
  if(!(half>0 && half<PI/2)) return null;
  if(previewStations && track.satellite && commands.length) {
    const target=previewTarget(position,previewStations);
    return {axis:target ? unit(sub(target,position)) : mul(enu(position)[2],-1),target,half,gain};
  }
  const dir=command ? command.slice(2,5) : [data.directionX,data.directionY,data.directionZ].map(Number);
  const target=command?.[1]==='target' ? ecef(...dir) : null;
  const axis=unit(target ? sub(target,position) : apply(enu(position),dir));
  return lengthOf(axis)>.99 ? {axis,target,half,gain} : null;
}

function coneRim(origin,beam,segments,ground) {
  const {axis,half}=beam;
  const u=unit(cross(axis,Math.abs(axis[2])<.9 ? Z : X)), v=cross(axis,u);
  const ring=[];
  if(!ground && !Number.isFinite(earthHit(origin,axis))) return null;
  for(let i=0;i<segments;i++) {
    const angle=TAU*i/segments, side=add(mul(u,Math.cos(angle)),v,Math.sin(angle));
    let ray=add(axis,side,Math.tan(half));
    let distance=ground ? 600000 : earthHit(origin,ray);
    if(!Number.isFinite(distance)) {
      // Clip rays that overshoot the horizon towards the beam axis.
      let lo=0,hi=Math.tan(half);
      for(let n=0;n<20;n++) {
        const mid=(lo+hi)/2;
        if(Number.isFinite(earthHit(origin,add(axis,side,mid)))) lo=mid;
        else hi=mid;
      }
      ray=add(axis,side,lo);
      distance=earthHit(origin,ray);
    }
    ring.push(mul(ray,distance));
  }
  return ring;
}

// Great-circle interpolation avoids flying through Earth between distant devices.
// Choose a stable perpendicular for opposite vectors where the shortest arc is ambiguous.
function arcVector(a,b,t) {
  const cosine=clamp(dot(a,b),-1,1), angle=Math.acos(cosine);
  if(angle<1e-6) return unit(add(mul(a,1-t),b,t));
  let side=sub(b,mul(a,cosine));
  if(lengthOf(side)<1e-6) side=cross(a,Math.abs(a[2])<.9?Z:X);
  return add(mul(a,Math.cos(angle*t)),unit(side),Math.sin(angle*t));
}

function flightCamera(from,to,progress,inspect=false,northUp=false) {
  if(progress<=0) return from;
  if(progress>=1) return to;
  const t=progress*progress*(3-2*progress);
  const lift=Math.sin(PI*t)**2*Math.min(lengthOf(sub(from.eye,to.eye))*.2,A*.65);
  function position(a,b,extra=0) {
    const direction=arcVector(unit(a),unit(b),t);
    return mul(direction,lengthOf(a)*(1-t)+lengthOf(b)*t+extra);
  }
  const center=position(from.center,to.center);
  let eye;
  if(inspect) {
    // Carry the camera offset in the local tangent frame. Independent eye/target
    // arcs (and flight lift) would pitch a close-up downwards during travel.
    function offset(pose) {
      const up=unit(pose.center), east=enu(pose.center)[0], north=cross(up,east);
      const delta=sub(pose.eye,pose.center), range=lengthOf(delta);
      return {az:Math.atan2(dot(delta,east),dot(delta,north)),
        el:Math.asin(clamp(dot(delta,up)/range,-1,1)),range};
    }
    const a=offset(from), b=offset(to);
    const az=a.az+Math.atan2(Math.sin(b.az-a.az),Math.cos(b.az-a.az))*t;
    const el=a.el+(b.el-a.el)*t, range=a.range*(1-t)+b.range*t;
    const up=unit(center), east=enu(center)[0], north=cross(up,east);
    const delta=add(add(mul(east,Math.sin(az)*Math.cos(el)),north,Math.cos(az)*Math.cos(el)),up,Math.sin(el));
    eye=add(center,delta,range);
  } else eye=position(from.eye,to.eye,lift);
  const direction=unit(eye);
  const surface=1/Math.sqrt((direction[0]**2+direction[1]**2)/(A*A)+direction[2]**2/(B*B));
  if(lengthOf(eye)<surface+2) eye=mul(direction,surface+2);
  const forward=unit(sub(center,eye));
  const up=inspect ? unit(center) : northUp ? enu(center)[1] : arcVector(from.basis[1],to.basis[1],t);
  let right=cross(forward,up);
  if(lengthOf(right)<1e-6) {
    const axis=arcVector(from.basis[0],to.basis[0],t);
    right=sub(axis,mul(forward,dot(axis,forward)));
  }
  right=unit(right);
  return {...to,eye,center,basis:[right,cross(right,forward),forward]};
}
