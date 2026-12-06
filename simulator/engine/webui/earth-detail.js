// One global Earth image, loaded once. No moving imagery patches or globe workers.
function createDetailedEarth(viewer,C) {
  const scene=viewer.scene,ellipsoid=C.Ellipsoid.WGS84;
  const state={ready:false,loading:false,loaded:0,requests:0,error:null,extent:null,width:0,height:0};
  const cache=new Map();
  let current,lastKey='',busy=false,lastCheck=0,retryAfter=0;
  scene.frameState.creditDisplay.addStaticCredit(new C.Credit('Imagery: Esri, Maxar, Earthstar Geographics, and the GIS User Community; fallback: NASA/Goddard',false));

  function mesh(data) {
    const bounds=data.bounds;
    // <=0.25 degree cells keep this mesh above the coarser fallback globe.
    const columns=Math.min(512,Math.max(8,Math.ceil((bounds.east-bounds.west)/.25)));
    const rows=Math.min(256,Math.max(8,Math.ceil((bounds.north-bounds.south)/.25)));
    const positions=[],normals=[],st=[],indices=[];
    for(let row=0;row<=rows;row++) for(let column=0;column<=columns;column++) {
      const longitude=bounds.west+(bounds.east-bounds.west)*column/columns;
      const latitude=bounds.south+(bounds.north-bounds.south)*row/rows;
      const point=C.Cartesian3.fromDegrees(longitude,latitude,.1,ellipsoid);
      const normal=ellipsoid.geodeticSurfaceNormal(point,new C.Cartesian3());
      positions.push(point.x,point.y,point.z);normals.push(normal.x,normal.y,normal.z);st.push(column/columns,row/rows);
    }
    for(let row=0;row<rows;row++) for(let column=0;column<columns;column++) {
      const a=row*(columns+1)+column,b=a+1,c=a+columns+1,d=c+1;
      indices.push(a,b,d,a,d,c);
    }
    const geometry=new C.Geometry({attributes:{
      position:new C.GeometryAttribute({componentDatatype:C.ComponentDatatype.DOUBLE,componentsPerAttribute:3,values:new Float64Array(positions)}),
      normal:new C.GeometryAttribute({componentDatatype:C.ComponentDatatype.FLOAT,componentsPerAttribute:3,values:new Float32Array(normals)}),
      st:new C.GeometryAttribute({componentDatatype:C.ComponentDatatype.FLOAT,componentsPerAttribute:2,values:new Float32Array(st)})},
      indices:positions.length/3>65535 ? new Uint32Array(indices) : new Uint16Array(indices),
      primitiveType:C.PrimitiveType.TRIANGLES,boundingSphere:C.BoundingSphere.fromVertices(positions)});
    return new C.Primitive({geometryInstances:new C.GeometryInstance({geometry}),
      appearance:new C.MaterialAppearance({material:C.Material.fromType('Image',{image:data.image}),flat:true,closed:true,translucent:false}),asynchronous:false});
  }

  function regions() {
    // One fixed texture for the entire orbit: no camera-following patch swaps.
    return [{west:-180,east:180,south:-90,north:90}];
  }

  async function load(bounds) {
    const width=4096,height=2048;
    const key=JSON.stringify([bounds,width,height]);
    if(cache.has(key)) return cache.get(key);
    const query=new URLSearchParams({bbox:[bounds.west,bounds.south,bounds.east,bounds.north].join(','),bboxSR:'4326',imageSR:'4326',
      size:width+','+height,format:'jpg',f:'json'});
    state.requests++;
    const response=await fetch('https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/export?'+query);
    if(!response.ok) throw new Error('Imagery request failed: '+response.status);
    const result=await response.json();
    if(result.error || !result.href || !result.extent) throw new Error(result.error?.message||'Invalid imagery response');
    const imageUrl=new URL(result.href);imageUrl.protocol='https:';
    const image=await C.Resource.fetchImage({url:imageUrl.href,preferImageBitmap:false});
    const extent=result.extent;
    const actual={west:extent.xmin,east:extent.xmax,south:extent.ymin,north:extent.ymax};
    if(!Object.values(actual).every(Number.isFinite)) throw new Error('Invalid imagery extent');
    const data={bounds:actual,image,width:result.width,height:result.height};
    cache.set(key,data);if(cache.size>4) cache.delete(cache.keys().next().value);
    return data;
  }

  scene.postRender.addEventListener(()=>{
    const now=performance.now();
    if(busy || now-lastCheck<1500 || now<retryAfter) return;
    lastCheck=now;
    const wanted=regions();if(!wanted.length) return;
    const key=JSON.stringify(wanted);
    if(key===lastKey) return;
    busy=true;state.loading=true;
    Promise.all(wanted.map(load)).then(images=>{
      const replacement=scene.primitives.add(new C.PrimitiveCollection());
      for(const data of images) replacement.add(mesh(data));
      if(current) scene.primitives.remove(current);
      current=replacement;lastKey=key;
      state.ready=true;state.error=null;state.loaded+=images.length;
      state.extent=images[0].bounds;state.width=images[0].width;state.height=images[0].height;
      scene.requestRender();
    }).catch(problem=>{
      // Retain the visible imagery/fallback and keep playback working during outages.
      state.error=problem.message;retryAfter=performance.now()+15000;
    }).finally(()=>{busy=false;state.loading=false;});
  });
  return state;
}
