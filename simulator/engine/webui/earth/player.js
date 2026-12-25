const $=id=>document.getElementById(id);
const epoch=utcMillis('__SIMULATION_EPOCH__');
const start=(utcMillis('__SIMULATION_START__')-epoch)/1000;
const end=(utcMillis('__SIMULATION_END__')-epoch)/1000;
const fleet=!!$('orbitData').textContent;

function fail(error) {
  $('message').hidden=false;
  $('loading').hidden=true;
  $('error').textContent=error.message;
  document.documentElement.dataset.ready='error';
  console.error(error);
}

async function main() {
  const canvas=$('view'), overlay=$('overlay'), ctx=overlay.getContext('2d');
  let dirty=true, previous=performance.now(), camera, flight=null;
  const redraw=()=>{dirty=true;};
  const photo='__CAMPUS_PHOTO__';
  if(photo) $('imagery').title='Request Esri imagery outside the local campus photo while following or exploring';
  const terrain=await elevationModel('__HEIGHT_GRID__');
  const cache=sharedTileCache(count=>{
    $('tileCount').textContent=count===null?'Memory only':count.toLocaleString()+(count===1?' tile saved':' tiles saved');
    $('clearTiles').disabled=count===0;
  });
  $('clearTiles').onclick=()=>cache.clear();
  cache.refresh();
  const updateElevation=onlineElevation(cache,terrain,()=>{updateLocation();redraw();});
  const {gl,mesh,begin,draw}=await renderer(canvas,redraw,photo,terrain,cache);
  const scene=fleet ? readFleet(JSON.parse($('orbitData').textContent)) : readKml('__KML_BASE64__',epoch);
  const {tracks,ground}=scene;
  if(!tracks.length || !(end>start)) throw Error('No devices or playback interval in this export.');
  const satellites=tracks.filter(track=>track.satellite), orbital=satellites.length>0;
  const stations=tracks.filter(track=>track.kind==='groundStation');
  const continuous=!fleet && orbital && tracks.every(track=>
    track.satellite ? completeOrbit(track,start,end) : !track.orbit);
  const defaultSpeed=fleet ? 10 : orbital ? 5 : 1;
  const state={t:start,lap:0,playing:true,speed:defaultSpeed,loop:false,follow:!fleet,selected:0,
    labels:'off',path:fleet?'selected':'off',beams:fleet?'off':'always',atmosphere:true,
    placeNames:false,imagery:true,terrain:true,buildings:true,
    focus:null,ground:'off',north:false,daylight:true,progressive:true,tileCache:true};
  const sceneTime=()=>state.t+state.lap*(end-start);
  const sceneUtc=()=>epoch+sceneTime()*1000;
  const raised=p=>state.terrain ? terrain.lift(p) : p;
  const models=new Map(), person=__PERSON_MESH_JSON__, tower=__TOWER_MESH_JSON__;
  const dots=new Float32Array(tracks.length*3), cloud=mesh(dots,false,true);
  const cones=mesh([],true,true), beamEdges=mesh([],false,true);
  const omni=track=>!track.satellite && Number(track.data?.beamHalfAngle_deg)>=180;
  const marker=scene.omniRadius>0 && tracks.some(omni) ? omnidirectionalMarker() : null;
  const omniBand=marker && mesh(marker.band), omniArcs=marker && mesh(marker.arcs);
  const axis=mesh([0,0,-B*1.24,0,0,B*1.24]);
  const equator=mesh(Array.from({length:361},(_,i)=>rotateZ([A+3500,0,0],i*DEG)).flat());
  const picker=$('target');
  // Insert the large option list once. Orbit buffers remain resident across ticks.
  const options=document.createDocumentFragment();
  if(!fleet) options.append(new Option('All','-1'));
  for(const [index,track] of tracks.entries()) {
    options.append(new Option(track.name,String(index)));
    if(!fleet && !models.has(track.kind)) models.set(track.kind,mesh(deviceMesh(track.kind,person,tower),true));
    if(track.orbit && !fleet) {
      const local=!track.satellite;
      track.anchor=local ? Array.from(track.orbit.slice(0,3)) : ZERO;
      const coords=track.orbit.map((x,i)=>x-track.anchor[i%3]);
      track.line=mesh(coords);
    }
  }
  picker.replaceChildren(options);
  if(scene.catalogue?.snapshot) picker.title=scene.catalogue.snapshot;
  $('beams').disabled=fleet;
  if(continuous) $('loop').title='Continue in orbit preview after the recording. Turn off to return to the recorded orbit.';
  if(fleet) $('beams').title='The catalogue contains no beam pointing data';
  let buildings;
  if(__BUILDINGS_ENABLED__) {
    const button=$('buildings'), encoded='__BUILDING_MESH__';
    try {
      if(!encoded) throw Error('No building mesh for this site. Set buildingMesh on JE802Animation.');
      buildings=await buildingMesh(encoded);
      buildings.bounds=buildingBounds(buildings.points);
      buildings.mesh=mesh(buildings.points);
      delete buildings.points;
      button.title+=' Includes '+buildings.count+' bundled building features.';
    } catch(error) {
      // A missing optional model must leave the online layer usable.
      buildings=null;
      button.title+=' Local models unavailable. '+error.message;
    }
  }
  const swiss=await swissCatalogue('__SWISS_INDEX__').catch(()=>null);
  const drawBuildings=onlineBuildings(cache,terrain,{gl,mesh,draw},redraw,buildings,swiss);
  const layerIndex=await swissLayerIndex('__SWISS_LAYER_INDEX__');
  const layers=swissMapLayers(layerIndex,cache,terrain,{gl,mesh,draw},redraw);
  if(Object.keys(ground).length) {
    const select=$('ground');
    select.hidden=false;
    select.add(new Option(photo?'Aerial photo':'Ground off','off'));
    for(const [key,name] of [['white','White'],['black','Black'],['power','Radio power']]) if(ground[key]) {
      select.add(new Option(name,key));
      ground[key].mesh=mesh(ground[key].vertices,true);
      delete ground[key].vertices;
    }
    state.ground=select.value=ground.power?'power':ground.white?'white':'off';
    select.onchange=()=>{state.ground=select.value;redraw();};
  }

  const site=buildings?.origin ?? ground.white?.origin ?? ground.power?.origin;
  if(site) terrain.levelSite(buildings?.origin ?? tracks.find(t=>!t.satellite && !t.orbit)?.xyz.slice(0,3) ?? site);

  // Batch all forecast line segments into one draw call. Reuse a separate
  // line strip for the selected orbit without uploading the rest on selection.
  let allOrbits, selectedOrbit=mesh([],false,true), cachedIndex=-1;
  function drawPaths(sky) {
    if(state.path==='off') return;
    const inertial=rotationZ(-SPIN*sceneTime()), teme=rotationZ(-sky.gmst);
    const cyan=[.28,.96,1], muted=[.66,.78,.86];
    if(fleet) {
      const rotation=satellites[0]?.teme ? teme : IDENTITY;
      if(state.path==='all') {
        if(!allOrbits) {
          const size=satellites.reduce((sum,t)=>sum+Math.max(0,t.orbit.length-3)*2,0);
          const lines=new Float32Array(size);
          let offset=0;
          for(const track of satellites) for(let i=3;i<track.orbit.length;i+=3) {
            for(let k=-3;k<3;k++) lines[offset++]=track.orbit[i+k];
          }
          allOrbits=mesh(lines);
        }
        draw(allOrbits,gl.LINES,ZERO,rotation,muted,.06);
      }
      const track=tracks[state.selected];
      if(track.orbit) {
        if(cachedIndex!==state.selected) {selectedOrbit.update(track.orbit);cachedIndex=state.selected;}
        draw(selectedOrbit,gl.LINE_STRIP,ZERO,rotation,cyan,.98);
      }
    } else for(const [i,track] of tracks.entries()) if(track.line) {
      const highlighted=state.selected===i, all=state.selected<0;
      const basis=track.inertial ? inertial : IDENTITY;
      const anchor=track.inertial ? apply(inertial,track.anchor) : track.satellite ? track.anchor : raised(track.anchor);
      draw(track.line,continuous && track.satellite ? gl.LINE_LOOP : gl.LINE_STRIP,
        anchor,basis,highlighted||all?cyan:muted,highlighted?.98:all?.36:.25);
    }
  }

  function drawOmni(track) {
    const axes=enu(track.position), basis=axes.map(v=>mul(v,scene.omniRadius));
    const center=add(track.display,axes[2],.25);
    const color=track.orbit ? [.15,.94,1] : [1,.74,.14];
    draw(omniBand,gl.TRIANGLE_STRIP,center,basis,color,.95);
    draw(omniArcs,gl.LINES,center,basis,color,.48);
  }

  function drawBeams() {
    const faces=[], edges=[];
    const overview=orbital && !state.follow && !state.focus;
    for(const track of tracks) {
      if(!beamVisible(track,state.beams,sceneTime())) continue;
      const beam=beamAt(track,state.t,state.lap ? stations : null);
      if(!beam) {
        if(marker && omni(track)) drawOmni(track);
        continue;
      }
      const segments=tracks.length>8 && (!overview || track.satellite) ? 16 : 48;
      const ring=coneRim(track.display,beam,segments,!track.satellite);
      if(!ring) continue;
      if(state.terrain && track.satellite)
        for(let i=0;i<ring.length;i++) ring[i]=sub(terrain.lift(add(track.position,ring[i])),track.position);
      const tint=track.satellite ? (overview ? [1,.59,.08] : [1,.72,.26]) : [.22,.76,.99];
      const start=faces.length/6, edgeStart=edges.length/3;
      const eye=sub(camera.eye,track.display);
      // At globe scale a single pixel can cover kilometres of relief. Lift
      // the outline by half a pixel while keeping the physical cone fixed.
      const lift=overview ? clamp(lengthOf(eye)*camera.extent[1]/innerHeight,10,18000) : 10;
      const rim=track.satellite ? ring.map(p=>add(p,unit(add(track.position,p)),lift)) : ring;
      // A change in facing between two adjacent triangles marks a silhouette.
      const facing=overview && ring.map((p,j)=>dot(cross(p,ring[(j+1)%ring.length]),eye)>0);
      for(let j=0;j<ring.length;j++) {
        const k=(j+1)%ring.length;
        faces.push(...ZERO,...tint,...ring[j],...tint,...ring[k],...tint);
        if(track.satellite || overview) edges.push(...rim[j],...rim[k]);
        if(overview && facing[j]!==facing[k]) edges.push(...ZERO,...rim[k]);
      }
      const alpha=track.satellite ?
        clamp((overview ? .42 : .19)*10**((beam.gain-Number(track.data.gain_dBi))/10),.05,.48) :
        (overview ? .24 : .14);
      track.beam={start,count:ring.length*3,alpha,edgeStart,edgeCount:edges.length/3-edgeStart};
    }
    cones.update(faces);
    beamEdges.update(edges);
    for(const track of tracks) if(track.beam) {
      const {start,count,alpha}=track.beam;
      draw(cones,gl.TRIANGLES,track.display,IDENTITY,null,alpha,0,1,start,count);
    }
    // Draw edges last so overlapping ground cones cannot wash out the rings.
    for(const track of tracks) if(track.beam) {
      const {edgeStart,edgeCount}=track.beam;
      const color=track.satellite ? [1,.82,.35] : [.28,.85,1];
      draw(beamEdges,gl.LINES,track.display,IDENTITY,color,.95,0,1,edgeStart,edgeCount);
      track.beam=null;
    }
  }

  let lastTarget=0;
  function overview() {
    flight=null;
    if(state.selected>=0) lastTarget=state.selected;
    state.focus=null;
    state.follow=false;
    state.inspect=false;
    state.north=false;
    const sky=skyAt(sceneUtc());
    // Store the view direction in equatorial space. Ecliptic north provides
    // the vertical reference that makes the axial tilt visible.
    const selected=tracks[Math.max(0,state.selected)];
    const center=unit(rotateZ(selected.position,sky.gmst));
    const ecliptic=rotateX(center,-sky.tilt);
    state.azimuth=Math.atan2(ecliptic[1],ecliptic[0]);
    state.elevation=Math.asin(clamp(ecliptic[2],-.96,.96));
    state.range=19200000;
    if(!fleet) {state.selected=-1;state.path='all';}
    sync();
  }

  function follow(inspect=false) {
    flight=null;
    state.focus=null;
    state.follow=true;
    state.inspect=inspect;
    if(state.selected<0) state.selected=lastTarget;
    const target=tracks[state.selected];
    state.range=target.satellite ? (fleet?1500000:1800000) : orbital?180000:300;
    state.elevation=.9;
    state.north=!inspect;
    state.azimuth=0;
    if(inspect) {
      // Keep the surrounding terrain in view at a ground station, independent
      // of its physical dish diameter.
      state.range=target.satellite ? 190000 :
        orbital && target.kind==='groundStation' ? 22000 : displaySize(target)*2.3;
      state.elevation=target.satellite ? .4 : .32;
      state.azimuth=target.satellite ? -.12 : -.65;
    }
    sync();
  }

  function explore(point,range,azimuth,elevation) {
    flight=null;
    Object.assign(state,{follow:false,inspect:false,focus:point,range,azimuth,elevation});
    sync();
  }

  function displaySize(track) {
    if(track.satellite) return 20000;
    // Only Overview needs oversized dishes to keep them visible from space.
    if(orbital && track.kind==='groundStation' && !state.follow && !state.focus) return 4800;
    return Number(track.data.earthScale_m);
  }

  function cameraAt(sky) {
    const {azimuth:az,elevation:el,range}=state;
    let center,basis;
    const target=tracks[state.selected];
    if(state.follow || state.focus) {
      center=state.focus ? raised(state.focus) : target.display;
      if(state.inspect && !target.satellite) center=add(center,enu(center)[2],displaySize(target)*.42);
      const frame=state.focus || state.north || !target.satellite ? enu(center) : target.frame;
      const right=apply(frame,[Math.cos(az),-Math.sin(az),0]);
      const forward=apply(frame,[Math.sin(az)*Math.cos(el),Math.cos(az)*Math.cos(el),-Math.sin(el)]);
      basis=[right,cross(right,forward),forward];
    } else {
      center=ZERO;
      const toEarth=v=>rotateZ(rotateX(v,state.north?0:sky.tilt),-sky.gmst);
      const right=toEarth([-Math.sin(az),Math.cos(az),0]);
      const forward=toEarth([-Math.cos(az)*Math.cos(el),-Math.sin(az)*Math.cos(el),-Math.sin(el)]);
      basis=[right,cross(right,forward),forward];
    }
    let eye=add(center,basis[2],-range);
    if(state.terrain && (state.focus || state.follow && !target.satellite) && range<100000) {
      // Keep a low, oblique camera above neighbouring slopes.
      const up=enu(eye)[2], ground=terrain.lift(terrain.surfaceFrame(eye).point);
      const clearance=dot(sub(eye,ground),up);
      if(clearance<1) {
        eye=add(eye,up,1-clearance);
        basis[2]=unit(sub(center,eye));
        basis[1]=unit(cross(basis[0],basis[2]));
        basis[0]=cross(basis[2],basis[1]);
      }
    }
    const aspect=canvas.width/canvas.height, half=Math.tan(24*DEG);
    const extent=[half*Math.max(aspect,1),half*Math.max(1,1/aspect)];
    return {eye,basis,extent,center,local:!!state.focus || state.follow && !target.satellite};
  }

  function project(point) {
    const v=sub(point,camera.eye), z=dot(v,camera.basis[2]);
    if(z<=0) return null;
    const x=dot(v,camera.basis[0])/z/camera.extent[0], y=dot(v,camera.basis[1])/z/camera.extent[1];
    if(Math.abs(x)>1 || Math.abs(y)>1 || earthHit(camera.eye,v)<.99999995) return null;
    return [(1+x)*innerWidth/2,(1-y)*innerHeight/2];
  }

  function labels() {
    ctx.setTransform(devicePixelRatio,0,0,devicePixelRatio,0,0);
    ctx.clearRect(0,0,innerWidth,innerHeight);
    ctx.textAlign='center';
    ctx.lineJoin='round';
    ctx.font='600 12px system-ui';
    ctx.lineWidth=3;
    ctx.strokeStyle='#031124cf';
    const occupied=[];
    function label(index) {
      const track=tracks[index], selected=state.selected===index;
      const p=project(track.display);
      if(!p) return;
      const [x,y]=p;
      if(selected && track.satellite && (!state.follow || state.range>900000)) {
        ctx.beginPath();
        ctx.arc(x,y,11,0,TAU);
        ctx.strokeStyle='#ffdc67';
        ctx.lineWidth=1.5;
        ctx.stroke();
        ctx.strokeStyle='#031124cf';
        ctx.lineWidth=3;
      }
      if(state.labels==='off' || (!selected && state.labels!=='all')) return;
      const top=track.satellite || fleet ? null : project(add(track.display,enu(track.position)[2],track.size));
      let row=(top?.[1]??y)-(track.satellite?21:9);
      if(track.satellite && selected && state.follow && !fleet)
        row-=Math.max(0,innerHeight*24000/state.range-12);
      const halfWidth=ctx.measureText(track.name).width/2+4;
      const blocked=()=>occupied.some(r=>Math.abs(row-r.row)<16 && Math.abs(x-r.x)<halfWidth+r.halfWidth);
      if(blocked()) {
        if(fleet) return;
        row-=17;
        if(blocked()) row+=34;
      }
      occupied.push({x,row,halfWidth});
      ctx.fillStyle=selected?'#ffe591':track.satellite?'#f2fcff':'#c7f5ff';
      ctx.strokeText(track.name,x,row);
      ctx.fillText(track.name,x,row);
    }
    if(state.selected>=0) label(state.selected);
    if(state.labels==='all') for(let i=0;i<tracks.length;i++) if(i!==state.selected) label(i);
    layers.labels(ctx,project,occupied,state);
  }

  function updatePositions() {
    const sample=fleet ? sampleIndex(tracks[0].times,state.t) : undefined;
    const rotation=-SPIN*state.lap*(end-start);
    for(const [index,track] of tracks.entries()) {
      track.position=positionAt(track,state.t,sample);
      if(!fleet || index===state.selected) track.frame=frameAt(track,state.t);
      if(rotation && track.satellite) {
        track.position=rotateZ(track.position,rotation);
        track.frame=track.frame.map(axis=>rotateZ(axis,rotation));
      }
      track.display=track.satellite ? track.position : raised(track.position);
      if(fleet) dots.set(track.display,3*index);
    }
  }

  function render() {
    const width=Math.round(innerWidth*devicePixelRatio),height=Math.round(innerHeight*devicePixelRatio);
    if(!width || !height) return;
    if(canvas.width!==width || canvas.height!==height) {
      canvas.width=overlay.width=width;
      canvas.height=overlay.height=height;
    }
    const utc=sceneUtc(), sky=skyAt(utc);
    const progress=flight ? (performance.now()-flight.started)/flight.duration : 1;
    if(progress>=1) flight=null;
    const target=tracks[state.selected];
    const point=state.focus || (state.follow && !target.satellite ? positionAt(target,state.t) : null);
    updateElevation(flight?null:point,state.range,state);
    updatePositions();
    camera=cameraAt(sky);
    if(flight) {
      camera=flightCamera(flight.from,camera,progress,state.inspect,flight.northUp);
      if(state.terrain) {
        const up=enu(camera.eye)[2], ground=terrain.lift(terrain.surfaceFrame(camera.eye).point);
        const clearance=dot(sub(camera.eye,ground),up);
        if(clearance<2) {
          camera.eye=add(camera.eye,up,2-clearance);
          const forward=unit(sub(camera.center,camera.eye));
          const right=unit(cross(forward,camera.basis[1]));
          camera.basis=[right,cross(right,forward),forward];
        }
      }
      camera.flying=true;
    }
    const north=state.follow || state.focus ? enu(camera.center)[1] : Z;
    const angle=Math.atan2(dot(camera.basis[0],north),dot(camera.basis[1],north))/DEG;
    $('needle').setAttribute('transform','rotate('+angle+' 20 20)');
    $('northLabel').setAttribute('transform','rotate('+(-angle)+' 20 5.8)');
    begin(camera,sky,state);
    if(state.path!=='off') {
      draw(axis,gl.LINES,ZERO,IDENTITY,[.95,.95,.87],.9);
      draw(equator,gl.LINE_STRIP,ZERO,IDENTITY,[.58,.79,.97],.62);
    }
    for(const [key,layer] of Object.entries(ground)) if(key===state.ground || key==='white' && state.ground==='power')
      draw(layer.mesh,gl.TRIANGLES,raised(layer.origin),IDENTITY,null,layer.alpha);
    if(fleet) {
      cloud.update(dots);
      draw(cloud,gl.POINTS,ZERO,IDENTITY,[.52,.84,1],1,3,3);
      tracks.forEach((track,i)=>{
        if(!track.satellite || state.selected===i) draw(cloud,gl.POINTS,ZERO,IDENTITY,[1,.81,.36],1,3,7,i,1);
      });
    } else for(const track of tracks) {
      const data=track.data;
      const size=track.size=displaySize(track);
      const basis=IDENTITY.map(v=>mul(apply(track.frame,rotateZ(rotateX(v,DEG*(+data.earthTilt_deg||0)),
        DEG*(+data.earthHeading_deg||0))),size));
      draw(models.get(track.kind),gl.TRIANGLES,track.display,basis,null,1,1);
    }
    layers.render(flight?null:point,state);
    drawBuildings(flight?null:point,state);
    if(state.buildings && buildings && lengthOf(sub(camera.eye,buildings.origin))<30000)
      draw(buildings.mesh,gl.TRIANGLES,raised(buildings.origin),buildings.basis,undefined,.84,2);
    drawPaths(sky);
    if(state.beams!=='off') drawBeams();
    labels();
    $('preview').hidden=state.lap===0;
    if(state.lap) $('preview').textContent=state.beams==='always'?'Orbit preview · estimated beams':'Orbit preview';
    $('time').textContent=new Date(utc).toISOString().replace('T',' ').replace('Z',' UTC');
    $('seek').value=state.t;
    dirty=false;
  }

  function updateLocation() {
    $('place').hidden=!state.focus;
    if(state.focus) {
      const [lon,lat]=terrain.coordinates(state.focus);
      $('place').textContent=lat.toFixed(3)+'°, '+lon.toFixed(3)+'°'+
        (state.terrain?' · '+Math.round(terrain.height(lon,lat)).toLocaleString()+' m':'');
    }
  }

  const switches=['atmosphere','daylight','terrain','buildings','imagery',
    'placeNames','progressive','tileCache'];
  function sync() {
    const pressed=(id,value)=>$(id).setAttribute('aria-pressed',String(value));
    const mode=state.focus ? 'Explore' : state.inspect ? 'Inspect' : state.follow ? 'Follow' : 'Overview';
    const next=!state.follow ? 'Follow' : state.inspect || fleet ? 'Overview' : 'Inspect';
    const button=$('cameraMode');
    button.textContent='View: '+(state.focus ? 'Follow' : mode);
    button.title='Switch to '+next+'. Drag to orbit, Shift + drag to pan, scroll to zoom.';
    button.setAttribute('aria-label',mode+' camera. Switch to '+next);
    $('dem').hidden=!state.terrain;
    updateLocation();
    $('terrainCredits').hidden=!state.terrain;
    if(!fleet) picker.options[0].hidden=picker.options[0].disabled=state.follow;
    picker.value=String(state.selected);
    for(const key of ['path','labels']) {
      const mode=state[key];
      pressed(key,mode!=='off');
      $(key).textContent=(key==='path'?'Orbits':'Labels')+(fleet?': '+mode[0].toUpperCase()+mode.slice(1):'');
    }
    for(const key of [...switches,'loop']) pressed(key,state[key]);
    pressed('beams',state.beams!=='off');
    $('beams').textContent='Beams: '+state.beams[0].toUpperCase()+state.beams.slice(1);
    if(marker) $('beams').title='Rings illustrate omnidirectional antennas, not measured coverage. Activities shows only transmitting devices.';
    else if(!fleet) $('beams').title='Cycle Off → Always → Activities. Activities shows each device only in animation samples containing a transmission.';
    $('swiss').hidden=!state.terrain && !(buildings && state.buildings) && !photo;
    $('esri').hidden=!state.imagery;
    $('buildingCredits').hidden=!state.buildings;
    $('play').textContent=state.playing?'Ⅱ':'▶';
    $('play').setAttribute('aria-label',state.playing?'Pause':'Play');
    $('speed').value=String(state.speed);
    redraw();
  }

  function select(index) {
    const from=state.follow && index>=0 && index!==state.selected ? camera : null;
    const northUp=state.north && !state.inspect && state.azimuth===0;
    const inspectPose=state.inspect ? {elevation:state.elevation} : null;
    if(inspectPose && tracks[state.selected]?.satellite && tracks[index]?.satellite) {
      inspectPose.azimuth=state.azimuth;
      inspectPose.range=state.range;
    }
    state.selected=index;
    if(state.follow || state.focus && index>=0) follow(state.inspect);
    else if(state.focus) overview();
    else if(index<0) state.path='all';
    if(inspectPose && state.inspect) Object.assign(state,inspectPose);
    if(from && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
      updatePositions();
      const to=cameraAt(skyAt(sceneUtc()));
      flight={from,northUp,started:performance.now(),
        duration:1200+Math.min(1000,lengthOf(sub(from.eye,to.eye))/10000)};
    }
    sync();
  }
  picker.onchange=()=>select(Number(picker.value));
  $('cameraMode').onclick=()=>{
    if(!state.follow) follow();
    else if(!state.inspect && !fleet) follow(true);
    else overview();
  };
  $('north').onclick=()=>{
    flight=null;
    state.north=true;
    state.azimuth=0;
    if(!state.follow && !state.focus) {
      const vector=rotateZ(unit(camera.eye),skyAt(sceneUtc()).gmst);
      state.azimuth=Math.atan2(vector[1],vector[0]);
      state.elevation=Math.asin(vector[2]);
    }
    redraw();
  };
  for(const key of ['path','labels']) $(key).onclick=()=>{
    state[key]=fleet ? ({off:'selected',selected:'all',all:'off'})[state[key]] : state[key]==='off'?'all':'off';
    sync();
  };
  $('loop').onclick=()=>{
    state.loop=!state.loop;
    if(!state.loop) state.lap=0;
    sync();
  };
  $('beams').onclick=()=>{
    state.beams=({off:'always',always:'activities',activities:'off'})[state.beams];
    sync();
  };
  for(const key of switches)
    $(key).onclick=()=>{state[key]=!state[key];sync();};
  $('legendToggle').onclick=()=>{
    const hidden=$('legendControls').hidden=!$('legendControls').hidden;
    $('legendToggle').textContent=hidden?'+':'−';
    $('legendToggle').setAttribute('aria-expanded',String(!hidden));
    $('legendToggle').setAttribute('aria-label',hidden?'Expand controls':'Collapse controls');
  };
  $('seek').min=start;
  $('seek').max=end;
  $('seek').oninput=()=>{flight=null;state.t=Number($('seek').value);redraw();};
  $('play').onclick=()=>{
    if(!state.playing && !state.loop && state.t===end && state.speed>0) state.t=start;
    if(!state.playing && !state.loop && state.t===start && state.speed<0) state.t=end;
    state.playing=!state.playing;
    sync();
  };
  for(const speed of [-100,-10,-5,-1,-.1,.01,.1,.25,.5,1,2,5,10,20,50,100,200,500,1000,2000,5000])
    $('speed').add(new Option(speed+'×',String(speed)));
  $('speed').onchange=()=>{state.speed=Number($('speed').value);};
  $('restart').onclick=()=>{
    Object.assign(state,{t:start,lap:0,playing:true,speed:defaultSpeed,selected:0,north:false});
    updatePositions();
    if(fleet) overview();
    else follow();
  };

  function pan(dx,dy) {
    if(!dx && !dy) return;
    let point=state.focus, {range,azimuth,elevation}=state;
    if(!point) {
      // In Overview the centre is inside Earth. From orbit, the centre
      // may be a satellite. Start on the visible ground along the sight line.
      if(!camera.local || camera.flying) {
        const {eye,basis}=camera,hit=earthHit(eye,basis[2]);
        if(Number.isFinite(hit)) {
          point=add(eye,basis[2],hit);
          range=hit;
        } else point=terrain.surfaceFrame(camera.eye).point;
        const [east,north,up]=enu(point);
        azimuth=Math.atan2(-dot(basis[0],north),dot(basis[0],east));
        elevation=Math.asin(clamp(-dot(basis[2],up),.04,1));
      } else point=terrain.surfaceFrame(camera.center).point;
    }
    const scale=2*range*camera.extent[0]/innerWidth;
    const focus=panGround(point,dx,dy,scale,azimuth,elevation);
    if(!state.focus) explore(focus,range,azimuth,elevation);
    else {
      state.focus=focus;
      updateLocation();
      redraw();
    }
  }

  function zoom(factor) {
    flight=null;
    state.range=clamp(state.range*factor,state.focus || state.follow ? 3 : A*1.02,80000000);
    redraw();
  }
  $('zoomIn').onclick=()=>zoom(.65);
  $('zoomOut').onclick=()=>zoom(1/.65);
  canvas.ondblclick=e=>{
    if(e.shiftKey) return;
    const {eye,extent,basis}=camera;
    const ray=apply(basis,[(2*e.clientX/innerWidth-1)*extent[0],(1-2*e.clientY/innerHeight)*extent[1],1]);
    const hit=earthHit(eye,ray);
    const point=state.terrain ? terrain.pick(eye,ray) : Number.isFinite(hit)?add(eye,ray,hit):null;
    if(point) explore(point,clamp(state.range,1500,75000),camera.local?state.azimuth:0,.43);
  };
  canvas.onwheel=e=>{e.preventDefault();zoom(Math.exp(clamp(e.deltaY,-400,400)*.0015));};
  const pointers=new Map();
  let click;
  canvas.onpointerdown=e=>{
    canvas.setPointerCapture(e.pointerId);
    pointers.set(e.pointerId,[e.clientX,e.clientY]);
    click=pointers.size===1 && !e.shiftKey ? [e.clientX,e.clientY] : null;
  };
  canvas.onpointermove=e=>{
    const last=pointers.get(e.pointerId);
    if(!last) return;
    flight=null;
    const x=e.clientX,y=e.clientY;
    pointers.set(e.pointerId,[x,y]);
    if(pointers.size===2) {
      const other=Array.from(pointers.values()).find(p=>p!==pointers.get(e.pointerId));
      zoom(Math.hypot(last[0]-other[0],last[1]-other[1])/Math.max(1,Math.hypot(x-other[0],y-other[1])));
    } else if(pointers.size===1 && e.shiftKey) {
      click=null;
      pan(x-last[0],y-last[1]);
    } else {
      if(click && Math.hypot(x-click[0],y-click[1])>4) click=null;
      state.azimuth-=(x-last[0])*.006;
      state.elevation=clamp(state.elevation+(y-last[1])*.006,state.follow || state.focus ? .04 : -1.56,1.56);
      redraw();
    }
  };
  canvas.onpointercancel=e=>{pointers.delete(e.pointerId);click=null;};
  canvas.onpointerup=e=>{
    pointers.delete(e.pointerId);
    if(!click) return;
    let distance=18, nearest;
    tracks.forEach((track,i)=>{
      const p=project(track.display);
      if(!p) return;
      const d=Math.hypot(click[0]-p[0],click[1]-p[1]);
      if(d<distance) {distance=d;nearest=i;}
    });
    if(nearest!==undefined) select(nearest);
    click=null;
  };
  window.addEventListener('resize',redraw);
  canvas.addEventListener('webglcontextlost',()=>fail(Error('WebGL context lost. Reload to resume playback.')));
  function tick(now) {
    if(state.playing) {
      advancePlayback(state,Math.max(0,now-previous)*state.speed/1000,start,end,continuous);
      if(!state.playing) sync();
      redraw();
    }
    previous=now;
    if(flight) redraw();
    if(dirty) {
      try {render();} catch(error) {fail(error);return;}
    }
    requestAnimationFrame(tick);
  }
  updatePositions();
  if(fleet) overview();
  else follow();
  render();
  $('message').hidden=true;
  window.jemulaxEarth={state,tracks,buildings,ground,terrain,render,get camera(){return camera;},get transitioning(){return !!flight;}};
  document.documentElement.dataset.ready='true';
  previous=performance.now();
  requestAnimationFrame(tick);
}
main().catch(fail);
