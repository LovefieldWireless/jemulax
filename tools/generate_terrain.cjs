// Build JemulaX offline elevation grids from numeric Terrarium and swisstopo
// quantized-mesh tiles. Only the importer needs pngjs. Keep a cache of inputs.
'use strict';
const fs=require('node:fs'), path=require('node:path'), zlib=require('node:zlib');
const {PNG}=require('pngjs');
const [cache,out]=process.argv.slice(2);
if(!out) throw Error('Usage: node tools/generate_terrain.cjs cache-directory output.gz');
fs.mkdirSync(cache,{recursive:true});
const blocks=[], metadata=[];
async function tile(z,x,y) {
  const world=z===3, suffix=world?'.png':'.terrain';
  const file=path.join(cache,[z,x,y].join('-')+suffix);
  if(!fs.existsSync(file)) {
    const base=world?'https://s3.amazonaws.com/elevation-tiles-prod/terrarium/':
      'https://3d.geo.admin.ch/ch.swisstopo.terrain.3d/v1/20250101/';
    const url=base+[z,x,y].join('/')+suffix+(world?'':'?v=1.43646.0');
    const response=await fetch(url,{signal:AbortSignal.timeout(45000)});
    if(!response.ok) throw Error(url+' '+response.status);
    fs.writeFileSync(file,Buffer.from(await response.arrayBuffer()));
  }
  const data=fs.readFileSync(file);
  return data.readUInt16LE(0)===0x8b1f ? zlib.gunzipSync(data) : data;
}

// Row deltas keep gentle slopes small. All grids start in the southwest.
function pack(bounds,width,height,step,heights) {
  const block=Buffer.alloc(width*height*2);
  let last=0,max=0;
  for(let i=0;i<heights.length;i++) {
    const h=Math.round(Math.max(0,heights[i])/step);
    if(!Number.isFinite(h) || h>15000/step) throw Error('Bad elevation at '+i);
    block.writeInt16LE(h-last,2*i);
    max=Math.max(h,max);
    last=h;
  }
  metadata.push({bounds,width,height,step});
  blocks.push(block);
  console.log(bounds,width,height,'highest sample',max*step);
}

async function worldGrid() {
  const size=2048, src=new Float32Array(size*size);
  for(let y=0;y<8;y++) for(let x=0;x<8;x++) {
    const {width,height,data}=PNG.sync.read(await tile(3,x,y));
    if(width!==256 || height!==256) throw Error('Unexpected Terrarium dimensions');
    for(let j=0,k=0;j<256;j++) for(let i=0;i<256;i++,k+=4)
      src[(256*y+j)*size+256*x+i]=data[k]*256+data[k+1]+data[k+2]/256-32768;
  }
  // Resample Mercator pixel centres onto a geographic grid, closing the
  // antimeridian and fading the two unsupported polar caps to sea level.
  const w=size+1,h=size/2+1, values=new Float32Array(w*h);
  for(let j=1;j<h-1;j++) {
    const lat=(j/(h-1)-.5)*Math.PI;
    const y=(.5-Math.asinh(Math.tan(lat))/(2*Math.PI))*size-.5;
    if(y<0 || y>=size-1) continue;
    const row=Math.floor(y), f=y-row, fade=Math.min(1,y/64,(size-1-y)/64);
    for(let i=0;i<w;i++) {
      const p=row*size+(i+size-1)%size,q=row*size+i%size;
      values[j*w+i]=.5*fade*((src[p]+src[q])*(1-f)+(src[p+size]+src[q+size])*f);
    }
  }
  pack([-180,-90,180,90],w,h,4,values);
}

// Decode quantized-mesh 1.0 zigzag delta coordinates and high-water-mark
// indices, then rasterize each triangle by barycentric interpolation.
function rasterize(data,cols,rows,put) {
  const lo=data.readFloatLE(24),hi=data.readFloatLE(28),n=data.readUInt32LE(88);
  if(n>=65536) throw Error('Expected 16-bit quantized-mesh indices');
  let pos=92,high=0;
  function vector(scale,origin=0) {
    let sum=0;
    return Float64Array.from({length:n},()=>{
      const d=data.readUInt16LE(pos);pos+=2;
      sum+=(d>>>1)^-(d&1);
      return origin+sum*scale/32767;
    });
  }
  function index() {
    const code=data.readUInt16LE(pos);pos+=2;
    if(code===0) return high++;
    return high-code;
  }
  const x=vector(cols),y=vector(rows),h=vector(hi-lo,lo);
  const count=data.readUInt32LE(pos);pos+=4;
  for(let t=0;t<count;t++) {
    const a=index(),b=index(),c=index();
    const dx=x[b]-x[a],dy=y[b]-y[a],ex=x[c]-x[a],ey=y[c]-y[a];
    const det=dx*ey-dy*ex;
    if(!det) continue;
    const endX=Math.max(x[a],x[b],x[c]),endY=Math.max(y[a],y[b],y[c]);
    for(let j=Math.ceil(Math.min(y[a],y[b],y[c]));j<=endY;j++)
      for(let i=Math.ceil(Math.min(x[a],x[b],x[c]));i<=endX;i++) {
        const u=((i-x[a])*ey-(j-y[a])*ex)/det,v=((j-y[a])*dx-(i-x[a])*dy)/det;
        if(u>=-1e-7 && v>=-1e-7 && u+v<=1.0000001)
          put(i,j,h[a]+u*(h[b]-h[a])+v*(h[c]-h[a]));
      }
  }
}

async function swissGrid(z,x0,y0,nx,ny,cols,rows) {
  const w=nx*cols+1,h=ny*rows+1,scale=180/2**z;
  const values=new Float32Array(w*h).fill(NaN);
  for(let y=0;y<ny;y++) for(let x=0;x<nx;x++)
    rasterize(await tile(z,x0+x,y0+y),cols,rows,(i,j,v)=>{values[(y*rows+j)*w+x*cols+i]=v;});
  pack([x0*scale-180,y0*scale-90,(x0+nx)*scale-180,(y0+ny)*scale-90],w,h,1,values);
}

(async()=>{
  await worldGrid();
  await swissGrid(9,528,385,15,8,112,160);
  await swissGrid(11,2136,1551,6,5,128,192);
  await swissGrid(12,4289,3125,3,3,128,192);
  const header=Buffer.from('JXT1'+JSON.stringify(metadata)+'\n');
  fs.writeFileSync(out,zlib.gzipSync(Buffer.concat([header,...blocks]),{level:9}));
})().catch(error=>{console.error(error);process.exitCode=1;});
