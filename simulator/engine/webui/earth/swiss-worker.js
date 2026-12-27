// Runs inside a dedicated worker. Geometry helpers and the Draco distribution
// are bundled in the export so a saved B3DM tile can be decoded offline.
let decoderModule;
function decodeSwissMesh(draco,buffer,attributes) {
  const decoder=new draco.Decoder(),mesh=new draco.Mesh();
  try {
    const status=decoder.DecodeArrayToMesh(buffer,buffer.byteLength,mesh);
    if(!status.ok()) throw Error(status.error_msg());
    const count=mesh.num_points(),indices=mesh.num_faces()*3;
    if(count>2000000 || indices>6000000) throw Error('Oversized building mesh');
    const size=Math.max(indices,count*3)*4;
    const ptr=draco._malloc(size);
    try {
      function read(id,n) {
        const attr=decoder.GetAttributeByUniqueId(mesh,id);
        if(!attr?.ptr || attr.num_components()!==n ||
            !decoder.GetAttributeDataArrayForAllPoints(mesh,attr,draco.DT_FLOAT32,count*n*4,ptr))
          throw Error('Invalid building vertex data');
        return new Float32Array(draco.HEAPF32.buffer,ptr,count*n).slice();
      }
      const xyz=read(attributes.POSITION,3),ids=read(attributes._BATCHID,1);
      if(!decoder.GetTrianglesUInt32Array(mesh,indices*4,ptr)) throw Error('Invalid building faces');
      const faces=new Uint32Array(draco.HEAPU32.buffer,ptr,indices).slice();
      return {xyz,ids,faces};
    } finally {
      draco._free(ptr);
    }
  } finally {
    draco.destroy(mesh);
    draco.destroy(decoder);
  }
}

// Convert glTF Y-up into Earth-fixed coordinates, then into the tile's
// east/north/up frame. The absolute translation stays in double precision.
function swissTransform(node,center,origin,basis) {
  const [x,y,z,w]=node.rotation,[tx,ty,tz]=node.translation;
  const local=v=>basis.map(axis=>dot(v,axis));
  const offset=local(add(sub(center,origin),[tx,-tz,ty]));
  const columns=IDENTITY.map(([a,b,c])=>{
    const i=2*(y*c-z*b),j=2*(z*a-x*c),k=2*(x*b-y*a);
    return local([a+w*i+y*k-z*j,-c-w*k-x*j+y*i,b+w*j+z*i-x*k]);
  });
  return xyz=>{
    for(let i=0;i<xyz.length;i+=3) {
      const a=xyz[i],b=xyz[i+1],c=xyz[i+2];
      for(let k=0;k<3;k++) xyz[i+k]=offset[k]+columns[0][k]*a+columns[1][k]*b+columns[2][k]*c;
    }
  };
}

function decodeSwissTile(draco,raw,infrastructure=false) {
  const view=new DataView(raw),decoder=new TextDecoder();
  const uint=i=>view.getUint32(i,true);
  const json=(offset,length)=>JSON.parse(decoder.decode(new Uint8Array(raw,offset,length)));
  if(uint(0)!==0x6d643362 || uint(4)!==1 || uint(8)!==raw.byteLength) throw Error('Invalid B3DM');
  const {RTC_CENTER:center,BATCH_LENGTH:count}=json(28,uint(12));
  const offset=28+uint(12)+uint(16),batch=json(offset,uint(20)),glb=offset+uint(20)+uint(24);
  if(uint(glb)!==0x46546c67 || uint(glb+4)!==2 || !count || count!==batch.Latitude.length)
    throw Error('Invalid swissBUILDINGS3D tile');
  const model=json(glb+20,uint(glb+12)),binary=glb+28+uint(glb+12);
  const origin=mapFrame(center).point,basis=enu(origin);
  const roof=new Float64Array(count).fill(-Infinity),sizes=new Uint32Array(count);
  const meshes=[];
  let total=0;
  for(const node of model.nodes) {
    if(!node.rotation || !node.translation || node.scale || node.children) throw Error('Unsupported building node');
    const transform=swissTransform(node,center,origin,basis);
    for(const primitive of model.meshes[node.mesh].primitives) {
      const ext=primitive.extensions.KHR_draco_mesh_compression;
      const data=model.bufferViews[ext.bufferView];
      const mesh=decodeSwissMesh(draco,new Int8Array(raw,binary+(data.byteOffset||0),data.byteLength),ext.attributes);
      const {xyz,ids,faces}=mesh;
      transform(xyz);
      // Draco quantizes batch IDs as floating-point attributes.
      for(let i=0;i<ids.length;i++) ids[i]=Math.round(ids[i]);
      total+=faces.length*3;
      if(total>12000000) throw Error('Oversized building tile');
      for(const index of faces) {
        const id=ids[index];
        if(!Number.isInteger(id) || id<0 || id>=count) throw Error('Invalid building batch');
        sizes[id]+=3;
        roof[id]=Math.max(roof[id],xyz[3*index+2]);
      }
      meshes.push(mesh);
    }
  }

  // Group faces by building and put each base at zero. The main thread can
  // raise the entire building whenever finer elevation samples arrive.
  const parts=[],vertices=new Float32Array(total),cursor=new Uint32Array(count);
  let end=0;
  for(let id=0;id<count;id++) {
    if(!sizes[id]) continue;
    // swissTLM3D uses radians. Its bridges and cables must retain their
    // surveyed elevations, including the clearance over the ground.
    const scale=infrastructure?1/DEG:1;
    const longitude=batch.Longitude[id]*scale,latitude=batch.Latitude[id]*scale;
    const height=infrastructure?0:Number(batch.GESAMTHOEHE?.[id] || batch.Height[id]);
    if(!Number.isFinite(longitude+latitude+height+roof[id])) throw Error('Invalid building metadata');
    roof[id]=infrastructure?0:roof[id]-height;
    cursor[id]=end;
    end+=sizes[id];
    parts.push({longitude,latitude,end});
  }
  for(const {xyz,ids,faces} of meshes) for(const index of faces) {
    const id=ids[index],k=cursor[id],i=index*3;
    vertices[k]=xyz[i];
    vertices[k+1]=xyz[i+1];
    vertices[k+2]=xyz[i+2]-roof[id];
    cursor[id]+=3;
  }
  return {origin,basis,parts,vertices,swiss:true};
}

self.onmessage=async event=>{
  const {id,raw,wasmBinary,infrastructure}=event.data;
  try {
    decoderModule??=DracoDecoderModule({wasmBinary});
    const tile=decodeSwissTile(await decoderModule,raw,infrastructure);
    self.postMessage({id,tile},[tile.vertices.buffer]);
  } catch(error) {
    self.postMessage({id,error:error.message});
  }
};
