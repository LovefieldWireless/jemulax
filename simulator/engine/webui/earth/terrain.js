// Numeric elevation grids, ordered from global to local. The high-resolution
// grids fade into the coarser grid at their edges to avoid vertical seams.
async function elevationModel(encoded) {
  const stream=new Blob([bytes(encoded)]).stream().pipeThrough(new DecompressionStream('gzip'));
  const raw=new Uint8Array(await new Response(stream).arrayBuffer());
  let offset=raw.indexOf(10)+1;
  const header=new TextDecoder().decode(raw.subarray(0,offset));
  if(!header.startsWith('JXT1')) throw Error('Invalid terrain data');
  const layers=JSON.parse(header.slice(4)), view=new DataView(raw.buffer);
  for(const grid of layers) {
    const {width,height,bounds:[west,south,east,north]}=grid;
    grid.dx=(width-1)/(east-west);
    grid.dy=(height-1)/(north-south);
    grid.values=new Uint16Array(width*height);
    for(let i=0,last=0;i<grid.values.length;i++,offset+=2) {
      last+=view.getInt16(offset,true);
      grid.values[i]=last*grid.step;
    }
  }
  if(offset!==raw.length) throw Error('Unexpected terrain size');
  let site;
  function height(lon,lat) {
    if(lon>180) lon-=360;
    if(lon< -180) lon+=360;
    let result=0;
    for(const grid of layers) {
      const {width:w,height:h,bounds:b,values:v}=grid;
      const x=(lon-b[0])*grid.dx,y=(lat-b[1])*grid.dy;
      if(x<0 || x>w-1 || y<0 || y>h-1) continue;
      const i=Math.min(w-2,Math.floor(x)),j=Math.min(h-2,Math.floor(y));
      const a=x-i,c=y-j,k=j*w+i;
      const z=(1-c)*((1-a)*v[k]+a*v[k+1])+c*((1-a)*v[k+w]+a*v[k+w+1]);
      const weight=grid===layers[0]?1:Math.min(1,Math.min(x,y,w-1-x,h-1-y)/16);
      result+=(z-result)*weight;
    }
    if(site && Math.abs(lon-site.lon)<.2 && Math.abs(lat-site.lat)<.03) {
      const distance=Math.hypot((lon-site.lon)*site.east,(lat-site.lat)*A*DEG);
      const t=clamp((distance-850)/1350,0,1);
      result=site.z+(result-site.z)*t*t*(3-2*t);
    }
    return result;
  }
  function coordinates(p) {
    const up=enu(p)[2];
    return [Math.atan2(up[1],up[0])/DEG,Math.asin(clamp(up[2],-1,1))/DEG];
  }
  // The local building mesh and heatmap share a single simulation plane.
  // Keep that small site level and blend out into the measured hillsides.
  function levelSite(point) {
    const [lon,lat]=coordinates(point);
    const z=height(lon,lat);
    site={lon,lat,z,east:A*DEG*Math.cos(lat*DEG),point,shift:mul(enu(point)[2],z)};
  }
  function lift(p) {
    if(site && lengthOf(sub(p,site.point))<850) return add(p,site.shift);
    return add(p,enu(p)[2],height(...coordinates(p)));
  }
  // A point several kilometres above WGS84 has a different gradient from
  // the point directly below it. Refine along the geodetic vertical.
  function surfaceFrame(p) {
    let ref=mapFrame(p);
    for(let i=0;i<2;i++) {
      const up=ref.axes[2];
      ref=mapFrame(add(p,up,-dot(sub(p,ref.point),up)));
    }
    return ref;
  }
  // A ridge can be above the ellipsoid horizon. Search the first crossing
  // from the outside of a shell enclosing all heights, then refine locally.
  function pick(eye,ray) {
    const scale=A/(A+9000);
    const origin=mul(eye,scale),dir=mul(ray,scale);
    const start=dot(origin,origin)+origin[2]**2*E2/(1-E2)<=A*A ? 0 : earthHit(origin,dir);
    if(!Number.isFinite(start)) return null;
    const hit=earthHit(eye,ray);
    const end=Number.isFinite(hit)?hit:Math.max(0,-dot(eye,ray)/dot(ray,ray));
    function clearance(t) {
      const p=add(eye,ray,t),ref=surfaceFrame(p);
      return dot(sub(p,ref.point),ref.axes[2])-height(...coordinates(ref.point));
    }
    let lo=start;
    for(let step=1;step<=256;step++) {
      let hi=start+(end-start)*step/256;
      if(clearance(hi)<=0) {
        for(let j=0;j<20;j++) {
          const mid=(lo+hi)*.5;
          if(clearance(mid)>0) lo=mid;
          else hi=mid;
        }
        return surfaceFrame(add(eye,ray,hi)).point;
      }
      lo=hi;
    }
    return Number.isFinite(hit)?add(eye,ray,hit):null;
  }
  return {height,lift,levelSite,coordinates,pick,surfaceFrame};
}

// A single indexed grid spans the visible region. Tight spacing near a ground
// target grows towards the horizon, so adjacent resolutions share every edge.
// Subtract the double-precision anchor before transferring vertices to WebGL.
function terrainGrid(model,focus) {
  const [lon,lat]=focus?model.coordinates(focus):[0,0];
  const anchor=focus || ZERO;
  function axis(center,span,metres,limit) {
    if(!focus) return Array.from({length:span*4+1},(_,i)=>i*.5-span);
    const positive=[];
    for(let d=0;d<Math.min(span*metres,2700000);) {
      const rate=d<22000 ? .018 : d<140000 ? .04 : .075;
      d+=Math.max(42,d*rate);
      positive.push(d/metres);
    }
    const values=positive.map(d=>center-d).reverse().concat(center,positive.map(d=>center+d));
    if(!limit) return values;
    const clipped=values.filter(y=>Math.abs(y)<90);
    if(values[0]<=-90) clipped.unshift(-90);
    if(values.at(-1)>=90) clipped.push(90);
    return clipped;
  }
  const xs=axis(lon,180,A*DEG*Math.max(.01,Math.cos(lat*DEG)),false);
  const ys=axis(lat,90,A*DEG,true);
  const w=xs.length,h=ys.length, vertices=new Float32Array(w*h*6);
  const indices=new Uint32Array((w-1)*(h-1)*6);
  const cos=xs.map(x=>Math.cos(x*DEG)),sin=xs.map(x=>Math.sin(x*DEG));
  let count=0;
  for(let j=0;j<h;j++) {
    const y=ys[j],s=Math.sin(y*DEG),c=Math.cos(y*DEG),n=A/Math.sqrt(1-E2*s*s);
    for(let i=0;i<w;i++) {
      const x=xs[i],z=model.height(x,y),r=(n+z)*c;
      const k=j*w+i,base=k*6;
      vertices[base]=r*cos[i]-anchor[0];
      vertices[base+1]=r*sin[i]-anchor[1];
      vertices[base+2]=(n*(1-E2)+z)*s-anchor[2];
      vertices[base+3]=x;
      vertices[base+4]=y;
      vertices[base+5]=z;
      if(!i || !j) continue;
      // The analytic ocean already covers cells with four sea-level corners.
      if(!z && !vertices[base-1] && !vertices[base-6*w-1] && !vertices[base-6*w+5]) continue;
      indices[count++]=k-w-1; indices[count++]=k-w; indices[count++]=k;
      indices[count++]=k-w-1; indices[count++]=k; indices[count++]=k-1;
    }
  }
  return {anchor,vertices,indices:indices.subarray(0,count)};
}
