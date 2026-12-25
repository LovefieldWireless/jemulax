// node tools/generate_swiss_buildings.cjs _project/swiss-index
// Build a compact availability index from the public swisstopo 3D Tiles
// manifests. No building geometry is downloaded by this tool.
'use strict';
const fs=require('node:fs'),path=require('node:path'),{gzipSync}=require('node:zlib');
const cache=process.argv[2];
if(!cache) throw Error('Specify a temporary directory for the source manifests');
const release='20261116';
const base='https://3d.geo.admin.ch/ch.swisstopo.swissbuildings3d.3d/v1/'+release+'/';
async function manifest(name) {
  const file=path.join(cache,name);
  if(!fs.existsSync(file)) {
    const response=await fetch(base+name,{signal:AbortSignal.timeout(60000)});
    if(!response.ok) throw Error(name+' returned '+response.status);
    const data=await response.text();
    JSON.parse(data);
    fs.mkdirSync(path.dirname(file),{recursive:true});
    fs.writeFileSync(file,data);
  }
  return JSON.parse(fs.readFileSync(file,'utf8')).root;
}

async function build() {
  const catalog=await manifest('tileset.json'),groups=[],maps=[];
  for(const child of catalog.children) {
    const dir=child.content.uri.split('/')[0];
    if(!/^sb[23]_0$/.test(dir)) throw Error('Unexpected source '+dir);
    const root=await manifest(dir+'/tileset.json');
    const bounds=root.boundingVolume.region.slice(0,4);
    const files=new Set(),levels=new Map();
    function scan(tile) {
      const uri=tile.content?.uri;
      if(uri && /^tileset\d+\.json$/.test(uri)) files.add(uri);
      else if(uri) {
        const match=/^(\d+)\/(\d+)\/(\d+)\.b3dm$/.exec(uri);
        if(!match) throw Error('Unexpected content '+uri);
        const [z,x,y]=match.slice(1).map(Number),size=2**z;
        if(z>12 || x>=size || y>=size) throw Error('Invalid grid '+uri);
        // Geographic quadtree with its origin in the southwest.
        const region=tile.boundingVolume.region;
        const [west,south,east,north]=bounds;
        if(Math.abs((region[0]-west)/(east-west)*size-x)>.001 ||
           Math.abs((region[1]-south)/(north-south)*size-y)>.001) throw Error('Unexpected grid '+uri);
        if(!levels.has(z)) levels.set(z,{bits:Buffer.alloc(Math.ceil(size*size/8)),count:0});
        const entry=levels.get(z),i=y*size+x;
        entry.bits[i>>3]|=1<<(i&7);
        entry.count++;
      }
      tile.children?.forEach(scan);
    }
    scan(root);
    for(const file of files) scan(await manifest(dir+'/'+file));
    for(const [z,{bits,count}] of levels) {
      console.log(dir,z,count,'tiles');
      groups.push({dir,z,bounds,count});
      maps.push(bits);
    }
  }
  if(groups.length!==2) throw Error('Incomplete national catalogue');
  const output=gzipSync(Buffer.concat([Buffer.from(JSON.stringify({release,groups})+'\n'),...maps]),{level:9});
  fs.writeFileSync(path.resolve(__dirname,'../simulator/engine/webui/earth/swiss-buildings.gz'),output);
  console.log(output.length,'compressed bytes');
}
build().catch(error=>{console.error(error);process.exitCode=1;});
