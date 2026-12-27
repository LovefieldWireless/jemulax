// node tools/generate_swiss_layers.cjs _project/swiss-layers
// Compress the public swisstopo manifests, retaining their content addresses.
// The three repeated tree models are tiny once the textures are left out.
'use strict';
const fs=require('node:fs'),path=require('node:path'),{gzipSync}=require('node:zlib');
const cache=process.argv[2];
if(!cache) throw Error('Specify a directory for source manifests');
const earth=path.resolve(__dirname,'../simulator/engine/webui/earth');
const revision={vegetation:'v1/20250728',swisstlm3d:'v1/20260520',swissnames3d:'v2/20260817'};
async function read(layer,file) {
  if(!/^[\w.-]+$/.test(file)) throw Error('Unexpected manifest path '+file);
  const dest=path.join(cache,layer,revision[layer],file);
  if(!fs.existsSync(dest)) {
    const url='https://3d.geo.admin.ch/ch.swisstopo.'+layer+'.3d/'+revision[layer]+'/'+file;
    const response=await fetch(url,{signal:AbortSignal.timeout(60000)});
    if(!response.ok) throw Error(url+' returned '+response.status);
    const data=Buffer.from(await response.arrayBuffer());
    if(file.endsWith('.json')) JSON.parse(data);
    fs.mkdirSync(path.dirname(dest),{recursive:true});
    fs.writeFileSync(dest,data);
  }
  return fs.readFileSync(dest);
}

async function catalogue(layer) {
  const files=new Set(['tileset.json']),regions=[],masks=new Map();
  let bounds,count=0;
  function visit(tile) {
    const uri=tile.content?.uri;
    if(uri?.endsWith('.json')) files.add(uri);
    else if(uri) {
      const r=tile.boundingVolume.region;
      if(!r || !/^[\w/.-]+$/.test(uri) || uri.includes('..')) throw Error(uri);
      if(layer==='vegetation') {
        const match=/^(\d+)\/(\d+)\/(\d+)\.i3dm$/.exec(uri);
        if(!match) throw Error(uri);
        const [z,x,y]=match.slice(1).map(Number),n=2**z;
        if(z>12 || x>=n || y>=n || [x,y].some((v,i)=>
            Math.abs((r[i]-bounds[i])*n/(bounds[i+2]-bounds[i])-v)>.001)) throw Error('Grid mismatch '+uri);
        if(!masks.has(z)) masks.set(z,Buffer.alloc(Math.ceil(n*n/8)));
        const index=y*n+x;
        masks.get(z)[index>>3]|=1<<(index&7);
      } else {
        // Infrastructure uses irregular regions. Names can have several
        // different detail tiers covering the same region.
        regions.push([uri,...r.slice(0,4).map(a=>Math.round(a*180/Math.PI*1e6))]);
      }
      count++;
    }
    tile.children?.forEach(visit);
  }
  for(const file of files) {
    const {root}=JSON.parse(await read(layer,file));
    bounds??=root.boundingVolume.region.slice(0,4);
    visit(root);
  }
  console.log(layer,count,'tiles',files.size,'manifests',Array.from(masks.keys()));
  if(!count) throw Error('Empty catalogue '+layer);
  return {bounds,regions,masks};
}

async function treeModel(d,i) {
  const b=await read('vegetation','Tree-'+i+'.glb');
  const size=b.readUInt32LE(12),model=JSON.parse(b.toString('utf8',20,20+size));
  return model.meshes.map(({primitives})=>{
    const ext=primitives[0].extensions.KHR_draco_mesh_compression;
    const view=model.bufferViews[ext.bufferView],offset=28+size+(view.byteOffset||0);
    const decoder=new d.Decoder(),mesh=new d.Mesh(),points=new d.DracoFloat32Array(),face=new d.DracoInt32Array();
    try {
      const status=decoder.DecodeArrayToMesh(new Int8Array(b.buffer,b.byteOffset+offset,view.byteLength),view.byteLength,mesh);
      if(!status.ok()) throw Error(status.error_msg());
      decoder.GetAttributeFloatForAllPoints(mesh,decoder.GetAttributeByUniqueId(mesh,ext.attributes.POSITION),points);
      const result=[];
      for(let j=0;j<mesh.num_faces();j++) {
        decoder.GetFaceFromMesh(mesh,j,face);
        for(let k=0;k<3;k++) for(let a=0;a<3;a++)
          result.push(Number(points.GetValue(face.GetValue(k)*3+a).toFixed(6)));
      }
      return result;
    } finally {
      for(const obj of [points,face,mesh,decoder]) d.destroy(obj);
    }
  });
}

(async()=>{
  const infrastructure=(await catalogue('swisstlm3d')).regions;
  const names=(await catalogue('swissnames3d')).regions;
  const draco=await require(path.join(earth,'draco_decoder_nodejs.js'))({wasmBinary:fs.readFileSync(path.join(earth,'draco_decoder.wasm'))});
  const models=[];
  for(let i=1;i<=3;i++) models.push(await treeModel(draco,i));
  const {bounds,masks}=await catalogue('vegetation');
  const header={revision,infrastructure,names,models,bounds,levels:Array.from(masks.keys())};
  const data=gzipSync(Buffer.concat([Buffer.from(JSON.stringify(header)+'\n'),...masks.values()]),{level:9});
  fs.writeFileSync(path.join(earth,'swiss-layers.gz'),data);
  console.log(data.length,'compressed bytes');
})().catch(error=>{console.error(error);process.exitCode=1;});
