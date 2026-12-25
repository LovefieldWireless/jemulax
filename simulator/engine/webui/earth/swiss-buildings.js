// Availability masks in the pinned swisstopo catalogue avoid requests for
// empty cells and keep the national manifests out of the running player.
async function swissCatalogue(encoded) {
  const stream=new Blob([bytes(encoded)]).stream().pipeThrough(new DecompressionStream('gzip'));
  const raw=new Uint8Array(await new Response(stream).arrayBuffer());
  const newline=raw.indexOf(10);
  const {release,groups}=JSON.parse(new TextDecoder().decode(raw.subarray(0,newline)));
  let offset=newline+1;
  const base='https://3d.geo.admin.ch/ch.swisstopo.swissbuildings3d.3d/v1/'+release+'/';
  const grids=groups.map(({dir,z,bounds})=>{
    const size=2**z,length=size*size/8;
    const [west,south,east,north]=bounds.map(a=>a/DEG);
    const dx=size/(east-west),dy=size/(north-south);
    const start=offset;
    offset+=length;
    function code(x,y) {
      if(x<0 || x>=size || y<0 || y>=size) return -1;
      const i=y*size+x;
      return raw[start+(i>>3)] & (1<<(i&7)) ? start*8+i : -1;
    }
    const col=lon=>Math.floor((lon-west)*dx),row=lat=>Math.floor((lat-south)*dy);
    return {code,col,row,radius:z===11?2:1,url:base+dir+'/'+z+'/'};
  });
  if(offset!==raw.length) throw Error('Invalid Swiss building catalogue');
  // Reuse the window while following a target inside the same cells.
  let last='',jobs=[];
  function nearby(point) {
    const up=enu(point)[2],lon=Math.atan2(up[1],up[0])/DEG,lat=Math.asin(clamp(up[2],-1,1))/DEG;
    const key=grids.map(g=>g.col(lon)+','+g.row(lat)).join('/');
    if(key===last) return jobs;
    last=key;
    jobs=[];
    for(const {col,row,code,radius,url} of grids) {
      const cx=col(lon),cy=row(lat);
      for(let j=-radius;j<=radius;j++) for(let i=-radius;i<=radius;i++) {
        const x=cx+i,y=cy+j,id=code(x,y);
        if(id>=0) jobs.push({id,key:url+x+'/'+y+'.b3dm',distance:i*i+j*j});
      }
    }
    return jobs.sort((a,b)=>a.distance-b.distance);
  }
  function index(tile) {
    const cells=new Set();
    for(const part of tile.parts) {
      for(const g of grids) {
        const id=g.code(g.col(part.longitude),g.row(part.latitude));
        if(id<0) continue;
        cells.add(id);
        (part.cells??=[]).push(id);
      }
    }
    tile.cells=cells;
  }
  return {nearby,index};
}

// Resolve only decoded tiles. A failed worker or unsupported WebAssembly
// leaves the ordinary footprint layer and offline campus mesh usable.
function swissDecoder() {
  const pending=new Map();
  let worker,sequence=0;
  function stop() {
    worker?.terminate();
    worker=null;
    for(const {reject} of pending.values()) reject(Error('Building decoder stopped'));
    pending.clear();
  }
  async function decode(blob,signal,infrastructure=false) {
    if(!blob.size || blob.size>12*1024*1024) throw Error('Invalid building tile size');
    const raw=await blob.arrayBuffer();
    if(signal.aborted) throw Error('Cancelled tile');
    let wasmBinary;
    if(!worker) {
      const source=document.getElementById('swissWorker').textContent;
      const url=URL.createObjectURL(new Blob([source],{type:'text/javascript'}));
      try { worker=new Worker(url); } finally { URL.revokeObjectURL(url); }
      worker.onmessage=event=>{
        const {id,tile,error}=event.data,task=pending.get(id);
        if(!task) return;
        pending.delete(id);
        if(tile) task.resolve(tile);
        else task.reject(Error(error));
      };
      worker.onerror=stop;
      wasmBinary=bytes('__DRACO_WASM__');
    }
    return new Promise((resolve,reject)=>{
      const id=++sequence;
      pending.set(id,{resolve,reject});
      worker.postMessage({id,raw,wasmBinary,infrastructure},[raw]);
    });
  }
  return {decode,stop};
}
