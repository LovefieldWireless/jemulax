// Deterministic checks of the exact source embedded by JE802EarthPlayer.
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const path=require('node:path');
// Node exits 0 when a promise never settles. Require the asynchronous checks to finish.
let finished=false;
process.on('exit',code=>{if(!finished && !code) {console.error('FAIL: the terrain and mesh checks did not finish');process.exitCode=1;}});
const dir=path.resolve(__dirname,'../../simulator/engine/webui');
const sandbox=vm.createContext({Blob, Response, DecompressionStream, TextDecoder, atob});
for(const file of ['geometry','models','terrain','tiles','buildings','swiss-buildings','swiss-layers'])
  vm.runInContext(fs.readFileSync(path.join(dir,'earth',file+'.js'),'utf8'),sandbox);
const {A,B,DEG,SPIN,ecef,skyAt,positionAt,beamAt,coneRim,earthHit,rotateZ,deviceMesh,buildingMesh} =
  vm.runInContext('({A,B,DEG,SPIN,ecef,skyAt,positionAt,beamAt,coneRim,earthHit,rotateZ,deviceMesh,buildingMesh})',sandbox);
const close=(actual,expected,tolerance=1e-6)=>
  assert(Math.abs(actual-expected)<tolerance,actual+' differs from '+expected);

close(sandbox.utcMillis('2026-12-16T12:00:00.000125Z')-Date.UTC(2026,11,16,12),.125);
close(ecef(0,0)[0],A);
close(ecef(90,0)[1],A);
close(ecef(0,90)[2],B);
close(earthHit([A+100,0,0],[-1,0,0]),100);
assert.equal(earthHit([A+100,0,0],[1,0,0]),Infinity);
const june=skyAt(Date.UTC(2026,5,21,12));
const december=skyAt(Date.UTC(2026,11,21,12));
close(Math.asin(june.sun[2])/DEG,23.44,.02);
close(Math.asin(december.sun[2])/DEG,-23.44,.02);
assert(june.sun[0]>.9 && skyAt(Date.UTC(2026,5,21,0)).sun[0]<-.9);

const position=ecef(0,0,550000);
const track={times:[10,20],xyz:[...position,...ecef(1,0,550000)],position};
close(positionAt(track,15)[1],track.xyz[4]*.5);
track.step=true;
close(positionAt(track,15)[1],0);
track.inertial=true;
close(rotateZ(positionAt(track,15),SPIN*5)[1],0);
close(positionAt(track,20)[1],track.xyz[4]);
const period=5725.712;
const times=Array.from({length:9},(_,i)=>i*period/8);
const circle={satellite:true,inertial:true,times,
  orbit:times.flatMap(t=>rotateZ(position,2*Math.PI*t/period)),
  xyz:times.flatMap(t=>rotateZ(position,(2*Math.PI/period-SPIN)*t))};
assert(sandbox.completeOrbit(circle,0,period));
assert(!sandbox.completeOrbit({...circle,step:true},0,period));
assert(!sandbox.completeOrbit({...circle,inertial:false},0,period));
assert(!sandbox.completeOrbit(circle,0,period-1));
assert(!sandbox.completeOrbit({...circle,orbit:circle.orbit.slice(0,-3)},0,period));
assert(!sandbox.completeOrbit({...circle,xyz:times.flatMap(()=>position)},0,period));
const replay={loop:true,playing:true,lap:0,t:21};
sandbox.advancePlayback(replay,31.5,2,22,true);
assert.equal(replay.lap,2);
close(replay.t,12.5);
sandbox.advancePlayback(replay,-51,2,22,true);
assert.equal(replay.lap,-1);
close(replay.t,21.5);
sandbox.advancePlayback(replay,.5,2,22,true);
assert.equal(replay.lap,0);
close(replay.t,2);
sandbox.advancePlayback(replay,-1,2,22,false);
assert.equal(replay.lap,0);
close(replay.t,21);
replay.loop=false;
sandbox.advancePlayback(replay,2,2,22,true);
assert(!replay.playing);
close(replay.t,22);
const stations=[2,1,180].map(lon=>({position:ecef(lon,0)}));
assert.equal(sandbox.previewTarget(position,stations),stations[1].position);
assert.equal(sandbox.previewTarget(position,[stations[2],{position:ecef(13,0)}]),null);
track.data={antennaPattern:'gaussian'};
track.commands=[[0,'enu',0,0,-1,20],[15000,'target',8,0,0,17]];
track.commandTimes=[0,15000];
assert.equal(beamAt(track,16).gain,20);
track.step=false;
assert.equal(beamAt(track,16).gain,17);
for(const t of [12,16]){
  const rim=coneRim(position,beamAt(track,t),48,false);
  assert.equal(rim.length,48);
  for(const [x,y,z] of rim) close(((x+position[0])**2+y*y)/A**2+z*z/B**2,1,1e-9);
}
for(const kind of ['satellite','mobile','cellTower','accessPoint','groundStation']){
  const values=deviceMesh(kind,require(path.join(dir,'person-mesh.json')),require(path.join(dir,'cell-tower-mesh.json')));
  assert(values.length>0 && values.length%18===0 && values.every(Number.isFinite));
  if(kind==='groundStation') {
    const east=values.filter((_,i)=>i%6===0);
    close(Math.max(...east)-Math.min(...east),1); // Scale parameter is diameter, not radius.
  }
}
(async()=>{
  const terrain=await sandbox.elevationModel(fs.readFileSync(path.join(dir,'earth/terrain.gz')).toString('base64'));
  close(terrain.height(0,0),0);
  close(terrain.height(-180,55),terrain.height(180,55));
  assert(terrain.height(86.9,27.985)>4500);
  assert(terrain.height(7.961,46.537)>4000);
  assert(terrain.height(8.005,46.577)>3800);
  const peak=ecef(7.985,46.555),grid=sandbox.terrainGrid(terrain,peak);
  const up=sandbox.enu(peak)[2];
  const eye=peak.map((v,i)=>v+15000*up[i]);
  assert.equal(terrain.pick(eye,up),null);
  const picked=terrain.pick(eye,up.map(x=>-x));
  close(Math.hypot(...picked.map((v,i)=>v-peak[i])),0,.1);
  assert(grid.vertices.every(Number.isFinite));
  assert(grid.indices.length>0 && grid.indices.every(i=>i<grid.vertices.length/6));
  const middle=(grid.vertices.length-6)/2;
  close(Math.hypot(...grid.vertices.slice(middle,middle+3)),terrain.height(7.985,46.555),.01);
  // Terrarium encodes a signed elevation in the red/green channels.
  const {tileWindow,terrariumHeights,terrainPatch}=sandbox;
  assert.deepEqual([...terrariumHeights([127,255,255,255,129,3,128,255])],[0,259.5]);
  assert.equal(tileWindow(ecef(0,88),9000,true),null);
  const honolulu=ecef(-157.8583,21.3069);
  const area=tileWindow(honolulu,22080,true);
  assert.deepEqual([area.zoom,area.x,area.y],[11,124,898]);
  assert.equal(tileWindow(honolulu,22080,true,true).zoom,9);
  assert.equal(tileWindow(honolulu,100,true).zoom,14);
  const saved=terrain.height(-157.8583,21.3069);
  const data=new Float32Array(1024*1024).fill(543.25);
  terrain.setDetail([terrainPatch(area,data)]);
  close(terrain.height(-157.8583,21.3069),543.25);
  close(Math.hypot(...terrain.lift(honolulu).map((v,i)=>v-honolulu[i])),543.25);
  const detail=sandbox.terrainGrid(terrain,honolulu);
  close(detail.vertices[(detail.vertices.length-6)/2+5],543.25);
  terrain.setDetail([]);
  close(terrain.height(-157.8583,21.3069),saved);

  // Adjacent antimeridian tiles interpolate across their shared boundary.
  const seam=tileWindow(ecef(180,0),10000,true);
  for(let row=0;row<1024;row++) {
    data.fill(100,row*1024,row*1024+512);
    data.fill(200,row*1024+512,row*1024+1024);
  }
  terrain.setDetail([terrainPatch(seam,data)]);
  close(terrain.height(-180,0),150);
  close(terrain.height(180,0),150);
  data.fill(NaN);
  close(terrain.height(180,0),0);
  terrain.setDetail([]);
  const layers=await sandbox.swissLayerIndex(fs.readFileSync(path.join(dir,'earth/swiss-layers.gz')).toString('base64'));
  assert.equal(layers.models.length,3);
  for(const [key,extension] of [['trees','i3dm'],['infrastructure','b3dm'],['names','glb']]) {
    assert.equal(layers[key](-157.8583,21.3069,500).length,0);
    for(const [lon,lat] of [[7.447,46.948],[8.5482,47.3764]]) {
      const jobs=layers[key](lon,lat,500);
      assert(jobs.length>0 && jobs.every(job=>job.url.startsWith('https://3d.geo.admin.ch/') && job.url.endsWith('.'+extension)));
    }
  }
  const swiss=await sandbox.swissCatalogue(fs.readFileSync(path.join(dir,'earth/swiss-buildings.gz')).toString('base64'));
  for(const [lon,lat,uri] of [[6.143,46.204,'sb2_0/9/20/126.b3dm'],[7.447,46.948,'sb3_0/11/635/1166.b3dm'],
      [8.5482,47.3764,'sb3_0/11/1334/1609.b3dm']]) {
    const jobs=swiss.nearby(ecef(lon,lat));
    assert(jobs.length>0 && jobs.length<=34);
    assert(jobs.some(job=>job.distance===0 && job.key.endsWith(uri)));
    const tile={parts:[{longitude:lon,latitude:lat,end:3}],vertices:new Float32Array([1,2,3])};
    swiss.index(tile);
    const ids=new Set(jobs.map(job=>job.id));
    assert.equal(sandbox.positionBuildings(tile,null,new Set()).length,3);
    assert.equal(sandbox.positionBuildings(tile,null,ids).length,0);
    tile.parts[0].bundled=true;
    assert.equal(sandbox.positionBuildings(tile,null,new Set()).length,0);
  }
  assert(!swiss.nearby(ecef(8.5482,47.3764)).some(job=>job.key.endsWith('/1335/1608.b3dm')));
  assert.equal(swiss.nearby(ecef(-157.8583,21.3069)).length,0);
  const site=ecef(8.5482,47.3764);
  const pan=sandbox.panGround;
  // North up, dragging right moves the target west. Turn east and the
  // same gesture moves it north. A ground pan never accumulates altitude.
  const [lon,lat]=terrain.coordinates(pan(site,100,0,1,0,Math.PI/2));
  assert(lon<8.5482);
  close(lat,47.3764);
  const north=pan(site,100,0,1,Math.PI/2,.3);
  assert(terrain.coordinates(north)[1]>47.3764);
  close(Math.hypot(...north.map((v,i)=>v-site[i])),100,1e-4);
  assert(terrain.coordinates(pan(ecef(179.9999,0),-100,0,1,0,0))[0]<-179);
  const downhill=pan(site,0,10,1,0,0);
  close(Math.hypot(...downhill.map((v,i)=>v-site[i])),50,1e-4);
  close(Math.hypot(...terrain.surfaceFrame(downhill).point.map((v,i)=>v-downhill[i])),0);
  terrain.levelSite(site);
  close(terrain.height(8.5482,47.3764),449,2);
  close(terrain.height(8.55,47.3764),terrain.height(8.5482,47.3764));
  close(Math.hypot(...terrain.lift(site).map((v,i)=>v-site[i])),terrain.height(8.5482,47.3764));
  const fineSite=tileWindow(site,400,true);
  terrain.setDetail([terrainPatch(fineSite,new Float32Array(1024*1024).fill(512))]);
  close(terrain.height(8.55,47.3764),512);
  close(Math.hypot(...terrain.lift(site).map((v,i)=>v-site[i])),512);
  terrain.setDetail([]);
  close(terrain.height(8.5482,47.3764),449,2);
  const buildings=await buildingMesh(fs.readFileSync(path.join(dir,'eth-zurich.gz')).toString('base64'));
  assert.equal(buildings.count,296);
  assert.equal(buildings.points.length,307294*9);
  const origin=ecef(8.5482,47.3764);
  origin.forEach((v,i)=>close(buildings.origin[i],v));
  finished=true;
  console.log('PASS: Earth orientation, coordinates, terrain, stepping, beams, device and building meshes');
})().catch(error=>{console.error(error);process.exitCode=1;});

// Absolute simulation time controls activity independently of camera/track steps.
const marker=sandbox.omnidirectionalMarker();
assert.equal(marker.band.length,97*6);
assert.equal(marker.arcs.length,48*12);
for(let i=0;i<marker.band.length;i+=6) {
  close(Math.hypot(...marker.band.slice(i,i+3)),1);
  close(Math.hypot(...marker.band.slice(i+3,i+6)),.98);
}
for(let i=0;i<marker.arcs.length;i+=3) {
  close(Math.hypot(...marker.arcs.slice(i,i+3)),1);
  assert(marker.arcs[i+2]>=0);
}
const visible=(mode,t)=>sandbox.beamVisible({activity:[[1000,2000],[3000,5000]],step:true},mode,t);
assert(!visible('off',10));
assert(visible('always',0));
for(const [t,expected] of [[0,false],[.999,false],[1,true],[1.999,true],[2,false],
    [2.999,false],[3,true],[4.999,true],[5,false],[1.5,true],[0,false]])
  assert.equal(visible('activities',t),expected,'Activity at '+t+' simulated seconds');
assert(!sandbox.beamVisible({},'activities',10),'Older exports have no invented activity');

// Flights stay above Earth and maintain an orthonormal camera, even at antipodes.
const flightMath=vm.runInContext("({add,mul,unit,sub,cross,lengthOf,dot})",sandbox);
function flightPose(lon,lat,alt,range) {
  const center=ecef(lon,lat,alt), up=sandbox.enu(center)[1];
  const eye=flightMath.add(center,flightMath.unit(center),range);
  const forward=flightMath.unit(flightMath.sub(center,eye));
  const right=flightMath.unit(flightMath.cross(forward,up));
  return {center,eye,basis:[right,flightMath.cross(right,forward),forward],extent:[.5,.5],local:true};
}
for(const [a,b] of [[flightPose(0,0,0,50),flightPose(180,0,0,50)],
    [flightPose(8,47,0,20),flightPose(8.01,47.01,0,500)],
    [flightPose(0,0,550000,1800000),flightPose(90,-40,0,30)]]) {
  assert.equal(sandbox.flightCamera(a,b,0),a);
  assert.equal(sandbox.flightCamera(a,b,1),b);
  for(let i=1;i<100;i++) {
    const pose=sandbox.flightCamera(a,b,i/100);
    assert(pose.eye.every(Number.isFinite));
    assert(pose.eye[0]**2/A**2+pose.eye[1]**2/A**2+pose.eye[2]**2/B**2>=1);
    for(const axis of pose.basis) close(flightMath.lengthOf(axis),1);
    close(flightMath.dot(pose.basis[0],pose.basis[1]),0);
    close(flightMath.dot(pose.basis[0],pose.basis[2]),0);
    close(flightMath.dot(pose.basis[1],pose.basis[2]),0);
  }
}

// Inspect flights preserve the actual pitch, not just the stored arrival setting.
function inspectPose(lon,lat) {
  const center=ecef(lon,lat,550000), up=flightMath.unit(center), east=sandbox.enu(center)[0];
  const north=flightMath.cross(up,east), angle=.73, range=190000;
  const eye=flightMath.add(center,flightMath.add(flightMath.mul(north,Math.cos(angle)),up,Math.sin(angle)),range);
  const forward=flightMath.unit(flightMath.sub(center,eye)), right=flightMath.unit(flightMath.cross(forward,up));
  return {center,eye,basis:[right,flightMath.cross(right,forward),forward],extent:[.5,.5]};
}
for(const [lon,lat] of [[80,50],[179,-50],[-120,80]]) {
  const a=inspectPose(0,0), b=inspectPose(lon,lat);
  for(let i=0;i<=100;i++) {
    const pose=sandbox.flightCamera(a,b,i/100,true);
    close(flightMath.dot(pose.basis[2],flightMath.unit(pose.center)),-Math.sin(.73));
    close(flightMath.lengthOf(flightMath.sub(pose.eye,pose.center)),190000,.00001);
  }
}
