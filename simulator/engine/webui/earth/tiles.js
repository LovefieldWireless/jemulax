// Web Mercator windows use unwrapped columns. Wrap only the requested URL so
// an atlas crossing the antimeridian still has consecutive pixels.
function tileWindow(point,range,elevation,preview=false) {
  const up=enu(point)[2], latitude=Math.asin(clamp(up[2],-1,1));
  if(Math.abs(latitude)>Math.atan(Math.sinh(PI))) return null;
  const cos=Math.cos(latitude);
  const zoom=clamp(Math.floor(Math.log2((elevation?68000000:125000000)*cos/range)),
    elevation?6:1,elevation?14:19)-(preview?2:0);
  const n=2**zoom, width=elevation?(preview?3:4):6;
  const x=Math.round((.5+Math.atan2(up[1],up[0])/TAU)*n-width/2);
  const y=Math.round((.5-Math.asinh(Math.tan(latitude))/TAU)*n-width/2);
  return {x,y,n,width,zoom,spacing:TAU*A*cos/(256*n)};
}

// Keep the numeric PNG channels intact. Each pixel represents metres at
// its centre, including a fractional blue channel and a 32768 m offset.
function terrariumHeights(pixels) {
  const heights=new Float32Array(pixels.length/4);
  for(let i=0,k=0;i<heights.length;i++,k+=4)
    heights[i]=Math.max(0,pixels[k]*256+pixels[k+1]+pixels[k+2]/256-32768);
  return heights;
}

// Resolve a rotating provider URL only on a cache miss. Cache a response
// only after the layer has decoded and validated it.
async function readTile(shared,key,signal,keep,version,decode,resolveUrl) {
  const saved=keep && shared ? await shared.get(key) : null;
  if(signal.aborted) throw Error('Cancelled tile');
  if(saved) return decode(saved,signal);
  const url=resolveUrl ? await resolveUrl() : key;
  if(signal.aborted) throw Error('Cancelled tile');
  const controller=new AbortController();
  const cancel=()=>controller.abort();
  signal.addEventListener('abort',cancel);
  const timer=setTimeout(cancel,8000);
  try {
    const response=await fetch(url,{signal:controller.signal,credentials:'omit',
      referrerPolicy:'no-referrer',cache:keep?'default':'no-store'});
    if(!response.ok) throw Error('Tile unavailable');
    const blob=await response.blob();
    const value=await decode(blob,controller.signal);
    if(keep && shared && !controller.signal.aborted) shared.put(key,blob,response.headers,version);
    return value;
  } finally {
    signal.removeEventListener('abort',cancel);
    clearTimeout(timer);
  }
}

// Each layer owns a small, per-player LRU. Only completed tiles enter it.
// Cancelled flights, stale zooms and failed downloads never publish new data.
function tileSource(shared,elevation) {
  const cache=new Map(), limit=elevation?64:72;
  const base=elevation?'https://s3.amazonaws.com/elevation-tiles-prod/terrarium/':
    'https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/';
  let ctx;
  if(elevation) {
    const canvas=document.createElement('canvas');
    canvas.width=canvas.height=256;
    ctx=canvas.getContext('2d',{willReadFrequently:true});
  }
  function evict(url) {
    if(!elevation) cache.get(url).close();
    cache.delete(url);
  }
  function clear() {
    for(const url of cache.keys()) evict(url);
  }
  shared.onClear(clear);
  async function read(url,signal,keep,version) {
    if(keep && cache.has(url)) {
      const value=cache.get(url);
      cache.delete(url);
      cache.set(url,value);
      return value;
    }
    const value=await readTile(shared,url,signal,keep,version,async(blob,active)=>{
      const bitmap=await createImageBitmap(blob,{colorSpaceConversion:'none'});
      if(bitmap.width!==256 || bitmap.height!==256 || active.aborted) {
        bitmap.close();
        throw Error('Invalid or cancelled tile');
      }
      if(!elevation) return bitmap;
      ctx.drawImage(bitmap,0,0);
      bitmap.close();
      return terrariumHeights(ctx.getImageData(0,0,256,256).data);
    });
    if(keep && version===shared.generation) {
      cache.set(url,value);
      if(cache.size>limit) evict(cache.keys().next().value);
    }
    return value;
  }
  async function load(area,signal,keep,version,receive) {
    const {x,y,n,width,zoom}=area, jobs=[];
    for(let j=0;j<width;j++) for(let i=0;i<width;i++) {
      if(y+j<0 || y+j>=n) continue;
      const col=((x+i)%n+n)%n,row=y+j;
      const path=elevation?[zoom,col,row]:[zoom,row,col];
      jobs.push({i,j,url:base+path.join('/')+(elevation?'.png':''),
        distance:Math.hypot(i+.5-width/2,j+.5-width/2)});
    }
    jobs.sort((a,b)=>a.distance-b.distance);
    const total=jobs.length;
    let count=0,next=0;
    async function worker() {
      while(next<total && !signal.aborted) {
        const {url,i,j}=jobs[next++];
        let tile;
        try {tile=await read(url,signal,keep,version);} catch {continue;}
        try {
          if(signal.aborted) return;
          receive(tile,i,j);
          count++;
        } finally {
          if(!keep && !elevation) tile.close();
        }
      }
    }
    await Promise.all(Array.from({length:6},worker));
    return {count,total};
  }
  return {load,clear};
}

// Debounce camera changes. The callback can publish an intermediate preview,
// but every batch is tied to one window, including while playback is paused.
function tileLayer(shared,elevation,load,clear) {
  const source=tileSource(shared,elevation);
  const status=document.getElementById(elevation?'terrainStatus':'imageryStatus');
  function report(message) {
    if(status.textContent===message) return;
    status.textContent=message;
    status.hidden=!message;
  }
  let previous='', controller, timer, last=-Infinity;
  return (point,range,state)=>{
    const {progressive,tileCache}=state;
    const enabled=elevation?state.terrain:state.imagery;
    const inRange=range<(elevation?350000:9000000);
    const area=enabled && point && inRange && tileWindow(point,range,elevation);
    const key=area?[area.x,area.y,area.n,progressive,tileCache].join('/'):'';
    if(!tileCache) source.clear();
    if(!area) report(enabled && point && inRange?(elevation?'Outside terrain coverage':'Outside imagery coverage'):'');
    if(key===previous) return;
    previous=key;
    controller?.abort();
    clearTimeout(timer);
    if(!area) {
      clear();
      return;
    }
    controller=new AbortController();
    const {signal}=controller;
    report(elevation?'Loading terrain…':'Loading imagery…');
    const start=()=>{
      last=performance.now();
      const preview=elevation && progressive ? tileWindow(point,range,true,true) : null;
      const version=shared.generation;
      const request=(grid,receive)=>source.load(grid,signal,tileCache,version,receive);
      load({area,preview,progressive,report,request,signal});
    };
    if(elevation) timer=setTimeout(start,200);
    else if(performance.now()-last>=950) start();
    else timer=setTimeout(start,950-(performance.now()-last));
  };
}

function onlineElevation(shared,model,redraw) {
  function publish(patches) {
    model.setDetail(patches);
    redraw();
  }
  async function load({area,preview,report,request,signal}) {
    const patches=[];
    for(const grid of preview?[preview,area]:[area]) {
      const size=grid.width*256, values=new Float32Array(size*size).fill(NaN);
      const {count,total}=await request(grid,(tile,i,j)=>{
        for(let row=0;row<256;row++)
          values.set(tile.subarray(row*256,row*256+256),(j*256+row)*size+i*256);
      });
      if(signal.aborted) return;
      if(count) {
        patches.push(terrainPatch(grid,values));
        publish(patches.slice());
        const label=grid===preview?'Preview · ':'';
        report(label+'~'+Math.round(grid.spacing)+' m grid'+(count<total?' · partial':''));
      } else if(grid===area) {
        if(!patches.length) publish([]);
        report(patches.length?'Preview only':'Offline terrain');
      }
    }
  }
  return tileLayer(shared,true,load,()=>publish([]));
}
