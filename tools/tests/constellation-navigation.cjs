// Check the complete generated constellation over HTTP using Chrome DevTools.
// Node 22+; CHROME_BIN may override the Chrome executable.
const fs=require('node:fs');
const path=require('node:path');
const http=require('node:http');
const assert=require('node:assert/strict');
const {spawn}=require('node:child_process');
const folder=path.resolve(process.argv[2]||'results/JemulaX_Starlink_Real');
const expected=JSON.parse(fs.readFileSync(path.join(folder,'catalogue-manifest.json'),'utf8')).simulatedSatellites;
const source=fs.readdirSync(path.join(folder,'animation')).find(name=>name.endsWith('-cesium.html'));
const html=fs.readFileSync(path.join(folder,'animation',source),'utf8').replace('<head>',
  '<head><script>window.testErrors=[];window.addEventListener("error",e=>testErrors.push(e.message));window.addEventListener("unhandledrejection",e=>testErrors.push(String(e.reason)));</script>');
const temporary=fs.mkdtempSync(path.resolve('results/constellation-navigation-'));
const pause=ms=>new Promise(resolve=>setTimeout(resolve,ms));
const server=http.createServer((request,response)=>{response.setHeader('Content-Type','text/html; charset=utf-8');response.end(html);});
let chrome,socket;
const deadline=setTimeout(()=>{console.error('Chrome constellation check timed out');process.exitCode=1;socket?.close();chrome?.kill();server.close();server.closeAllConnections();},60000);
(async()=>{
 try{
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  chrome=spawn(process.env.CHROME_BIN||'C:/Program Files/Google/Chrome/Application/chrome.exe',[
    '--headless','--disable-gpu','--enable-unsafe-swiftshader','--remote-debugging-port=0',
    '--user-data-dir='+temporary,'about:blank'],{stdio:'ignore'});
  chrome.on('error',error=>{console.error(error);process.exitCode=1;});
  const activePort=path.join(temporary,'DevToolsActivePort');
  for(let i=0;i<100&&!fs.existsSync(activePort);i++)await pause(100);
  const port=fs.readFileSync(activePort,'utf8').split('\n')[0].trim();
  const tabs=await(await fetch('http://127.0.0.1:'+port+'/json')).json();
  socket=new WebSocket(tabs.find(tab=>tab.type==='page').webSocketDebuggerUrl);
  await new Promise((resolve,reject)=>{socket.onopen=resolve;socket.onerror=reject;});
  let sequence=0;const pending=new Map();
  socket.onmessage=event=>{const data=JSON.parse(event.data);if(pending.has(data.id)){pending.get(data.id)(data);pending.delete(data.id);}};
  const send=(method,params={})=>new Promise((resolve,reject)=>{
    const id=++sequence;
    const timeout=setTimeout(()=>{pending.delete(id);reject(Error('Chrome command timed out: '+method));},15000);
    pending.set(id,data=>{clearTimeout(timeout);resolve(data);});
    socket.send(JSON.stringify({id,method,params}));
  });
  await send('Page.enable');
  await send('Page.navigate',{url:'http://127.0.0.1:'+server.address().port+'/'});
  let ready=false;
  for(let i=0;i<100;i++){
    const result=await send('Runtime.evaluate',{expression:'document.documentElement.dataset.constellationReady',returnByValue:true});
    if(result.result?.result?.value==='true'){ready=true;break;}await pause(200);
  }
  assert(ready,'Constellation viewer did not initialize');
  const result=await send('Runtime.evaluate',{expression:`(async()=>{
 const check=(ok,message)=>{if(!ok)throw Error(message);};
 try {
  for(let i=0;i<100&&!document.documentElement.dataset.constellationReady;i++)await new Promise(r=>setTimeout(r,100));
  check(document.documentElement.dataset.constellationReady==='true','Viewer ready: '+document.getElementById('error').textContent);
  check(window.jemulaConstellationCounts.satellites===${expected},'Complete satellite count');
  check(window.jemulaConstellationPoints.length===${expected}+13,'Satellites and ground stations displayed');
  check(document.getElementById('target').options.length===${expected}+13,'All targets selectable');
  const viewer=window.jemulaConstellationViewer;
  viewer.scene.renderError.addEventListener((scene,error)=>testErrors.push(String(error)));
  check(viewer.entities.values.every(entity=>!entity.ellipse&&!entity.cylinder),'Unsupported beam geometry is not constructed');
  viewer.render();
  viewer.clock.shouldAnimate=false;viewer.clock.tick();
  const before=Cesium.Cartesian3.clone(window.jemulaConstellationPoints.get(0).position);
  viewer.clock.currentTime=Cesium.JulianDate.addSeconds(viewer.clock.currentTime,20,new Cesium.JulianDate());viewer.clock.tick();
  check(Cesium.Cartesian3.distance(before,window.jemulaConstellationPoints.get(0).position)>10000,'Satellites move along real traces');
  check(document.getElementById('path').textContent==='Orbits: Selected','Selected orbit enabled by default');
  check(JSON.parse(document.getElementById('orbitData').textContent).orbits[0].length>150,'Full orbit samples available');
  document.getElementById('path').click();check(document.getElementById('path').textContent==='Orbits: All','All orbits selectable');
  document.getElementById('path').click();document.getElementById('path').click();
  check(document.getElementById('beams').disabled,'Unsupported beams visible and disabled');
  document.getElementById('labels').click();document.getElementById('labels').click();
  check(document.getElementById('labels').textContent==='Labels: Off','Label modes available');
  document.getElementById('labels').click();
  document.getElementById('loop').click();check(viewer.clock.clockRange===Cesium.ClockRange.LOOP_STOP,'Loop enabled');
  document.getElementById('loop').click();check(viewer.clock.clockRange===Cesium.ClockRange.CLAMPED,'Loop disabled');
  document.getElementById('follow').click();viewer.clock.tick();document.getElementById('overview').click();
  check(testErrors.length===0,testErrors.join('; '));
  document.body.dataset.testResult='PASS';
 }catch(error){document.body.dataset.testResult='FAIL: '+error.message;}
})();`,awaitPromise:true,returnByValue:true});
  if(result.result?.exceptionDetails)throw Error(result.result.exceptionDetails.text);
  const outcome=await send('Runtime.evaluate',{expression:'document.body.dataset.testResult',returnByValue:true});
  assert.equal(outcome.result?.result?.value,'PASS');
  console.log('PASS: '+expected+' satellites, orbital motion, orbit/label/loop/follow controls, no beam geometry or render errors.');
  socket.send(JSON.stringify({id:++sequence,method:'Browser.close'}));
 }catch(error){console.error(error);process.exitCode=1;}
 finally{
  clearTimeout(deadline);socket?.close();chrome?.kill();server.close();server.closeAllConnections();
  await pause(300);
  assert.equal(path.dirname(temporary),path.resolve('results'));
  fs.rmSync(temporary,{recursive:true,force:true,maxRetries:10,retryDelay:200});
 }
})();
