// Swiss vegetation, transport structures and place names. The export carries
// small tile indexes and tree meshes. Positions and structures load on demand.
async function swissLayerIndex(encoded) {
  const stream=new Blob([bytes(encoded)]).stream().pipeThrough(new DecompressionStream('gzip'));
  const raw=new Uint8Array(await new Response(stream).arrayBuffer()),end=raw.indexOf(10);
  const {revision,bounds,levels,models,infrastructure,names}=JSON.parse(new TextDecoder().decode(raw.subarray(0,end)));
  const base=layer=>'https://3d.geo.admin.ch/ch.swisstopo.'+layer+'.3d/'+revision[layer]+'/';
  const [west,south,east,north]=bounds.map(a=>a/DEG);
  let offset=end+1;
  const grids=levels.map(z=>{
    const size=2**z,first=offset;
    offset+=Math.ceil(size*size/8);
    return {size,first,z};
  });
  if(offset!==raw.length) throw Error('Invalid tree catalogue');
  function trees(lon,lat) {
    const jobs=[];
    for(const {size,first,z} of grids) {
      const cx=Math.floor((lon-west)*size/(east-west)),cy=Math.floor((lat-south)*size/(north-south));
      for(let y=cy-1;y<=cy+1;y++) for(let x=cx-1;x<=cx+1;x++) {
        if(x<0 || x>=size || y<0 || y>=size) continue;
        const i=y*size+x;
        if(raw[first+(i>>3)] & (1<<(i&7)))
          jobs.push({url:base('vegetation')+z+'/'+x+'/'+y+'.i3dm',distance:(x-cx)**2+(y-cy)**2});
      }
    }
    return jobs.sort((a,b)=>a.distance-b.distance);
  }

  // These two manifests use irregular regions or multiple tiers at a site.
  // Retain the published URI and search the original bounding rectangles.
  function regions(rows,layer,limit) {
    const root=base(layer);
    return (lon,lat,range)=>{
      const jobs=[],cos=Math.cos(lat*DEG),radius=layer==='swisstlm3d'?2600:Math.max(2300,range);
      for(const [uri,x0,y0,x1,y1] of rows) {
        const x=lon*1e6,y=lat*1e6;
        const dx=Math.max(x0-x,0,x-x1)*cos*.11132,dy=Math.max(y0-y,0,y-y1)*.11132;
        if(dx>radius || dy>radius) continue;
        const tier=layer==='swissnames3d'?Number(uri[9]):0;
        if(tier>0 && range>[Infinity,350000,180000,100000,50000,24000,10000,5000][tier]) continue;
        jobs.push({url:root+uri,distance:Math.hypot(dx,dy),tier});
      }
      return jobs.sort((a,b)=>a.tier-b.tier || a.distance-b.distance).slice(0,limit);
    };
  }
  return {models,trees,infrastructure:regions(infrastructure,'swisstlm3d',12),
    names:regions(names,'swissnames3d',32)};
}

// The vegetation service publishes instanced models, sometimes wrapped in
// a composite tile containing one I3DM payload for each tree variant.
async function decodeSwissTrees(blob,surfaceFrame) {
  const data=await blob.arrayBuffer(),view=new DataView(data),decoder=new TextDecoder();
  const u=i=>view.getUint32(i,true);
  const text=(start,len)=>decoder.decode(new Uint8Array(data,start,len));
  const composite=text(0,4)==='cmpt',count=composite?u(12):1;
  if(u(4)!==1 || u(8)!==data.byteLength || count>32) throw Error('Invalid vegetation tile');
  let start=composite?16:0,total=0,origin,basis;
  const groups=[];
  for(let k=0;k<count;k++) {
    if(text(start,4)!=='i3dm' || u(start+4)!==1 || u(start+28)!==0) throw Error('Invalid tree instances');
    const end=start+u(start+8),binary=start+32+u(start+12);
    const table=JSON.parse(text(start+32,u(start+12)));
    const model=binary+u(start+16)+u(start+20)+u(start+24);
    const match=/Tree-([123])\.glb/.exec(text(model,end-model));
    const n=table.INSTANCES_LENGTH;
    if(!match || !Number.isInteger(n) || n<0 || n>25000) throw Error('Invalid tree model');
    const positions=new Float32Array(4*n),coordinates=new Float64Array(2*n);
    const center=table.RTC_CENTER || ZERO;
    for(let i=0;i<n;i++) {
      const p=binary+table.POSITION.byteOffset+12*i;
      const world=add(center,[view.getFloat32(p,true),view.getFloat32(p+4,true),view.getFloat32(p+8,true)]);
      const height=view.getFloat32(binary+table.SCALE.byteOffset+4*i,true);
      if(!(height>0 && height<150) || !world.every(Number.isFinite)) throw Error('Invalid tree placement');
      const frame=surfaceFrame(world);
      if(!origin) {origin=frame.point;basis=frame.axes;}
      const relative=sub(frame.point,origin);
      for(let j=0;j<3;j++) positions[4*i+j]=dot(relative,basis[j]);
      positions[4*i+3]=height;
      coordinates[2*i]=frame.x/A/DEG;
      coordinates[2*i+1]=Math.asin(frame.sin)/DEG;
    }
    if(n) groups.push({model:Number(match[1])-1,positions,coordinates});
    total+=n;
    start=end;
  }
  if(start!==data.byteLength) throw Error('Truncated vegetation tile');
  return {origin,basis,groups,count:total};
}

async function decodeSwissNames(blob) {
  const data=await blob.arrayBuffer(),view=new DataView(data),decoder=new TextDecoder();
  const u=i=>view.getUint32(i,true);
  if(u(0)!==0x46546c67 || u(4)!==2 || u(8)!==data.byteLength) throw Error('Invalid label tile');
  const model=JSON.parse(decoder.decode(new Uint8Array(data,20,u(12))));
  const start=i=>28+u(12)+(model.bufferViews[i].byteOffset||0);
  const table=model.extensions.EXT_structural_metadata.propertyTables[0];
  if(!(table.count>=0 && table.count<50000)) throw Error('Invalid label count');
  const number=(field,i)=>view.getFloat64(start(table.properties[field].values)+8*i,true);
  function string(field,i) {
    const p=table.properties[field],offset=start(p.stringOffsets)+4*i;
    return decoder.decode(new Uint8Array(data,start(p.values)+u(offset),u(offset+4)-u(offset)));
  }
  const items=[];
  for(let i=0;i<table.count;i++) {
    const lon=number('longitude',i),lat=number('latitude',i);
    const text=string('text',i),size=number('fontSize',i),distance=number('maxDistance',i);
    if(text && Number.isFinite(lon+lat+size+distance))
      items.push({text,size,distance,lon,lat,point:ecef(lon,lat),height:number('heightOffset',i)});
  }
  return {items,count:items.length};
}

// Each layer has an independent moving window. Camera changes retain overlapping
// tiles and release GPU buffers only for tiles that have left that window.
function swissLayer(shared,redraw,select,decode,release) {
  const tiles=new Map();
  let key='',controller,timer,ready=false,visible=false,expected=0;
  async function load(jobs,signal,keep,progressive) {
    const version=shared.generation;
    let next=0;
    async function worker() {
      while(next<jobs.length && !signal.aborted) {
        const {url}=jobs[next++];
        if(tiles.has(url)) continue;
        try {
          const tile=await readTile(shared,url,signal,keep,version,decode);
          if(signal.aborted) return;
          tiles.set(url,tile);
          if(progressive) redraw();
        } catch { /* A missing tile must not interrupt playback. */ }
      }
    }
    await Promise.all([worker(),worker()]);
    if(signal.aborted) return;
    ready=true;
    redraw();
  }
  return {
    update(enabled,lon,lat,state) {
      const {progressive,tileCache,range}=state;
      const jobs=enabled?select(lon,lat,range):[];
      const urls=new Set(jobs.map(job=>job.url));
      const next=jobs.length?[tileCache,progressive,...urls].join('|'):'';
      if(next===key) return;
      controller?.abort();
      clearTimeout(timer);
      key=next;
      ready=false;
      expected=jobs.length;
      visible=progressive;
      for(const [url,tile] of tiles) if(!tileCache || !urls.has(url)) {
        release(tile);
        tiles.delete(url);
      }
      if(!expected) return;
      controller=new AbortController();
      const {signal}=controller;
      timer=setTimeout(()=>load(jobs,signal,tileCache,progressive),220);
    },
    get active(){return expected>0;},
    get items(){return ready || visible ? tiles.values() : [];},
    status(noun) {
      if(!expected) return '';
      if(!ready) return tiles.size+'/'+expected+' '+noun+' tiles';
      if(!tiles.size) return noun+' unavailable';
      let count=0;
      for(const tile of tiles.values()) count+=tile.count;
      return count.toLocaleString()+' '+noun+(count===1?'':'s')+(tiles.size<expected?' (partial)':'');
    }
  };
}

function swissMapLayers(index,shared,terrain,{mesh,draw,gl},redraw) {
  const status=document.getElementById('swissStatus'),credit=document.getElementById('mapCredits');
  const decoder=swissDecoder();
  const trees=swissLayer(shared,redraw,index.trees,blob=>decodeSwissTrees(blob,terrain.surfaceFrame),tile=>{
    for(const g of tile.groups) if(g.mesh) gl.deleteBuffer(g.mesh.instances.buffer);
  });
  const structures=swissLayer(shared,redraw,index.infrastructure,async(blob,signal)=>{
    const tile=await decoder.decode(blob,signal,true);
    tile.count=tile.parts.length;
    return tile;
  },tile=>{if(tile.mesh) gl.deleteBuffer(tile.mesh.buffer);});
  const names=swissLayer(shared,redraw,index.names,decodeSwissNames,()=>{});
  const treeModels=index.models.map((parts,i)=>{
    const points=[];
    const crown=[[.19,.39,.19],[.28,.46,.19],[.14,.34,.21]][i];
    parts.forEach((xyz,part)=>{
      const color=part?[.34,.25,.15]:crown;
      for(let j=0;j<xyz.length;j+=3) points.push(xyz[j],-xyz[j+2],xyz[j+1],...color);
    });
    return mesh(points,true);
  });

  function drawTrees(tile,revision) {
    for(const group of tile.groups) {
      if(tile.revision!==revision) {
        const data=group.positions.slice();
        if(revision>=0) for(let i=0;i<data.length;i+=4)
          data[i+2]+=terrain.height(group.coordinates[i/2],group.coordinates[i/2+1]);
        if(group.mesh) group.mesh.instances.update(data);
        else group.mesh={...treeModels[group.model],instances:mesh(data,false,true,4)};
      }
      draw(group.mesh,gl.TRIANGLES,tile.origin,tile.basis,undefined,1,4);
    }
    tile.revision=revision;
  }

  function drawStructures(tile,revision) {
    if(tile.revision!==revision) {
      // Preserve spans and supports as rigid units. Move a feature up when
      // the rendered ground (e.g. a level simulation site) covers its base.
      const data=tile.vertices.slice();
      let from=0;
      for(const {end} of tile.parts) {
        let bottom=from;
        for(let i=from+3;i<end;i+=3) if(data[i+2]<data[bottom+2]) bottom=i;
        const foot=add(tile.origin,apply(tile.basis,data.subarray(bottom,bottom+3)));
        const surface=terrain.surfaceFrame(foot).point;
        const level=revision<0?surface:terrain.lift(surface);
        const shift=dot(sub(level,foot),tile.basis[2])+.12;
        if(shift>0 || revision<0) for(let i=from+2;i<end;i+=3) data[i]+=shift;
        from=end;
      }
      if(tile.mesh) tile.mesh.update(data);
      else tile.mesh=mesh(data);
      tile.revision=revision;
    }
    draw(tile.mesh,gl.TRIANGLES,tile.origin,tile.basis,[.53,.55,.55],1,1);
  }

  let last='';
  function render(point,state) {
    const range=state.range;
    const [lon,lat]=point?terrain.coordinates(point):[0,0];
    const key=point?[Math.round(lon*2000),Math.round(lat*2000),Math.round(Math.log2(range)*4),range<30000,range<500000,
      state.buildings,state.placeNames,state.progressive,state.tileCache].join('/'):'';
    if(key!==last) {
      last=key;
      const near=point && lon>5 && lon<11.5 && lat>45 && lat<48.6;
      const buildings=near && state.buildings && range<30000;
      trees.update(buildings,lon,lat,state);
      structures.update(buildings,lon,lat,state);
      names.update(near && state.placeNames && range<500000,lon,lat,state);
      if(!structures.active) decoder.stop();
      credit.hidden=!(trees.active || structures.active || names.active);
    }
    const revision=state.terrain?terrain.revision:-1;
    for(const tile of structures.items) drawStructures(tile,revision);
    for(const tile of trees.items) drawTrees(tile,revision);
    const message=[trees.status('tree'),structures.status('structure'),names.status('name')].filter(Boolean).join(' / ');
    if(status.textContent!==message) {
      status.textContent=message;
      status.hidden=!message;
    }
  }

  function labels(ctx,project,occupied,state) {
    if(!names.active) return;
    const candidates=[];
    for(const tile of names.items) for(const item of tile.items) {
      if(state.range>item.distance) continue;
      const h=(state.terrain?terrain.height(item.lon,item.lat):0)+Math.min(item.height,state.range*.04);
      const p=project(add(item.point,enu(item.point)[2],h));
      if(p) candidates.push({item,x:p[0],row:p[1]});
    }
    ctx.save();
    ctx.lineWidth=3;
    ctx.strokeStyle='#10202fe6';
    ctx.fillStyle='#fff';
    const shown=new Set();
    for(const {item,x,row} of candidates.sort((a,b)=>b.item.size-a.item.size)) {
      if(shown.size>=45) break;
      if(shown.has(item.text) || row<16 || row>innerHeight-68) continue;
      ctx.font='600 '+clamp(item.size,12,19)+'px system-ui';
      const halfWidth=ctx.measureText(item.text).width/2+5;
      if(x<halfWidth || x>innerWidth-halfWidth ||
          occupied.some(r=>Math.abs(row-r.row)<21 && Math.abs(x-r.x)<halfWidth+r.halfWidth)) continue;
      occupied.push({x,row,halfWidth});
      shown.add(item.text);
      ctx.strokeText(item.text,x,row);
      ctx.fillText(item.text,x,row);
    }
    ctx.restore();
  }
  return {render,labels};
}
