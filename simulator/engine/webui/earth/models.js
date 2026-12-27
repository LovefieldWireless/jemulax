function bytes(encoded) {
  const raw=atob(encoded), result=new Uint8Array(raw.length);
  for(let i=0;i<result.length;i++) result[i]=raw.charCodeAt(i);
  return result;
}

function fromDegrees(values) {
  const xyz=new Float64Array(values.length);
  for(let i=0;i<values.length;i+=3) xyz.set(ecef(values[i],values[i+1],values[i+2]),i);
  return xyz;
}

function readFleet(data) {
  const tracks=data.nodes.map((node,index)=>{
    const xyz=fromDegrees(node.positions);
    const orbit=node.satellite ? data.orbits?.[index] ?? xyz : null;
    return {name:node.name,satellite:node.satellite,kind:node.satellite?'satellite':'groundStation',
      times:data.times,xyz,orbit,teme:!!data.orbits?.[index]};
  });
  return {tracks,ground:{},catalogue:data.catalogue};
}

function readKml(encoded,epoch) {
  const xml=new DOMParser().parseFromString(new TextDecoder().decode(bytes(encoded)),'application/xml');
  if(xml.querySelector('parsererror')) throw Error('Invalid trajectory KML');
  const get=(e,key)=>e.getElementsByTagName(key)[0]?.textContent;
  const tracks=[], ground={};
  let omniRadius=0;
  for(const metadata of xml.getElementsByTagName('ExtendedData')) {
    const data=Object.fromEntries(Array.from(metadata.getElementsByTagName('Data'),
      node=>[node.getAttribute('name'),get(node,'value')]));
    if(data.omniRadius_m) omniRadius=Number(data.omniRadius_m);
    if(!data.earthModel) continue;
    const placemark=metadata.parentNode;
    const moving=!!data.trajectoryPlayback;
    const times=moving ? Array.from(placemark.getElementsByTagName('when'),w=>(utcMillis(w.textContent)-epoch)/1000) : [0];
    const geo=moving ? Array.from(placemark.getElementsByTagNameNS('http://www.google.com/kml/ext/2.2','coord'),
      node=>node.textContent.trim().split(/\s+/).map(Number)).flat() : get(placemark,'coordinates').trim().split(',').map(Number);
    if(!times.length || geo.length!==3*times.length) throw Error('Missing coordinates for '+get(placemark,'name'));
    const xyz=fromDegrees(geo), inertial=data.trajectoryFrame==='inertial';
    const orbit=moving ? xyz.slice() : null;
    if(inertial) for(let i=0;i<times.length;i++)
      orbit.set(rotateZ(xyz.subarray(3*i,3*i+3),times[i]*SPIN),3*i);
    const commands=JSON.parse(data.antennaTrace||'[]');
    tracks.push({name:get(placemark,'name'),kind:data.earthModel,satellite:data.earthModel==='satellite',
      activity:JSON.parse(data.antennaActivity_ms||'[]'),
      times,xyz,orbit,inertial,step:data.trajectoryPlayback==='step',data,commands,commandTimes:commands.map(c=>c[0])});
  }
  tracks.sort((a,b)=>Number(!!b.orbit)-Number(!!a.orbit));
  const styles=new Map(Array.from(xml.getElementsByTagName('Style'),s=>[s.id,s]));
  const folder=Array.from(xml.getElementsByTagName('Folder')).find(f=>get(f,'name')?.startsWith('Ground heatmaps'));
  if(folder) for(const layer of folder.children) {
    if(layer.localName!=='Folder') continue;
    const key=({'White ground plane':'white','Black ground plane':'black','Radio Power':'power'})[get(layer,'name')];
    if(!key) continue;
    const vertices=[];
    let origin,alpha;
    for(const placemark of layer.getElementsByTagName('Placemark')) {
      const polygon=placemark.getElementsByTagName('Polygon')[0];
      if(!polygon) continue;
      const style=placemark.getElementsByTagName('Style')[0]||styles.get(get(placemark,'styleUrl')?.slice(1));
      const hex=style?.querySelector('PolyStyle color')?.textContent||'ffffffff';
      const [a,b,g,r]=hex.match(/../g).map(s=>parseInt(s,16)/255);
      alpha=a;
      const ring=get(polygon,'coordinates').trim().split(/\s+/).slice(0,-1).map(pair=>{
        const [lon,lat]=pair.split(',').map(Number);
        const p=ecef(lon,lat,key==='power'?.04:.02);
        origin??=p;
        return sub(p,origin);
      });
      for(let i=2;i<ring.length;i++) for(const p of [ring[0],ring[i-1],ring[i]]) vertices.push(...p,r,g,b);
    }
    if(vertices.length) ground[key]={vertices,origin,alpha};
  }
  return {tracks,ground,omniRadius};
}

// Unit meshes in local east, north, up axes, shared by all devices of a kind.
// The satellite's unit is body width, the reflector's is diameter.
function deviceMesh(kind,person,tower) {
  const out=[], metal=[.76,.83,.87], gold=[.98,.69,.24], cells=[.12,.34,.66];
  function tri(a,b,c,tint) {
    for(const p of [a,b,c]) out.push(...p,...tint);
  }
  function quad(a,b,c,d,tint) {
    tri(a,b,c,tint);
    tri(a,c,d,tint);
  }
  function box(center,size,color) {
    for(let i=0;i<3;i++) for(const sign of [-1,1]) {
      const p=add(center,IDENTITY[i],sign*size[i]/2);
      const j=(i+1)%3, k=(i+2)%3;
      const u=mul(IDENTITY[j],size[j]/2), v=mul(IDENTITY[k],size[k]/2);
      quad(sub(sub(p,u),v),add(sub(p,v),u),add(add(p,u),v),add(sub(p,u),v),color);
    }
  }
  function lathe(profile) {
    const point=([r,h],a)=>[r*Math.cos(a),r*Math.sin(a),h];
    for(let i=0;i<48;i++) {
      const a=TAU*i/48,b=TAU*(i+1)/48;
      for(let j=1;j<profile.length;j++) {
        const p=profile[j-1],q=profile[j];
        quad(point(p,a),point(p,b),point(q,b),point(q,a),q[2]);
      }
    }
  }
  if(kind==='satellite') {
    box(ZERO,[1,.65,.65],gold);
    box(ZERO,[4.8,.08,.08],metal);
    box([0,0,.34],[.78,.5,.04],[.88,.89,.86]);
    for(const side of [-1,1]) for(const offset of [1.15,2]) {
      const x=side*offset;
      box([x,0,0],[.75,1.2,.04],metal);
      for(let col=-1;col<=1;col++) for(let row=0;row<5;row++)
        box([x+col*.24,(row-2)*.23,0],[.228,.218,.05],cells);
    }
    lathe([[0,-.33],[.16,-.36,metal],[.26,-.46,metal],[.19,-.43,gold],[0,-.36,metal]]);
  } else if(kind==='groundStation') {
    const dish=[[0,0],[.18,0,metal],[.08,.4,[.49,.61,.69]]];
    for(let i=0;i<=12;i++) dish.push([i/24,.38+.2*(i/12)**2,metal]);
    for(let i=12;i>=0;i--) dish.push([i/24,.4+.2*(i/12)**2,[.98,.98,1]]);
    lathe(dish);
    lathe([[.015,.4],[.015,.68,metal],[.048,.68,gold],[.048,.74,gold],[0,.74,gold]]);
  } else if(kind==='accessPoint') {
    box([0,0,.04],[.4,.4,.08],metal);
    box([0,0,.5],[.05,.05,1],metal);
    box([0,0,.85],[.3,.12,.3],cells);
  } else {
    const mast=kind==='cellTower', values=mast?tower:person;
    for(let i=0;i<values.length;i+=mast?12:9) {
      const color=mast ? mul(values.slice(i+9,i+12),1/255) : [.24,.79,1];
      tri(values.slice(i,i+3),values.slice(i+3,i+6),values.slice(i+6,i+9),color);
    }
  }
  return out;
}

// An omnidirectional antenna has no pointing axis. Show its full azimuth
// with a horizontal ring and two faint circular arcs above the ground.
function omnidirectionalMarker(segments=96) {
  const band=[], arcs=[];
  for(let i=0;i<=segments;i++) {
    const angle=TAU*i/segments, x=Math.cos(angle), y=Math.sin(angle);
    band.push(x,y,0, .98*x,.98*y,0);
    if(i<segments/2) {
      const next=TAU*(i+1)/segments, u=Math.cos(next), v=Math.sin(next);
      arcs.push(x,0,y, u,0,v, 0,x,y, 0,u,v);
    }
  }
  return {band,arcs};
}

async function buildingMesh(encoded) {
  const stream=new Blob([bytes(encoded)]).stream().pipeThrough(new DecompressionStream('gzip'));
  const buffer=await new Response(stream).arrayBuffer(), view=new DataView(buffer);
  if(view.getUint32(0)!==0x4a584231 || (buffer.byteLength-24)%18!==0) throw Error('Invalid building mesh');
  const origin=ecef(view.getFloat64(8,true),view.getFloat64(16,true));
  const points=new Float32Array((buffer.byteLength-24)/2);
  for(let i=0;i<points.length;i++) points[i]=view.getInt16(24+i*2,true)*.02;
  return {origin,basis:enu(origin),points,count:view.getUint32(4,true)};
}
