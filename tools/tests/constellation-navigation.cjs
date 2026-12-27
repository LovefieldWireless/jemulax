// Exercise catalogue exports over HTTP and detailed device scenes from disk.
// Node 22+; CHROME_BIN may override the Chrome executable.
const fs=require('node:fs');
const path=require('node:path');
const http=require('node:http');
const assert=require('node:assert/strict');
const {spawn}=require('node:child_process');
const folder=path.resolve(process.argv[2]||'results/JemulaX_Starlink_Real');
const madrid=path.basename(folder).startsWith('JemulaX_Sat01_Madrid_');
const constellation=madrid || folder.includes('Constellation_64');
const completePass=constellation || folder.includes('Bern_Satellite_Pass');
const fleet=fs.existsSync(path.join(folder,"catalogue-manifest.json"));
const expected=fleet && JSON.parse(fs.readFileSync(path.join(folder,'catalogue-manifest.json'),'utf8')).simulatedSatellites;
const source=fs.readdirSync(path.join(folder,'animation')).find(name=>name.endsWith('-earth.html'));
const animation='animation/'+source;
const shared=process.argv.includes('--shared'), useHttp=fleet || process.argv.includes('--http');
const second='JemulaX_Sat01_Madrid_ToF';
const otherFile=path.resolve(folder,'..',second,'animation',second+'-earth.html');
const pages=new Map(['index.html','timeline.js',animation].map(file=>[file,path.join(folder,file)]));
if(shared) pages.set('other/animation/'+second+'-earth.html',otherFile);
const temporary=fs.mkdtempSync(path.resolve('results/constellation-navigation-'));
const pause=ms=>new Promise(resolve=>setTimeout(resolve,ms));
const server=http.createServer((request,response)=>{
  const file=request.url.slice(1).split('?')[0];
  if(!pages.has(file)) return response.writeHead(404).end();
  response.setHeader('Content-Type',file.endsWith('.js')?'text/javascript':'text/html; charset=utf-8');
  fs.createReadStream(pages.get(file)).pipe(response);
});
let chrome,socket;
const deadline=setTimeout(()=>{console.error('Chrome constellation check timed out');process.exitCode=1;socket?.close();chrome?.kill();server.close();server.closeAllConnections();},shared?300000:180000);
(async()=>{
 try{
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  chrome=spawn(process.env.CHROME_BIN||'C:/Program Files/Google/Chrome/Application/chrome.exe',[
    '--headless=new','--no-first-run','--no-default-browser-check','--disable-background-networking','--enable-unsafe-swiftshader','--remote-debugging-port=0',
    '--user-data-dir='+temporary,'about:blank'],{stdio:['ignore','ignore','pipe'],windowsHide:true});
  let chromeErrors='';
  chrome.stderr.on('data',chunk=>{chromeErrors=(chromeErrors+chunk).slice(-1500);});
  chrome.on('error',error=>{console.error(error);process.exitCode=1;});
  const activePort=path.join(temporary,'DevToolsActivePort');
  // On Windows the port file can be visible while Chrome still holds it open.
  let port;
  for(let i=0;i<100 && !port;i++) {
    try {port=fs.readFileSync(activePort,'utf8').split('\n')[0].trim();}
    catch(error) {if(!['ENOENT','EBUSY'].includes(error.code)) throw error;}
    if(!port) await pause(100);
  }
  assert(port,'Chrome did not open a debugging port');
  // Wait for Chrome to finish starting the initial renderer.
  await pause(300);
  const tabs=await(await fetch('http://127.0.0.1:'+port+'/json/list')).json();
  // Chrome can list its omnibox popup ahead of the test page.
  socket=new WebSocket(tabs.find(tab=>tab.type==='page' && tab.url==='about:blank').webSocketDebuggerUrl);
  await new Promise((resolve,reject)=>{socket.onopen=resolve;socket.onerror=reject;});
  let sequence=0;const pending=new Map();
  socket.onmessage=event=>{const data=JSON.parse(event.data);if(pending.has(data.id)){pending.get(data.id)(data);pending.delete(data.id);}};
  const send=(method,params={})=>new Promise((resolve,reject)=>{
    const id=++sequence;
    const timeout=setTimeout(()=>{pending.delete(id);reject(Error('Chrome command timed out: '+method+' '+(params.expression||'').slice(0,120)));},shared?60000:30000);
    pending.set(id,data=>{clearTimeout(timeout);resolve(data);});
    socket.send(JSON.stringify({id,method,params}));
  });
  try { await send('Page.enable'); }
  catch (error) { console.error(chromeErrors); throw error; }
  await send('Page.addScriptToEvaluateOnNewDocument',{source:`
    window.testErrors=[];
    // Keep the decoded SWISSIMAGE source for an independent screen-to-map check.
    const decodeImage=HTMLImageElement.prototype.decode;
    HTMLImageElement.prototype.decode=async function(){
      await decodeImage.call(this);
      if(this.naturalWidth===4096 && this.naturalHeight===4096) window.campusPhoto=this;
    };
    window.addEventListener('error',e=>testErrors.push(e.message));
    window.addEventListener('unhandledrejection',e=>testErrors.push(String(e.reason)));
  `});
  const tilesOnly=process.argv.includes('--tiles') || shared;
  await send('Emulation.setDeviceMetricsOverride',{width:tilesOnly?720:1280,height:tilesOnly?480:800,deviceScaleFactor:1,mobile:false});
  await send('Network.enable');
  await send('Network.setBlockedURLs',{urls:['https://*']});
  const base='http://127.0.0.1:'+server.address().port+'/';
  await send('Page.navigate',{url:useHttp?base+animation:require('node:url').pathToFileURL(path.join(folder,animation)).href});
  let ready=false;
  for(let i=0;i<100;i++){
    const result=await send('Runtime.evaluate',{expression:'document.documentElement?.dataset.ready',returnByValue:true});
    if(result.result?.result?.value==='error') break;
    if(result.result?.result?.value==='true'){ready=true;break;}await pause(200);
  }
  async function evaluate(expression){
    const response=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});
    if(response.result?.exceptionDetails) throw Error(response.result.exceptionDetails.exception?.description||response.result.exceptionDetails.text);
    return response.result.result.value;
  }
  assert(ready,await evaluate('document.getElementById("error").textContent || "Viewer did not initialize"'));
  const check=async expression=>assert(await evaluate(expression),expression);
  const screenshot=async name=>{
    if(!process.env.EARTH_SCREENSHOTS)return;
    await pause(400);
    const image=await send('Page.captureScreenshot',{format:'png'});
    fs.writeFileSync(path.join('results',name+'.png'),Buffer.from(image.result.data,'base64'));
  };
  await evaluate(`
    window.player=window.jemulaxEarth;
    window.click=id=>document.getElementById(id).click();
    window.mode=()=>document.getElementById('cameraMode').textContent.replace(/^View: /,'');
    window.move=t=>{player.state.t=t;player.render();};
    window.selectTarget=i=>{
      const target=document.getElementById('target');
      target.value=i;target.dispatchEvent(new Event('change'));
    };
    player.state.playing=false;
    move(start);
    window.before=player.tracks[0].position;
    window.northUp=()=>Math.abs(document.getElementById('needle').transform.baseVal.getItem(0).angle)<.01;
  `);
  await check('player.state.daylight && document.getElementById("daylight").getAttribute("aria-pressed")==="true"');
  await check('player.state.terrain && player.state.imagery && player.state.buildings');
  await check('!document.getElementById("alps") && !document.getElementById("onlineBuildings") && !document.getElementById("onlineTerrain")');
  await check('["terrain","buildings"].every(id=>document.getElementById(id).getAttribute("aria-pressed")==="true")');
  await check('["terrainStatus","imageryStatus","buildingStatus","swissStatus","tileCount"].every(id=>document.getElementById(id).closest("#credit"))');
  await check('!document.getElementById("onlineTrees") && !document.getElementById("onlineInfrastructure") && !player.state.placeNames');
  await check('player.state.labels==="off" && !document.getElementById("axis") && !document.getElementById("status")');
  await evaluate('click("imagery");click("buildings");player.render()');
  if(!fleet) await check('player.state.follow && northUp() && (move(start+10),northUp()) && (move(start),northUp())');
  if(tilesOnly) {
    assert(constellation,'Use the 64-satellite example for the Hawaii checks');
    await evaluate('click("terrain");player.render()');
    await send('Emulation.setEmulatedMedia',{features:[{name:'prefers-reduced-motion',value:'reduce'}]});
    // Deterministic PNGs go through the real bitmap decoder, mesh, and WebGL
    // passes. Network access stays blocked for the whole check.
    await evaluate(`(async()=>{
      const canvas=document.createElement('canvas');
      canvas.width=canvas.height=256;
      const ctx=canvas.getContext('2d');
      async function image(color) {
        ctx.fillStyle=color;ctx.fillRect(0,0,256,256);
        return new Promise(resolve=>canvas.toBlob(resolve));
      }
      const coarse=await image('#806400'),fine=await image('#820080'),photo=await image('#2288dd');
      window.requests=[];window.offline=false;
      window.fetch=async(url,options)=>{
        requests.push([url,options.cache]);
        if(offline) throw Error('Offline');
        if(url.includes('World_Imagery')) return new Response(photo);
        if(url.includes('/terrarium/9/')) return new Response(coarse);
        if(url.includes('/terrarium/11/')) return new Response(fine);
        throw Error('Unexpected URL '+url);
      };
      const t=player.tracks.findIndex(t=>t.name==='Ground Station Hawaii');
      selectTarget(t);player.render();
      const dishes=player.tracks.filter(t=>t.kind==='groundStation');
      if(dishes.length!==13 || dishes.some(t=>t.size!==20)) throw Error('Expected 13 physical 20 m dishes in Follow');
      click('cameraMode');player.render();
      if(!player.state.inspect || dishes.some(t=>t.size!==20)) throw Error('Expected 20 m dishes in Inspect');
      window.heightAtDish=()=>player.terrain.height(-157.8583,21.3069);
      window.originalHeight=heightAtDish();
      window.utc=document.getElementById('time').textContent;
      window.solar=()=>{
        player.render();
        const gl=document.getElementById('view').getContext('webgl2');
        const w=gl.drawingBufferWidth,h=gl.drawingBufferHeight,pixels=new Uint8Array(4*w*h);
        gl.readPixels(0,0,w,h,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
        return pixels.reduce((sum,v,i)=>sum+(i%4===3?0:v),0)/(3*w*h);
      };
      window.stages=[];
      const update=player.terrain.setDetail;
      player.terrain.setDetail=p=>{update(p);stages.push(heightAtDish());};
      window.waitFor=async predicate=>{
        for(let i=0;i<80;i++){if(predicate())return true;await new Promise(r=>setTimeout(r,75));}
        return false;
      };
    })()`);
    await check('originalHeight<10 && !requests.length && player.state.progressive && player.state.tileCache');
    await check('window.day=solar(),click("daylight"),window.dark=solar(),day>dark+20 && !player.state.daylight && utc===document.getElementById("time").textContent');
    await check('click("terrain"),click("imagery"),waitFor(()=>heightAtDish()===512.5 && requests.length===61)');
    await check('stages[0]===100 && stages[1]===512.5 && waitFor(()=>document.getElementById("imageryStatus").hidden)');
    await check('player.render(),Math.abs(lengthOf(sub(player.camera.center,player.tracks[player.state.selected].position))-(512.5+20*.42))<1');
    await check('click("terrain"),click("imagery"),player.render(),heightAtDish()===originalHeight');
    await check('click("terrain"),click("imagery"),player.render(),waitFor(()=>heightAtDish()===512.5 && document.getElementById("imageryStatus").hidden)');
    await check('requests.length===61 && utc===document.getElementById("time").textContent');
    await check('click("imagery"),click("tileCache"),click("progressive"),player.render(),waitFor(()=>requests.length===77 && stages.length===6)');
    await check('requests.slice(61).every(([url,mode])=>mode==="no-store" && url.includes("/terrarium/11/"))');
    await check('click("terrain"),player.render(),heightAtDish()===originalHeight && !player.state.terrain && document.getElementById("terrainStatus").hidden');
    await check('window.offline=true,click("terrain"),player.render(),waitFor(()=>document.getElementById("terrainStatus").textContent==="Offline terrain")');
    await check('heightAtDish()===originalHeight && player.state.terrain');
    const lighting=await evaluate('click("terrain"),click("daylight"),({day,dark,restored:solar(),height:heightAtDish(),originalHeight})');
    assert.equal(lighting.height,lighting.originalHeight);
    // A resampled edge can round differently on a few pixels in software WebGL.
    assert(Math.abs(lighting.restored-lighting.day)<.001,JSON.stringify(lighting));
    // A slow, cancelled request must never put relief back after disabling it.
    await evaluate(`window.cancelled=0;window.started=0;
      window.fetch=(url,options)=>new Promise((resolve,reject)=>{
        started++;
        options.signal.addEventListener("abort",()=>{cancelled++;reject(Error("Cancelled"));});
      });
      click("terrain");player.render();`);
    await check('waitFor(()=>started===6)');
    await check('click("terrain"),player.render(),cancelled===6 && heightAtDish()===originalHeight');
    await check('document.getElementById("terrainStatus").hidden && document.getElementById("view").getContext("webgl2").getError()===0');
    assert.deepEqual(await evaluate('testErrors'),[]);
    console.log('PASS: daylight, terrain refinement, tile reuse, cache bypass and offline fallback');
    // One square polygon in a minimal Mapbox vector tile. Exercise the bundled
    // decoder and WebGL renderer with the network blocked.
    await evaluate(`window.buildingDownloads=0;
      window.fetch=async url=>{
        buildingDownloads++;
        if(url.endsWith('/planet')) return Response.json({
          tiles:['https://tiles.openfreemap.org/planet/test/{z}/{x}/{y}.pbf']
        });
        if(!url.endsWith('.pbf')) throw Error('Unexpected URL '+url);
        return new Response(new Uint8Array([26,29,10,8,98,117,105,108,100,105,110,103,
          18,15,24,3,34,11,9,20,20,26,40,0,0,40,39,0,15,120,2]));
      };
      window.buildingStatusText=()=>document.getElementById('buildingStatus').textContent;
      click('tileCache');click('progressive');click('buildings');player.render();`);
    await check('waitFor(()=>buildingStatusText()==="9 footprints")');
    await check('buildingDownloads===10 && !document.getElementById("buildingCredits").hidden');
    await check('click("buildings"),player.render(),document.getElementById("buildingStatus").hidden');
    await check('click("buildings"),player.render(),waitFor(()=>buildingStatusText()==="9 footprints")');
    await check('buildingDownloads===10 && document.getElementById("view").getContext("webgl2").getError()===0');
    assert.deepEqual(await evaluate('testErrors'),[]);
    console.log('PASS: online building geometry, switch, and reuse without a manifest download');
    if(shared) {
      assert(fs.existsSync(otherFile) && !madrid,'Generate both Constellation_64 and Sat01_Madrid_ToF');
      await check('waitFor(()=>document.getElementById("tileCount").textContent==="70 tiles saved")');
      const secondUrl=useHttp?base+'other/animation/'+second+'-earth.html':require('node:url').pathToFileURL(otherFile).href;
      await send('Page.navigate',{url:secondUrl});
      for(let i=0;i<150;i++){
        if(await evaluate('document.documentElement?.dataset.ready==="true" && !window.player')) break;
        await pause(200);
      }
      // A new document has no decoded tiles in memory. All providers are
      // blocked and any attempt to fetch a tile is a test failure.
      const reused=await evaluate(`(async()=>{
        const p=window.jemulaxEarth, byId=id=>document.getElementById(id);
        let downloads=0;
        window.fetch=async()=>{downloads++;throw Error('Network disabled');};
        p.state.playing=false;
        byId('target').value=p.tracks.findIndex(t=>t.name==='Ground Station Hawaii');
        byId('target').dispatchEvent(new Event('change'));
        byId('cameraMode').click();p.render();
        for(let i=0;i<80;i++) {
          if(p.terrain.height(-157.8583,21.3069)===512.5 && byId('imageryStatus').hidden &&
            byId('buildingStatus').textContent==='9 footprints')break;
          await new Promise(r=>setTimeout(r,75));
        }
        const result={height:p.terrain.height(-157.8583,21.3069),images:byId('imageryStatus').hidden,
          buildings:byId('buildingStatus').textContent,count:byId('tileCount').textContent,downloads};
        byId('clearTiles').click();
        for(let i=0;i<40 && !byId('clearTiles').disabled;i++) await new Promise(r=>setTimeout(r,50));
        return {...result,after:byId('tileCount').textContent};
      })()`);
      assert.deepEqual(reused,{height:512.5,images:true,buildings:'9 footprints',count:'70 tiles saved',downloads:0,after:'0 tiles saved'});
      assert.deepEqual(await evaluate('testErrors'),[]);
      console.log('PASS: shared cache across separate '+(useHttp?'HTTP':'file')+' results with zero downloads',reused);
    }
    return;
  }
  if(!fleet) {
    await check(`(()=>{
      click('beams');
      const activities=player.state.beams==='activities' && document.getElementById('beams').textContent==='Beams: Activities';
      click('beams');
      const off=player.state.beams==='off' && document.getElementById('beams').getAttribute('aria-pressed')==='false';
      click('beams');
      return activities && off && player.state.beams==='always';
    })()`);
    // Count actual cones or omnidirectional rings across camera modes, then expire activity
    // and seek backwards. Synthetic windows isolate visibility from scenario traffic.
    await check(`(()=>{
      const gl=document.getElementById('view').getContext('webgl2'), draw=gl.drawArrays;
      const saved=player.tracks.map(t=>t.activity);
      const primitive=${folder.includes('ETH_Zurich')?'gl.TRIANGLE_STRIP':'gl.TRIANGLES'};
      let markers=0, expectedMarkers;
      gl.drawArrays=function(mode,first,count){if(mode===primitive) markers++;draw.call(this,mode,first,count);};
      const counts=()=>{markers=0;player.render();return markers;};
      const at=start+1;
      try {
        if(primitive===gl.TRIANGLE_STRIP) expectedMarkers=player.tracks.length;
        player.tracks.forEach(t=>t.activity=[[at*1000,(at+1)*1000]]);
        for(let i=0;i<3;i++) {
          move(at);player.state.beams='off';const off=counts();
          player.state.beams='always';const always=counts();
          expectedMarkers??=always-off;
          if(always-off!==expectedMarkers) return false;
          player.state.beams='activities';
          if(always<=off || counts()!==always) return false;
          move(at+1);if(counts()!==off) return false;
          move(at);if(counts()!==always) return false;
          click('cameraMode');
        }
        return true;
      } finally {
        gl.drawArrays=draw;
        player.tracks.forEach((t,i)=>t.activity=saved[i]);
        player.state.beams='always';move(start);
      }
    })()`);
  }
  if(!fleet) {
    // Flights animate with playback paused, preserve the mode, and can redirect.
    await evaluate(`
      // Step the camera clock on real animation frames. Software WebGL can
      // take longer to draw a frame than the nominal flight duration.
      window.flightNow=performance.now();
      performance.now=()=>flightNow;
      window.stepFlight=async ms=>{flightNow+=ms;await new Promise(requestAnimationFrame);};
      window.flightStart=player.camera.eye.slice();
      // The campus flight is only about 64 m. Use a relative displacement
      // there and retain the kilometre threshold for orbital scenes.
      window.flightThreshold=Math.min(1000,.02*lengthOf(sub(player.tracks.at(-1).display,player.tracks[0].display)));
      selectTarget(player.tracks.length-1);player.render();
      window.flightFirst=player.camera.eye.slice();
    `);
    await check('player.transitioning && lengthOf(sub(flightFirst,flightStart))<.01 && !player.state.playing');
    await evaluate('stepFlight(200)');
    await check('player.transitioning && northUp() && lengthOf(sub(player.camera.eye,flightStart))>flightThreshold');
    await evaluate('window.redirect=player.camera.eye.slice();selectTarget(0);player.render();');
    await check('player.transitioning && lengthOf(sub(player.camera.eye,redirect))<.01');
    await evaluate('stepFlight(2400)');
    await check('!player.transitioning && player.state.follow && !player.state.inspect && northUp()');
    await evaluate(`click("cameraMode");player.state.elevation=.73;player.render();
      selectTarget(player.tracks.findIndex((t,i)=>t.satellite && i!==player.state.selected)>=0 ?
        player.tracks.findIndex((t,i)=>t.satellite && i!==player.state.selected) : player.tracks.length-1);
      player.render();`);
    await check('player.transitioning && player.state.inspect && player.state.elevation===.73');
    await evaluate('stepFlight(250)');
    await check('!player.tracks[player.state.selected].satellite || Math.abs(dot(player.camera.basis[2],unit(player.camera.center))+Math.sin(.73))<.00001');
    await evaluate('stepFlight(2400)');
    await check('!player.transitioning && player.state.inspect && player.state.elevation===.73');
    await evaluate('delete performance.now;selectTarget(0);click("zoomIn");player.render();');
    await check('!player.transitioning && player.state.elevation===.73');
    await send('Emulation.setEmulatedMedia',{features:[{name:'prefers-reduced-motion',value:'reduce'}]});
    await evaluate('selectTarget(player.tracks.length-1);player.render();');
    await check('!player.transitioning');
    await send('Emulation.setEmulatedMedia',{features:[]});
    await evaluate('click("restart");player.state.playing=false;move(start);');
  }
  await screenshot(path.basename(folder));
  await check('document.getElementById("view").getContext("webgl2").getError()===0');
  await check('performance.getEntriesByType("resource").every(e=>!e.name.startsWith("https:") || e.name.includes("/terrarium/") || e.name.includes("/World_Imagery/") || e.name.startsWith("https://tiles.openfreemap.org/planet") || e.name.startsWith("https://3d.geo.admin.ch/ch.swisstopo."))');
  await check('player.tracks.every(t=>t.position.every(Number.isFinite))');
  await check(`(()=>{
    const camera=document.getElementById('cameraMode').getBoundingClientRect();
    const beams=document.getElementById('beams').getBoundingClientRect();
    const labels=document.getElementById('labels').getBoundingClientRect();
    const buildings=document.getElementById("buildings").getBoundingClientRect();
    return document.getElementById('cameraMode').textContent.startsWith('View: ') &&
      camera.bottom<beams.top && beams.bottom<=labels.top && buildings.top>labels.top;
  })()`);
  if(fleet){
    await check('mode()==="Overview" && (click("cameraMode"),mode()==="Follow") && (click("cameraMode"),mode()==="Overview")');
    await check('player.tracks.filter(t=>t.satellite).length==='+expected);
    await check('player.tracks.length==='+ (expected+13));
    await check('document.getElementById("target").options.length==='+ (expected+13));
    await check('document.getElementById("beams").disabled && player.state.beams==="off"');
    await check('player.state.path==="selected" && player.tracks[0].orbit.length>150');
    await check('lengthOf(sub(before,rotateZ(player.tracks[0].orbit.slice(0,3),-skyAt(epoch).gmst)))<100');
    await check('move(start+20), lengthOf(sub(player.tracks[0].position,before))>10000');
    await check('click("path"),player.render(),player.state.path==="all"');
    await check('click("path"),click("path"),player.state.path==="selected"');
    await check('click("labels"),player.state.labels==="selected"');
    await check('click("labels"),player.render(),player.state.labels==="all"');
    await check('click("labels"),player.state.labels==="off"');
  }else if(folder.includes('ETH_Zurich')){
    await check('player.tracks.length===4 && player.buildings.count===296 && player.buildings.mesh.count>900000');
    await check('player.state.ground==="power" && !!player.ground.white && !!player.ground.black');
    await check('move(start+10),lengthOf(sub(player.tracks[0].position,before))>1');
    await evaluate('click("buildings");player.render()');
    await screenshot('zurich');
    await check('player.state.buildings');
    await check('player.state.terrain && lengthOf(sub(player.tracks[3].display,player.tracks[3].position))>400');
    await check('document.querySelector("#ground option[value=off]").textContent==="Aerial photo"');
    await evaluate(`
      selectTarget(3);
      const groundSelect=document.getElementById("ground");
      groundSelect.value="off";
      groundSelect.dispatchEvent(new Event("change"));
      player.render();
    `);
    await screenshot('zurich-aerial');
    // Compare pixels on the actual globe to the WMS image. Derive the expected
    // location in double precision from the ray, independent of the GLSL math.
    const error=await evaluate(`(()=>{
      click("buildings");
      click("daylight"); // The independent pixel check below uses the simulation Sun.
      Object.assign(player.state,{range:180,elevation:Math.PI/2,beams:"off",path:"off"});
      player.render();
      const gl=document.getElementById("view").getContext("webgl2");
      const {basis,extent}=player.camera;
      // The ETH site is translated rigidly to its elevation. Trace the ray
      // back in the original site frame when looking up WMS coordinates.
      const ap=player.tracks[3];
      const eye=sub(player.camera.eye,sub(ap.display,ap.position));
      const ctx=document.createElement("canvas").getContext("2d");
      const pixels=new Uint8Array(1280*800*4);
      gl.readPixels(0,0,1280,800,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
      const sun=skyAt(epoch+player.state.t*1000).sun;
      let diff=0,count=0;
      for(let y=80;y<800;y+=96) for(let x=80;x<1280;x+=112) {
        const ray=apply(basis,[((x+.5)/640-1)*extent[0],((y+.5)/400-1)*extent[1],1]);
        const normal=enu(add(eye,ray,earthHit(eye,ray)))[2];
        const u=(A*Math.atan2(normal[1],normal[0])-950813)/.375;
        const v=(6004498-A*Math.atanh(normal[2]))/.375;
        ctx.drawImage(campusPhoto,u-.5,v-.5,1,1,0,0,1,1);
        const red=ctx.getImageData(0,0,1,1).data[0]*(.69+.45*Math.sqrt(dot(normal,sun)));
        diff+=Math.abs(pixels[4*(y*1280+x)]-red);
        count++;
      }
      return diff/count;
    })()`);
    assert(error<9,'SWISSIMAGE does not match projected ground points, mean red error '+error);
    await check(`(()=>{
      click('daylight');
      document.getElementById('view').dispatchEvent(new MouseEvent('dblclick',{clientX:640,clientY:400}));
      player.render();
      return player.state.focus && player.camera.local && !document.getElementById('place').hidden;
    })()`);
    // Exercise the high Alpine relief without requiring a location preset.
    await check('Object.assign(player.state,{focus:ecef(7.985,46.555),range:14500,azimuth:2.68,elevation:.27}),player.render(),player.camera.local && player.state.terrain');
    await check('player.terrain.height(7.961,46.537)>4000 && !document.getElementById("place").hidden');
    await screenshot('swiss-alps');
    await check('click("terrain"),player.render(),!player.state.terrain && lengthOf(sub(player.camera.center,player.state.focus))<.01');
    await check('click("terrain"),player.render(),lengthOf(sub(player.camera.center,player.state.focus))>3000');
    await check(`(()=>{
      const previous=player.state.focus;
      document.getElementById('view').dispatchEvent(new MouseEvent('dblclick',{clientX:800,clientY:480}));
      player.render();
      return lengthOf(sub(player.state.focus,previous))>500;
    })()`);
    await check('click("cameraMode"),player.render(),!player.state.focus && player.state.follow');
    // Drag the map from the ETH campus to Bern, preserving the camera angles,
    // selection and playback time. Use real mouse input with the Shift modifier.
    const drag=await evaluate(`(()=>{
      const {state}=player;
      Object.assign(state,{azimuth:0,elevation:.9,range:185000});
      player.render();
      const [east,north]=enu(player.camera.center);
      const delta=sub(ecef(7.447,46.948),player.camera.center);
      const scale=2*state.range*player.camera.extent[0]/innerWidth;
      return {x:400-dot(delta,east)/scale,y:500+dot(delta,north)*Math.sin(state.elevation)/scale,
        selected:state.selected,time:state.t};
    })()`);
    await send('Input.dispatchMouseEvent',{type:'mousePressed',button:'left',buttons:1,x:400,y:500,clickCount:1,modifiers:8});
    await send('Input.dispatchMouseEvent',{type:'mouseMoved',button:'left',buttons:1,x:drag.x,y:drag.y,modifiers:8});
    await send('Input.dispatchMouseEvent',{type:'mouseReleased',button:'left',x:drag.x,y:drag.y,clickCount:1,modifiers:8});
    await check('player.render(),!player.state.follow && player.state.focus && lengthOf(sub(player.state.focus,ecef(7.447,46.948)))<300');
    await check('player.state.azimuth===0 && player.state.elevation===.9 && player.state.range===185000');
    await check('!document.getElementById("place").hidden && !player.state.playing');
    await check('player.state.range=300,click("zoomIn"),player.render(),player.state.range<300');
    await check('click("cameraMode"),player.render(),player.state.follow && !player.state.focus');
    assert.deepEqual(await evaluate('[player.state.selected,player.state.t]'),[drag.selected,drag.time]);
  }else if(completePass){
    await check('player.tracks[0].inertial && player.state.follow && player.state.beams==="always"');
    await check('mode()==="Follow"');
    await check('click("cameraMode"),player.render(),mode()==="Inspect" && player.state.inspect && player.state.range<200000');
    await screenshot('spacecraft');
    await check('click("cameraMode"),mode()==="Overview" && !player.state.follow && !player.state.inspect');
    await check('click("cameraMode"),mode()==="Follow" && player.state.follow && !player.state.inspect && (player.render(),northUp())');
    await check('move(start+159),lengthOf(sub(player.tracks[0].position,before))>1e6');
    await check('beamAt(player.tracks[0],player.state.t).target!==null');
    await evaluate('player.render()');
    await screenshot('pass');
    await evaluate('click("cameraMode");click("cameraMode");player.render()');
    await screenshot('overview');
    await check('player.state.selected===-1 && player.state.path==="all"');
    // Each device in these scenarios has one cone and one outline in Overview.
    // Compare actual WebGL draws against Beams off, including ground selection.
    const beams=await evaluate(`(()=>{
      const gl=document.getElementById('view').getContext('webgl2');
      const draw=gl.drawArrays;
      let triangles=0,lines=0;
      gl.drawArrays=function(primitive,first,count){
        if(primitive===gl.TRIANGLES) triangles++;
        if(primitive===gl.LINES) lines++;
        draw.call(this,primitive,first,count);
      };
      function counts(){
        triangles=lines=0;
        player.render();
        return [triangles,lines];
      }
      try {
        player.state.beams='off';
        const off=counts();
        player.state.beams='always';
        return [-1,0,player.tracks.length-1].map(index=>{
          selectTarget(index);
          return counts().map((value,i)=>value-off[i]);
        });
      } finally {
        gl.drawArrays=draw;
        selectTarget(-1);
      }
    })()`);
    const devices=constellation?77:2;
    assert.deepEqual(beams,Array(3).fill([devices,devices]),'Overview shows every cone and outline regardless of selection');
    await check('window.eye=player.camera.eye,selectTarget(0),player.render(),lengthOf(sub(eye,player.camera.eye))<1');
    await evaluate('selectTarget(player.tracks.length-1);click("cameraMode");click("cameraMode");player.render()');
    await check('player.state.inspect && player.tracks.at(-1).size===20 && player.state.range > 2*player.tracks.at(-1).size');
    await screenshot('dish');
    await check('click("cameraMode"),click("cameraMode"),player.state.selected===player.tracks.length-1 && mode()==="Follow"');
    await check('player.render(),player.tracks.at(-1).size===20');
    await evaluate('selectTarget(0)');
    await pause(2400); // Let the device flight finish before checking orbit continuity.
  }
  await check('click("loop"),player.state.loop');
  if(!fleet){
    const expectPreview=completePass;
    const seam=await evaluate(`(async()=>{
      move(end);
      const old=player.tracks.map(t=>t.position),forward=player.camera.basis[2];
      const utc=document.getElementById('time').textContent;
      // Cross the actual animation-frame boundary with negligible time drift.
      player.state.speed=1e-6;
      click('play');
      await new Promise(requestAnimationFrame);
      player.state.playing=false;
      return {lap:player.state.lap,preview:!document.getElementById('preview').hidden,
        jumped:player.state.t-start>.01,heading:dot(forward,player.camera.basis[2]),
        utc:document.getElementById('time').textContent>=utc,
        distance:Math.max(...player.tracks.map((t,i)=>lengthOf(sub(t.position,old[i]))))};
    })()`);
    assert.equal(seam.lap,expectPreview?1:0);
    assert.equal(seam.preview,expectPreview);
    assert(!seam.jumped);
    if(expectPreview){
      assert(seam.distance<3 && seam.heading>.999999 && seam.utc,JSON.stringify(seam));
      console.log('Orbit boundary',seam);
      await screenshot('orbit-preview');
      await check('click("restart"),player.state.playing=false,player.render(),player.state.loop && !player.state.lap && document.getElementById("preview").hidden');
    }
  }
  await check('click("loop"),!player.state.loop && !player.state.lap');
  // A programmatic click also succeeds behind the canvas. Check actual hit
  // targets, then rotate the camera and reset north with pointer events.
  const compass=await evaluate(`(()=>{
    if(!player.state.follow) click('cameraMode');
    player.state.azimuth=.95;
    player.render();
    if(document.getElementById('sun')) return null;
    for(const id of ['north','zoomIn','zoomOut']){
      const button=document.getElementById(id),r=button.getBoundingClientRect();
      if(!button.contains(document.elementFromPoint(r.x+r.width/2,r.y+r.height/2))) return null;
    }
    const r=document.getElementById('north').getBoundingClientRect();
    return {x:r.x+r.width/2,y:r.y+r.height/2};
  })()`);
  assert(compass,'Camera toolbar must be visible above the globe');
  await check('Math.abs(document.getElementById("needle").transform.baseVal.getItem(0).angle)>1');
  for(const type of ['mousePressed','mouseReleased'])
    await send('Input.dispatchMouseEvent',{type,...compass,button:'left',clickCount:1});
  await check('player.render(),player.state.follow && player.state.north && Math.abs(document.getElementById("needle").transform.baseVal.getItem(0).angle)<.01');
  if(!fleet) await check('click("cameraMode"),mode()==="Inspect"');
  await check('click("cameraMode"),player.render(),mode()==="Overview" && !player.state.follow');
  await check('click("restart"),player.state.playing && player.state.t===start');
  await check('document.documentElement.dataset.ready==="true" && document.getElementById("view").getContext("webgl2").getError()===0');
  assert.deepEqual(await evaluate('testErrors'),[]);
  if(completePass) {
    await send('Page.navigate',{url:base+'index.html'+(constellation?'?view=animation':'')});
    await check(`(async()=>{
      for(let i=0;i<100;i++){
        const frame=document.getElementById('animation');
        if(frame && !frame.hidden && frame.contentDocument?.documentElement?.dataset.ready==='true'){
          const doc=frame.contentDocument,north=doc.getElementById('north'),r=north.getBoundingClientRect();
          return frame.src.endsWith('${animation}') &&
            frame.contentWindow.jemulaxEarth.tracks.length===${constellation?77:2} &&
            north.contains(doc.elementFromPoint(r.x+r.width/2,r.y+r.height/2));
        }
        await new Promise(resolve=>setTimeout(resolve,100));
      }
      return false;
    })()`);
  }
  console.log('PASS: '+path.basename(folder)+' Earth scene, motion, layers and playback controls');
 }catch(error){console.error(error);process.exitCode=1;}
 finally{
  clearTimeout(deadline);
  if(socket?.readyState===WebSocket.OPEN) {
    socket.send(JSON.stringify({id:0,method:'Browser.close'}));
    socket.close();
  }
  server.close();server.closeAllConnections();
  for(let i=0;i<30 && chrome?.exitCode===null && chrome.signalCode===null;i++) await pause(100);
  if(chrome?.exitCode===null && chrome.signalCode===null) chrome.kill();
  await pause(300);
  assert.equal(path.dirname(temporary),path.resolve('results'));
  fs.rmSync(temporary,{recursive:true,force:true,maxRetries:10,retryDelay:200});
 }
})();
