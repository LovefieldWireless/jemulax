// Draw the WGS84 surface below the height grid. Both passes share depth
// with the 3D scene, from metre-scale local meshes to the far limb.
const globeVertex=`#version 300 es
out vec2 screen;
void main(){
  screen=vec2(gl_VertexID==1 ? 3.0 : -1.0, gl_VertexID==2 ? 3.0 : -1.0);
  gl_Position=vec4(screen,0.,1.);
}`;

// Alternate geometry pass uses the same imagery, lighting and logarithmic
// depth as the analytic ocean and flat-globe fallback.
const reliefVertex=`#version 300 es
layout(location=0) in vec3 position;
layout(location=1) in vec3 geographic;
uniform mat3 camera;
uniform vec3 offset;
uniform vec2 extent;
out vec3 eye,geo;
void main(){
  eye=position+offset;
  geo=geographic;
  vec3 p=eye*camera;
  gl_Position=vec4(p.xy/extent,0.,p.z);
}`;

const globeFragment=`#version 300 es
precision highp float;
#ifdef RELIEF
in vec3 eye,geo;
#else
in vec2 screen;
#endif
out vec4 color;
uniform sampler2D earth, lights, detail, campus, swiss, alps;
uniform vec4 tiles;
uniform mat3 tangent;
uniform vec3 localEye, reference, tileUV, campusUV;
uniform mat3 camera;
uniform vec3 origin, sun;
uniform vec2 extent, rotation;
uniform float surface, air;
const float pi=3.14159265359;
const float stretch=1.00336408982;
const float radius=6378137.;

// Project a short displacement instead of rounding the global latitude and
// longitude in each fragment. Normalizing WGS84's ellipsoid gradient gives
// geodetic latitude. Express that gradient in the reference ENU basis, then
// expand Mercator longitude and northing through second order about the origin.
vec2 mapOffset(vec3 delta){
  vec3 p=(delta*vec3(1.,1.,stretch*stretch))*tangent;
  vec2 d=p.xy/((reference.x+p.z)*reference.z);
  return radius*(d+reference.y*vec2(d.x*d.y,.5*(d.y*d.y-d.x*d.x)));
}

bool inside(vec2 uv) {
  return all(greaterThan(uv,vec2(0))) && all(lessThan(uv,vec2(1)));
}

float hash(vec3 p){
  p=fract(p*vec3(.1031,.1030,.0973));
  p+=dot(p,p.yxz+33.33);
  return fract((p.x+p.y)*p.z);
}
vec3 sky(vec3 ray){
  vec3 dir=vec3(mat2(rotation,vec2(-rotation.y,rotation.x))*ray.xy,ray.z);
  vec3 bg=vec3(.008,.017,.039)+vec3(.01,.018,.029)*(1.-abs(dir.z));
  vec3 grid=dir*330.;
  float power=hash(floor(grid));
  if(power>.941){
    vec3 d=fract(grid)-.5;
    float brightness=pow((power-.941)/.059,3.);
    bg+=mix(vec3(.57,.76,1.),vec3(1.,.86,.7),hash(floor(grid)+31.))
      *exp(-dot(d,d)*mix(75.,13.,brightness))*(.25+brightness);
  }
  float angle=length(ray-sun);
  bg+=vec3(1.,.67,.31)*(.095/(1.+angle*18.)+1.45*exp(-angle*104.));
  return mix(bg,vec3(1.,1.,.96),1.-smoothstep(.0043,.0049,angle));
}
void main(){
#ifdef RELIEF
  float t=length(eye)/radius;
  vec3 ray=normalize(eye),v=ray*vec3(1.,1.,stretch);
  float lon=radians(geo.x),lat=radians(geo.y);
  vec3 normal=normalize((origin+t*v)*vec3(1.,1.,stretch));
#else
  vec3 ray=normalize(camera*vec3(screen*extent,1.));
  vec3 v=ray*vec3(1.,1.,stretch);
  float a=dot(v,v), b=dot(origin,v), disc=b*b-a*surface;
  if(disc<0. || b>=0.){
    vec3 bg=sky(ray);
    float altitude=max(0.,sqrt(max(0.,1.-disc/a))-1.);
    float light=smoothstep(-.33,.4,dot(normalize(origin-v*b/a),sun));
    float rim=exp(-altitude*153.)*smoothstep(0.,.02,-b);
    bg+=air*vec3(.13,.48,1.)*rim*(.24+.85*light);
    // Inside the atmosphere the illuminated sky fills the view above the
    // ridgeline. Fade to the orbital limb and stars as the camera ascends.
    float low=1.-smoothstep(.0015,.008,length(origin)-1.);
    float elevation=max(0.,dot(normalize(origin),ray));
    float sunHeight=dot(normalize(origin),sun);
    vec3 daylightSky=mix(vec3(.76,.85,.94),vec3(.12,.38,.72),1.-exp(-2.6*elevation));
    daylightSky+=vec3(1.,.91,.72)*(.32*exp(-5.*length(ray-sun))+1.-smoothstep(.004,.005,length(ray-sun)));
    daylightSky=mix(daylightSky,vec3(.95,.48,.22),.65*exp(-abs(sunHeight)*17.-elevation*5.));
    bg=mix(bg,daylightSky,air*low*smoothstep(-.12,.12,sunHeight));
    color=vec4(bg,1.);
    gl_FragDepth=1.;
    return;
  }
  // Equivalent to (-b-sqrt(disc))/a without cancellation near the ground.
  float t=surface/(-b+sqrt(disc));
  vec3 normal=normalize((origin+t*v)*vec3(1.,1.,stretch));
  float lon=atan(normal.y,normal.x), lat=asin(clamp(normal.z,-1.,1.));
#endif
  vec2 uv=vec2(.5+lon/(2.*pi),.5-lat/pi);
  vec3 base=texture(earth,uv).rgb;
  vec3 cities=texture(lights,uv).rgb;
  vec3 delta=localEye+radius*t*ray;
#ifdef RELIEF
  // mapOffset expects a point on the ellipsoid. Remove the vertex height
  // along the local vertical before evaluating the ellipsoid gradient.
  delta-=geo.z*normal;
  vec2 lonLat=geo.xy;
#else
  vec2 lonLat=degrees(vec2(lon,lat));
#endif
  // Both local photos come from north-up WMS requests in EPSG:4326.
  vec2 region=(lonLat-vec2(5.8,48.05))/vec2(5.,-2.35);
  vec2 peak=(lonLat-vec2(7.78,46.70))/vec2(.436,-.30);
  if(inside(region)){
    vec2 edge=min(region,1.-region);
    base=mix(base,texture(swiss,region).rgb,smoothstep(0.,.045,min(edge.x,edge.y)));
  }
  if(inside(peak)){
    vec2 edge=min(peak,1.-peak);
    base=mix(base,texture(alps,peak).rgb,smoothstep(0.,.08,min(edge.x,edge.y)));
  }
  bool nearby=reference.z>.08 && length(delta)<10000.*reference.z;
  vec2 offset=nearby ? mapOffset(delta)*vec2(1.,-1.) : vec2(0.);
  if(tiles.z>0.){
    vec2 tile=nearby ? tileUV.xy+offset*tileUV.z :
      (vec2(uv.x,.5-asinh(tan(lat))/(2.*pi))*tiles.z-tiles.xy)/tiles.w;
    if(tile.x<-.5) tile.x+=tiles.z/tiles.w;
    if(tile.x>1.5) tile.x-=tiles.z/tiles.w;
    if(inside(tile)){
      vec4 texel=texture(detail,tile);
      vec2 edge=min(tile,1.-tile);
      base=mix(base,texel.rgb,texel.a*smoothstep(0.,.11,min(edge.x,edge.y)));
    }
  }
  if(nearby && campusUV.z>0.){
    vec2 photo=campusUV.xy+offset*campusUV.z;
    if(inside(photo)) base=texture(campus,photo).rgb;
  }
  float solar=dot(normal,sun);
#ifdef RELIEF
  // The derivatives use camera-relative coordinates so nearby rock faces
  // retain their shape. Keep direct lighting neutral on level sites.
  vec3 face=normalize(cross(dFdx(eye),dFdy(eye)));
  float slopeLight=dot(face,sun)-solar;
  base*=clamp(1.+.74*slopeLight,.48,1.34);
#endif
  float daylight=smoothstep(-.115,.14,solar);
  float grazing=1.-clamp(dot(normal,-ray),0.,1.);
  float low=1.-smoothstep(.0015,.008,length(origin)-1.);
  float optical=air*(1.-low)*pow(grazing,3.)*smoothstep(.0002,.04,t);
  float ocean=smoothstep(.025,.18,base.b-base.r);
  vec3 day=base*(.69+.45*sqrt(max(0.,solar)))+ocean*vec3(.005,.05,.105);
  day+=vec3(.98,.8,.55)*ocean*.34*pow(max(0.,dot(reflect(ray,normal),sun)),90.);
  vec3 night=vec3(.005,.012,.03)+base*vec3(.085,.10,.14)+cities*vec3(1.14,1.03,.99);
  vec3 lit=mix(night,day,daylight);
  lit+=air*vec3(.145,.062,.027)*exp(-abs(solar)*24.);
  lit=mix(lit,vec3(.17,.49,.94),optical*(.24+.64*daylight));
  lit+=optical*optical*vec3(.31,.38,.46)*daylight;
  // Aerial perspective separates successive ridges even below the limb.
  float mist=air*low*(1.-exp(-max(0.,t*radius-2000.)/79000.));
  lit=mix(lit,vec3(.74,.84,.93)*(.04+.96*daylight),mist);
  color=vec4(lit,1.);
  gl_FragDepth=log2(1.+radius*t*dot(ray,camera[2]))/27.;
}`;

const sceneVertex=`#version 300 es
layout(location=0) in vec3 position;
layout(location=1) in vec3 rgb;
layout(location=2) in vec4 placement;
uniform bool instanced;
uniform mat3 camera, basis;
uniform vec3 offset;
uniform vec2 extent;
uniform float size;
out vec3 tint, eye;
void main(){
  vec3 point=instanced ? position*placement.w+placement.xyz : position;
  eye=basis*point+offset;
  vec3 p=eye*camera;
  tint=instanced ? rgb*(.83+.33*fract(dot(placement.xy,vec2(.13,.17)))) : rgb;
  gl_Position=vec4(p.xy/extent,0.,p.z);
  gl_PointSize=size;
}`;

const sceneFragment=`#version 300 es
precision highp float;
in vec3 tint, eye;
out vec4 color;
uniform float alpha;
uniform int mode;
uniform vec3 sun, up;
void main(){
  vec3 c=tint;
  if(mode==1 || mode==2 || mode==4){
    vec3 n=normalize(cross(dFdx(eye),dFdy(eye)));
    float facing=dot(n,up);
    if(mode==2) c=mix(vec3(.77,.81,.84),vec3(.42,.55,.64),smoothstep(.1,.5,facing));
    c*=.63+.39*max(0.,dot(n,sun))+.16*facing;
    c+=.19*pow(max(0.,dot(reflect(normalize(eye),n),sun)),18.);
  }
  if(mode==3 && length(gl_PointCoord-.5)>.5) discard;
  color=vec4(c,alpha);
  gl_FragDepth=log2(1.+1./gl_FragCoord.w)/27.;
}`;

// Optional opt-in Esri detail, sampled in the globe shader over the NASA base.
// Keep requests bounded when scrubbing time or following a fast-moving target.
function imagery(gl,redraw,cache) {
  const pixels=6*256;
  const atlas=document.createElement('canvas');
  atlas.width=atlas.height=pixels;
  const ctx=atlas.getContext('2d');
  let tiles=[0,0,0,0], dirty=false;
  gl.activeTexture(gl.TEXTURE1);
  gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
  gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
  gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,atlas);
  function clear() {
    tiles=[0,0,0,0];
    redraw();
  }
  async function load({area,progressive,report,request,signal}) {
    const {x,y,n,width}=area;
    let first=true;
    function show() {
      tiles=[x,y,n,width];
      dirty=true;
      redraw();
    }
    const {count,total}=await request(area,(image,i,j)=>{
      if(first) ctx.clearRect(0,0,pixels,pixels);
      first=false;
      ctx.drawImage(image,256*i,256*j);
      if(progressive) show();
    });
    if(signal.aborted) return;
    if(!count) clear();
    else show();
    report(!count?'Offline imagery':count<total?'Partial imagery':'');
  }
  const update=tileLayer(cache,false,load,clear);
  return (point,range,state)=>{
    update(point,range,state);
    if(dirty) {
      gl.activeTexture(gl.TEXTURE1);
      gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,gl.RGBA,gl.UNSIGNED_BYTE,atlas);
      dirty=false;
    }
    return tiles;
  };
}

async function renderer(canvas,redraw,photo,terrain,cache) {
  const gl=canvas.getContext('webgl2',{alpha:false,antialias:true});
  if(!gl) throw Error('This viewer needs WebGL 2. Enable hardware acceleration in your browser.');
  const program=(vertex,fragment)=>{
    const id=gl.createProgram();
    for(const [type,src] of [[gl.VERTEX_SHADER,vertex],[gl.FRAGMENT_SHADER,fragment]]) {
      const shader=gl.createShader(type);
      gl.shaderSource(shader,src);
      gl.compileShader(shader);
      if(!gl.getShaderParameter(shader,gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(shader));
      gl.attachShader(id,shader);
    }
    gl.linkProgram(id);
    if(!gl.getProgramParameter(id,gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(id));
    const result={id};
    for(let i=0;i<gl.getProgramParameter(id,gl.ACTIVE_UNIFORMS);i++) {
      const {name}=gl.getActiveUniform(id,i);
      result[name]=gl.getUniformLocation(id,name);
    }
    return result;
  };
  const globe=program(globeVertex,globeFragment), scene=program(sceneVertex,sceneFragment);
  const relief=program(reliefVertex,globeFragment.replace('precision highp float;','#define RELIEF\nprecision highp float;'));
  const land=gl.createBuffer(), elements=gl.createBuffer();
  let focus,triangles=0,revision=-1;
  function drawRelief(camera,state) {
    const local=camera.local && state.range<350000;
    const target=local ? camera.center : null;
    gl.bindBuffer(gl.ARRAY_BUFFER,land);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,elements);
    if(revision!==terrain.revision || (!!target!==!!focus) || (target && lengthOf(sub(target,focus))>650)) {
      revision=terrain.revision;
      const grid=terrainGrid(terrain,target);
      gl.bufferData(gl.ARRAY_BUFFER,grid.vertices,gl.STATIC_DRAW);
      gl.bufferData(gl.ELEMENT_ARRAY_BUFFER,grid.indices,gl.STATIC_DRAW);
      triangles=grid.indices.length;
      focus=target;
    }
    gl.uniform3fv(relief.offset,sub(focus||ZERO,eye));
    gl.enableVertexAttribArray(0);
    gl.enableVertexAttribArray(1);
    gl.vertexAttribPointer(0,3,gl.FLOAT,false,24,0);
    gl.vertexAttribPointer(1,3,gl.FLOAT,false,24,12);
    gl.enable(gl.CULL_FACE);
    gl.drawElements(gl.TRIANGLES,triangles,gl.UNSIGNED_INT,0);
    gl.disable(gl.CULL_FACE);
  }
  gl.enable(gl.DEPTH_TEST);
  gl.depthFunc(gl.LEQUAL);
  gl.enable(gl.BLEND);
  gl.blendFunc(gl.SRC_ALPHA,gl.ONE_MINUS_SRC_ALPHA);
  async function texture(unit,src) {
    const image=new Image();
    image.src=src;
    await image.decode();
    const max=gl.getParameter(gl.MAX_TEXTURE_SIZE);
    let pixels=image;
    if(image.width>max) {
      pixels=document.createElement('canvas');
      pixels.width=max;
      pixels.height=Math.round(max*image.height/image.width);
      pixels.getContext('2d').drawImage(image,0,0,max,pixels.height);
    }
    gl.activeTexture(unit);
    gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
    if(unit>=gl.TEXTURE3) gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);
    gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
    gl.generateMipmap(gl.TEXTURE_2D);
  }
  await Promise.all([texture(gl.TEXTURE0,'data:image/jpeg;base64,__EARTH_TEXTURE__'),
    texture(gl.TEXTURE2,'data:image/jpeg;base64,__NIGHT_TEXTURE__'),
    texture(gl.TEXTURE4,'data:image/jpeg;base64,__SWISS_TEXTURE__'),
    texture(gl.TEXTURE5,'data:image/jpeg;base64,__ALPS_TEXTURE__'),
    photo && texture(gl.TEXTURE3,'data:image/jpeg;base64,'+photo)]);
  const detail=imagery(gl,redraw,cache);
  let eye;
  function begin(camera,sky,state) {
    eye=camera.eye;
    gl.viewport(0,0,canvas.width,canvas.height);
    gl.depthMask(true);
    gl.clear(gl.DEPTH_BUFFER_BIT);
    const origin=[eye[0]/A,eye[1]/A,eye[2]/B];
    const matrix=camera.basis.flat();
    const groundView=state.follow || !!state.focus;
    const tiles=detail(groundView && !camera.flying ? camera.center : null,state.range,state);
    // Move the light with the viewing target. The sky rotation, orbit epoch
    // and recorded positions continue to use the simulation clock.
    const sun=state.daylight ? apply(enu(groundView?camera.center:eye),[-.48,.36,.8]) : sky.sun;
    for(const program of [globe,relief,scene]) {
      if(program===relief && !state.terrain) continue;
      gl.useProgram(program.id);
      gl.uniformMatrix3fv(program.camera,false,matrix);
      gl.uniform2fv(program.extent,camera.extent);
      gl.uniform3fv(program.sun,sun);
      if(program!==scene) {
        gl.uniform3fv(program.origin,origin);
        gl.uniform1f(program.surface,dot(origin,origin)-1);
        gl.uniform1f(program.air,state.atmosphere?1:0);
        gl.uniform2f(program.rotation,Math.cos(sky.gmst),Math.sin(sky.gmst));
        gl.uniform1i(program.detail,1);
        gl.uniform1i(program.lights,2);
        gl.uniform1i(program.campus,photo?3:0);
        gl.uniform1i(program.swiss,4);
        gl.uniform1i(program.alps,5);
        gl.uniform4fv(program.tiles,tiles);
        const local=groundView && state.range<30000 && (tiles[2]>0 || !!photo);
        if(local) {
          const ref=mapFrame(camera.center);
          gl.uniformMatrix3fv(program.tangent,false,ref.axes.flat());
          gl.uniform3fv(program.localEye,sub(eye,ref.point));
          gl.uniform3f(program.reference,ref.prime,ref.sin,ref.cos);
          const [x,y,n,width]=tiles;
          if(n) gl.uniform3f(program.tileUV,((.5+ref.x/(TAU*A))*n-x)/width,
            ((.5-ref.y/(TAU*A))*n-y)/width,n/(TAU*A*width));
          // SWISSIMAGE WMS GetMap bounds in EPSG:3857, north at the top.
          gl.uniform3f(program.campusUV,(ref.x-950813)/1536,(6004498-ref.y)/1536,photo?1/1536:0);
        } else {
          gl.uniform3f(program.reference,0,0,0);
        }
        if(program===relief) drawRelief(camera,state);
        else gl.drawArrays(gl.TRIANGLES,0,3);
      }
    }
  }
  function mesh(data,colors=false,dynamic=false,stride=colors?6:3) {
    const buffer=gl.createBuffer();
    const item={buffer,colors,update(values) {
      const points=values instanceof Float32Array ? values : new Float32Array(values);
      gl.bindBuffer(gl.ARRAY_BUFFER,buffer);
      gl.bufferData(gl.ARRAY_BUFFER,points,dynamic?gl.DYNAMIC_DRAW:gl.STATIC_DRAW);
      item.count=points.length/stride;
    }};
    item.update(data);
    return item;
  }
  function draw(item,primitive,origin,basis=IDENTITY,rgb=[1,1,1],alpha=1,mode=0,size=1,first=0,count=item.count) {
    if(!count) return;
    gl.bindBuffer(gl.ARRAY_BUFFER,item.buffer);
    gl.enableVertexAttribArray(0);
    gl.vertexAttribPointer(0,3,gl.FLOAT,false,item.colors?24:12,0);
    if(item.colors) {
      gl.enableVertexAttribArray(1);
      gl.vertexAttribPointer(1,3,gl.FLOAT,false,24,12);
    } else {
      gl.disableVertexAttribArray(1);
      gl.vertexAttrib3fv(1,rgb);
    }
    // Subtract camera in double precision before converting to GPU floats.
    gl.uniform3fv(scene.offset,sub(origin,eye));
    gl.uniformMatrix3fv(scene.basis,false,basis.flat());
    gl.uniform3fv(scene.up,unit(basis[2]));
    gl.uniform1f(scene.alpha,alpha);
    gl.uniform1f(scene.size,size*devicePixelRatio);
    gl.uniform1i(scene.mode,mode);
    gl.uniform1i(scene.instanced,mode===4);
    if(mode===2) {
      // Resolve the nearest facade first so transparent walls don't expose
      // interior triangles or depend on the order of the original tiles.
      gl.colorMask(false,false,false,false);
      gl.depthMask(true);
      gl.drawArrays(primitive,first,count);
      gl.colorMask(true,true,true,true);
    }
    gl.depthMask(alpha>=1);
    if(mode===4) {
      gl.bindBuffer(gl.ARRAY_BUFFER,item.instances.buffer);
      gl.enableVertexAttribArray(2);
      gl.vertexAttribPointer(2,4,gl.FLOAT,false,16,0);
      gl.vertexAttribDivisor(2,1);
      gl.drawArraysInstanced(primitive,first,count,item.instances.count);
      gl.vertexAttribDivisor(2,0);
      gl.disableVertexAttribArray(2);
    } else gl.drawArrays(primitive,first,count);
  }
  return {gl,mesh,begin,draw};
}
