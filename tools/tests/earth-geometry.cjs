// Deterministic checks of the exact source embedded by JE802EarthPlayer.
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const path=require('node:path');
const dir=path.resolve(__dirname,'../../simulator/engine/webui');
const sandbox=vm.createContext({Blob, Response, DecompressionStream, TextDecoder, atob});
for(const file of ['geometry','models','terrain'])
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
  const site=ecef(8.5482,47.3764);
  terrain.levelSite(site);
  close(terrain.height(8.5482,47.3764),449,2);
  close(terrain.height(8.55,47.3764),terrain.height(8.5482,47.3764));
  close(Math.hypot(...terrain.lift(site).map((v,i)=>v-site[i])),terrain.height(8.5482,47.3764));
  const buildings=await buildingMesh(fs.readFileSync(path.join(dir,'eth-zurich.gz')).toString('base64'));
  assert.equal(buildings.count,296);
  assert.equal(buildings.points.length,307294*9);
  const origin=ecef(8.5482,47.3764);
  origin.forEach((v,i)=>close(buildings.origin[i],v));
  console.log('PASS: Earth orientation, coordinates, terrain, stepping, beams, device and building meshes');
})().catch(error=>{console.error(error);process.exitCode=1;});
