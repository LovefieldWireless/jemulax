// OpenFreeMap serves OpenMapTiles vector data. Keep the bundled campus mesh
// where it is enabled, and fill the surrounding area with extruded footprints.
function buildingBounds(points) {
  const box=[Infinity,Infinity,-Infinity,-Infinity];
  for(let i=0;i<points.length;i+=3) {
    box[0]=Math.min(box[0],points[i]);
    box[1]=Math.min(box[1],points[i+1]);
    box[2]=Math.max(box[2],points[i]);
    box[3]=Math.max(box[3],points[i+1]);
  }
  return box;
}

function buildingWindow(point) {
  const frame=mapFrame(point),n=2**14;
  if(Math.abs(frame.y)>PI*A) return null;
  const x=Math.floor((.5+frame.x/(TAU*A))*n);
  const y=Math.floor((.5-frame.y/(TAU*A))*n);
  const jobs=[];
  for(let j=-1;j<=1;j++) for(let i=-1;i<=1;i++) {
    if(y+j>=0 && y+j<n) jobs.push({x:(x+i+n)%n,y:y+j,n,distance:i*i+j*j});
  }
  return jobs.sort((a,b)=>a.distance-b.distance);
}

function inCampus(local,center) {
  if(!local) return false;
  const d=sub(center,local.origin),a=dot(d,local.basis[0]),b=dot(d,local.basis[1]);
  const [x0,y0,x1,y1]=local.bounds;
  return a>=x0 && a<=x1 && b>=y0 && b<=y1;
}

async function decodeBuildings(blob,signal,{x,y,n},local) {
  const {VectorTile,Pbf,earcut,classifyRings}=JemulaBuildingDecoder;
  const bytes=new Uint8Array(await blob.arrayBuffer());
  if(signal.aborted || !bytes.length || bytes.length>8*1024*1024) throw Error('Invalid vector tile');
  const layer=new VectorTile(new Pbf(bytes)).layers.building;
  const lon=u=>((x+u)/n-.5)*360;
  const lat=v=>Math.atan(Math.sinh((.5-(y+v)/n)*TAU))/DEG;
  const origin=ecef(lon(.5),lat(.5)),basis=enu(origin);
  const vertices=[],parts=[];
  const extent=layer?.extent;
  for(let i=0;i<(layer?.length||0);i++) {
    const feature=layer.feature(i),p=feature.properties;
    if(feature.type!==3 || p.hide_3d) continue;
    const top=clamp(Number(p.render_height)||5,1,1200);
    const bottom=clamp(Number(p.render_min_height)||0,0,top);
    if(bottom>=top) continue;
    for(const polygon of classifyRings(feature.loadGeometry())) {
      // Tiles have a buffer. Assign each footprint to the tile containing
      // its centre so adjacent tiles do not paint the same roof twice.
      let left=Infinity,right=-Infinity,north=Infinity,south=-Infinity;
      for(const pt of polygon[0]) {
        left=Math.min(left,pt.x); right=Math.max(right,pt.x);
        north=Math.min(north,pt.y); south=Math.max(south,pt.y);
      }
      const u=(left+right)/2/extent,v=(north+south)/2/extent;
      if(!(u>=0 && u<1 && v>=0 && v<1)) continue;
      const longitude=lon(u),latitude=lat(v),center=ecef(longitude,latitude);
      const bundled=inCampus(local,center);
      const base=dot(sub(center,origin),basis[2]);
      const high=base+top,low=base+(bottom || -3);
      const xy=[],holes=[];
      for(const ring of polygon) {
        if(ring.length<4) continue;
        const start=xy.length;
        if(start) holes.push(start/2);
        // VectorTile closes each ring by repeating its first vertex.
        for(let k=0;k<ring.length-1;k++) {
          const d=sub(ecef(lon(ring[k].x/extent),lat(ring[k].y/extent)),origin);
          xy.push(dot(d,basis[0]),dot(d,basis[1]));
        }
        for(let k=start;k<xy.length;k+=2) {
          const j=k+2<xy.length?k+2:start;
          const a=xy[k],b=xy[k+1],c=xy[j],d=xy[j+1];
          vertices.push(a,b,low,c,d,low,c,d,high, a,b,low,c,d,high,a,b,high);
        }
      }
      for(const k of earcut(xy,holes)) vertices.push(xy[2*k],xy[2*k+1],high);
      parts.push({longitude,latitude,bundled,end:vertices.length});
    }
  }
  return {origin,basis,parts,vertices:new Float32Array(vertices)};
}

// Terrain can be refined after the vector tile arrived. Shift each building
// as a unit, retaining level roofs and reusing the triangulated geometry.
function positionBuildings(tile,terrain,covered) {
  const points=new Float32Array(tile.vertices.length);
  let from=0,to=0;
  for(const {longitude,latitude,bundled,cells,end} of tile.parts) {
    if(!bundled && !cells?.some(id=>covered.has(id))) {
      const lift=terrain ? terrain.height(longitude,latitude) : 0;
      for(let i=from;i<end;i+=3) {
        points[to++]=tile.vertices[i];
        points[to++]=tile.vertices[i+1];
        points[to++]=tile.vertices[i+2]+lift;
      }
    }
    from=end;
  }
  return points.subarray(0,to);
}

function onlineBuildings(shared,terrain,{gl,draw,mesh},redraw,local,swiss) {
  const decoder=swissDecoder(),credits=document.getElementById('swissCredits');
  const covered=new Set();
  const status=document.getElementById('buildingStatus');
  const base='https://tiles.openfreemap.org/planet';
  const tiles=new Map();
  let previous='',controller,timer,ready=false;
  function report(message) {
    if(status.textContent!==message) status.textContent=message;
    if(status.hidden!==!message) status.hidden=!message;
  }
  function release(keep) {
    for(const [key,tile] of tiles) if(!keep.has(key)) {
      if(tile.mesh) gl.deleteBuffer(tile.mesh.buffer);
      if(tile.swiss) covered.delete(tile.id);
      tiles.delete(key);
    }
  }
  async function load(jobs,signal,cache,progressive) {
    const version=shared.generation;
    let manifest,next=0;
    // Resolve the versioned URL once per batch, only for missing tiles.
    async function resolve(job) {
      // The HTTP cache handles the manifest. Only actual tiles count in IndexedDB.
      manifest??=readTile(null,base,signal,cache,version,async blob=>{
        const source=JSON.parse(await blob.text()).tiles?.[0];
        if(!/^https:\/\/tiles\.openfreemap\.org\/planet\/[\w.-]+\/\{z\}\/\{x\}\/\{y\}\.pbf$/.test(source))
          throw Error('Invalid building source');
        return source;
      });
      return (await manifest).replace('{z}',14).replace('{x}',job.x).replace('{y}',job.y);
    }
    async function worker() {
      while(next<jobs.length && !signal.aborted) {
        const job=jobs[next++];
        if(tiles.has(job.key)) continue;
        try {
          const detail=job.id!==undefined;
          const tile=await readTile(shared,job.key,signal,cache,version,
            detail?decoder.decode:(blob,active)=>decodeBuildings(blob,active,job,local),
            detail?null:()=>resolve(job));
          if(signal.aborted) return;
          if(detail) {
            tile.id=job.id;
            if(tile.parts.length) covered.add(tile.id);
            for(const part of tile.parts) part.bundled=inCampus(local,ecef(part.longitude,part.latitude));
          } else swiss?.index(tile);
          tiles.set(job.key,tile);
          if(progressive) {
            report(tiles.size+' / '+jobs.length+' building tiles');
            redraw();
          }
          // Yield between dense urban tiles, even on a warm cache.
          await new Promise(done=>setTimeout(done,0));
        } catch { /* Keep the local scene and any other completed tiles. */ }
      }
    }
    await Promise.all([worker(),worker(),worker()]);
    if(signal.aborted) return;
    ready=true;
    let count=0,models=0;
    for(const tile of tiles.values()) {
      if(tile.swiss) models+=tile.parts.length;
      else count+=tile.parts.filter(part=>!part.cells?.some(id=>covered.has(id))).length;
    }
    const summary=[];
    if(models) summary.push(models.toLocaleString()+' Swiss buildings');
    if(count) summary.push(count.toLocaleString()+' footprints');
    report(!tiles.size?'Online buildings unavailable':!summary.length?'No mapped buildings nearby':
      summary.join(' + ')+(tiles.size<jobs.length?' (partial)':''));
    redraw();
  }
  return (point,state)=>{
    const enabled=state.buildings,inRange=state.range<30000;
    const jobs=enabled && point && inRange && buildingWindow(point);
    const detail=jobs && swiss ? swiss.nearby(point) : [];
    const key=jobs?[jobs[0].x,jobs[0].y,state.progressive,state.tileCache,...detail.map(job=>job.id)].join('/') :'';
    if(key!==previous) {
      previous=key;
      controller?.abort();
      clearTimeout(timer);
      ready=false;
      credits.hidden=!detail.length;
      if(!detail.length) decoder.stop();
      if(jobs) {
        for(const job of jobs) job.key=base+'/building/14/'+job.x+'/'+job.y+'.pbf';
        // Start with the central footprint tile and closest Swiss models.
        jobs.push(...detail);
        jobs.sort((a,b)=>a.distance-b.distance);
        controller=new AbortController();
        const {signal}=controller;
        report('Loading buildings...');
        timer=setTimeout(()=>load(jobs,signal,state.tileCache,state.progressive),200);
      }
      release(new Set(jobs && state.tileCache ? jobs.map(job=>job.key) : []));
    }
    if(!jobs) {
      report(enabled && point && inRange?'Outside building coverage':'');
      return;
    }
    if(!state.progressive && !ready) return;
    const revision=state.terrain?terrain.revision:-1;
    for(const tile of tiles.values()) {
      if(!tile.parts.length) continue;
      // Suppress a footprint only after its precise replacement has decoded.
      // A failed or missing detail tile leaves the original city visible.
      const mask=tile.cells && Array.from(covered).filter(id=>tile.cells.has(id)).join(',');
      if(tile.revision!==revision || tile.mask!==mask) {
        const data=positionBuildings(tile,state.terrain?terrain:null,covered);
        tile.mask=mask;
        if(tile.mesh) tile.mesh.update(data);
        else tile.mesh=mesh(data);
        tile.revision=revision;
      }
      draw(tile.mesh,gl.TRIANGLES,tile.origin,tile.basis,undefined,.84,2);
    }
  };
}
