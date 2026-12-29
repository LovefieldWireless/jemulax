// Exercise the real canvas viewer with the Sat01/Bern baseline in headless Chrome.
// Run: node tools/tests/timeline-navigation.cjs
const fs = require('node:fs');
const path = require('node:path');
const {spawnSync} = require('node:child_process');
const assert = require('node:assert/strict');
const directory = path.resolve(process.env.JEMULA_TEST_RESULTS || 'results','JemulaX_Sat01_Bern_RTS_CTS');
// Isolate each browser profile and page so repeated runs cannot retain stale state.
const testDirectory = fs.mkdtempSync(path.resolve('results/timeline-navigation-'));
const run = path.join(testDirectory, 'Current');
fs.mkdirSync(run);
const target = path.join(run, 'index.html');
fs.copyFileSync(path.join(directory, 'timeline.js'), path.join(run, 'timeline.js'));
if (process.argv.includes('--txop')) {
  fs.appendFileSync(path.join(run, 'timeline.js'), `
const txopFixture = window.JEMULA_TIMELINE;
txopFixture.txopFields = ['t','dur','row','peerRow','ac','ch'];
txopFixture.txops = [txopFixture.frames[0], 2, txopFixture.frames[2], 0, 2, txopFixture.frames[4]];
`);
}
const chrome = process.env.CHROME_BIN || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
let html = fs.readFileSync('simulator/engine/webui/viewer/index.html', 'utf8');
if (process.argv.includes('--no-theme')) {
  html = html.replace('<head>', '<head><script>window.matchMedia = undefined;</script>');
}
html = html.replace('<script src="timeline.js"></script>', `<script>
window.testLabels = [];
window.testAxisLabels = [];
window.testErrors = [];
window.testTxops = [];
window.testBackoffs = [];
window.testSlotDividers = [];
const originalMoveTo = CanvasRenderingContext2D.prototype.moveTo;
CanvasRenderingContext2D.prototype.moveTo = function(x,y) {
  if (this.strokeStyle==='#91acd7' || this.strokeStyle==='#5e79aa') window.testSlotDividers.push({x,y});
  return originalMoveTo.apply(this,arguments);
};
window.testFrameFills = [];
const originalFillPath = CanvasRenderingContext2D.prototype.fill;
CanvasRenderingContext2D.prototype.fill = function() {
  window.testFrameFills.push(this.fillStyle);
  return originalFillPath.apply(this,arguments);
};
const originalFill = CanvasRenderingContext2D.prototype.fillRect;
CanvasRenderingContext2D.prototype.fillRect = function(x,y,w,h) {
  if (/rgba[(].*0[.](16|22)[)]/.test(this.fillStyle)) window.testTxops.push({x,y,w,h});
  if (this.fillStyle==='#6f9be8' || this.fillStyle==='#4d78c8') window.testBackoffs.push({x,y,w,h});
  return originalFill.apply(this,arguments);
};
window.addEventListener('error', event => window.testErrors.push(event.message));
const originalText = CanvasRenderingContext2D.prototype.fillText;
CanvasRenderingContext2D.prototype.fillText = function(text,x,y) {
  if (y===22) window.testAxisLabels.push(text);
  if (/^(Ground Station |Zimmerwald|data |NAV |TXOP |Sat|[0-9]+[/])/.test(text)) window.testLabels.push({text,x,y,font:this.font,color:this.fillStyle});
  return originalText.apply(this,arguments);
};
</script><script src="timeline.js"></script>`);
html = html.replace('</body>', `<script>
window.addEventListener('load', async function() {
  const check = (value,message) => {if (!value) throw Error(message);};
  const settle = () => new Promise(resolve => setTimeout(resolve,40));
  const freshLabels = () => {window.testLabels.length=0;};
  const count = () => document.getElementById('stationsBtn').textContent;
  const scroll = document.getElementById('stationScroll');
  const canvas = document.getElementById('canvas');
  const dialog = document.getElementById('stationDialog');
  try {
    const heading = document.getElementById('scenarioTitle');
    check(heading.offsetWidth && heading.textContent==='JemulaX_Sat01_Bern_RTS_CTS','Result header shows the selected scenario');
    check(heading.closest('.scenarioHeading').textContent.startsWith('Current Scenario: '),'Scenario caption is shown');
    check(!document.getElementById('savedSimulation'),'No second scenario picker');
    const menu = document.getElementById('tabs').textContent;
    check(menu.includes('3D Spectrum') && menu.includes('3D Animation'),'View menu labels');
    check(!/Open Folder|Download kmz|Options|Grid/i.test(menu),'Top menu contains only views');
    const theme=document.getElementById('themeSelect');
    check(theme && theme.closest('#runHeader') && theme.value===document.documentElement.dataset.theme,'Theme is selected in the header');
    function switchTheme() {
      theme.value=theme.value==='dark'?'light':'dark';
      theme.dispatchEvent(new Event('change'));
    }
    check(count()==='Stations: 4/78','Transmitting and NAV stations initially visible');
    const navToggle=document.getElementById('navBtn');
    check(!navToggle.disabled && navToggle.getAttribute('aria-pressed')==='false' && !navToggle.classList.contains('on'),'NAV hidden by default, toggle available');
    navToggle.click();check(navToggle.getAttribute('aria-pressed')==='true','NAV can be enabled');
    navToggle.click();check(navToggle.getAttribute('aria-pressed')==='false','NAV can be hidden again');
    if (window.JEMULA_TIMELINE.txops) {
      check(window.testTxops.length > 0 && window.testTxops.every(rect => rect.w > 0 && rect.h === 70), 'TXOP stays within its transmitting station lane');
      // Only --txop injects a two-millisecond opportunity. The recorded
      // baseline has its own occupied duration in the first TXOP row.
      const duration=window.JEMULA_TIMELINE.txops[window.JEMULA_TIMELINE.txopFields.indexOf('dur')];
      check(window.testLabels.some(l=>l.text==='TXOP '+duration.toFixed(3)+' ms'),'TXOP occupied duration label');
      const txopText=window.testLabels.find(label=>label.text.startsWith('TXOP '));
      const dataText=window.testLabels.find(label=>label.text.startsWith('data '));
      check(dataText && txopText.font===dataText.font,'TXOP and frame label fonts match');
      check(txopText.color===(document.documentElement.dataset.theme==='dark'?'#ffffff':dataText.color),'TXOP labels are white in dark mode');
      const txopToggle=document.getElementById('txopBtn');
      check(txopToggle.getAttribute('aria-pressed')==='true','TXOPs visible by default');
      window.testTxops.length=0;freshLabels();txopToggle.click();
      check(txopToggle.getAttribute('aria-pressed')==='false','TXOP toggle switches off');
      check(window.testTxops.length===0 && !window.testLabels.some(l=>l.text.startsWith('TXOP ')),'Hide TXOP backgrounds and labels');
      check(window.testLabels.some(l=>l.text.startsWith('data ')),'Frames remain visible');
      txopToggle.click();
      check(window.testTxops.length>0 && window.testLabels.some(l=>l.text.startsWith('TXOP ')),'Restore TXOPs');
    }
    check(parseFloat(document.getElementById('zoomText').firstChild.textContent)===5,'Opening window is 5 ms');
    check(window.testLabels.some(l=>l.text==='Zimmerwald'),'NAV-only listener visible');
    check(window.testLabels.some(l=>l.text==='Ground Station Bern'),'Bern name');
    check(window.testLabels.some(l=>l.text==='Sat01'),'Satellite name');
    if (sessionStorage.expected) {
      check(document.documentElement.dataset.theme===sessionStorage.expected,'Manual theme after reload');
      sessionStorage.clear();
    } else {
      sessionStorage.expected=document.documentElement.dataset.theme==='light'?'dark':'light';
      switchTheme();
      location.reload();
      return;
    }
    const foldNames=document.getElementById('stationToggle');
    const names=document.getElementById('stationOverlay');
    check(foldNames.getAttribute('aria-expanded')==='true' && foldNames.querySelector('svg'),'Station names start visible');
    const span=document.getElementById('zoomText').textContent;
    foldNames.click();
    // Headless virtual time advances timers independently of CSS animation frames.
    names.getAnimations().forEach(animation=>animation.finish());
    check(foldNames.getAttribute('aria-expanded')==='false' && getComputedStyle(names).opacity==='0','Names slide out');
    freshLabels();window.dispatchEvent(new Event('resize'));
    check(!window.testLabels.some(l=>l.text==='Ground Station Bern'),'Hidden names stay hidden after resize');
    foldNames.click();
    check(document.getElementById('zoomText').textContent===span,'Toggling names preserves the time window');
    await new Promise(resolve=>setTimeout(resolve,3500));
    freshLabels();
    window.dispatchEvent(new Event('resize'));
    check(window.testLabels.some(l=>l.text==='Ground Station Bern' && l.x===9),'Station names stay visible after inactivity');
    check(window.testLabels.some(l=>l.text.endsWith('/15')),'Backoff slots and CW label');
    check(window.testLabels.every(l=>!l.text.startsWith('NAV ')),'NAV triangles have no labels');
    const toggle=document.getElementById('labelsBtn');
    check(toggle.getAttribute('aria-pressed')==='true','Labels default on');
    freshLabels(); toggle.click();
    check(window.testLabels.every(l=>!l.text.startsWith('NAV ') && !l.text.startsWith('TXOP ') && !l.text.startsWith('data ') && !l.text.endsWith('/15')),'Hide event labels');
    check(window.testLabels.some(l=>l.text==='Sat01'),'Station names remain');
    freshLabels(); toggle.click();
    check(window.testLabels.some(l=>l.text.endsWith('/15')),'Restore labels');
    const mode=document.documentElement.dataset.theme;
    if (mode==='dark') check(getComputedStyle(document.documentElement).getPropertyValue('--frame-line').trim()==='#fff','White frame borders');
    const systemMode=window.matchMedia && matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light';
    check(mode!==systemMode,'Override survives system preference');
    check(getComputedStyle(document.body).backgroundColor===(mode==='light'?'rgb(236, 236, 244)':'rgb(24, 26, 34)'),'Rendered theme');
    switchTheme();
    check(document.documentElement.dataset.theme!==mode,'Manual override');
    document.getElementById('stationsBtn').click();
    document.getElementById('stationsAll').click();
    document.getElementById('stationsClose').click();
    check(count()==='Stations: 78/78','All stations available');
    check(scroll.scrollHeight>scroll.clientHeight,'Vertical scrollbar has actual overflow');
    freshLabels(); scroll.scrollTop=scroll.scrollHeight; await settle();

    check(window.testLabels.some(label=>label.text==='Sat64' && label.y>=44 && label.y<canvas.clientHeight), 'Last station can be scrolled into the viewport');
    scroll.scrollTop=0; await settle();
    const rect=canvas.getBoundingClientRect();
    for(const type of ['pointerdown','pointerup']) canvas.dispatchEvent(new PointerEvent(type,{clientX:rect.left+30,clientY:rect.top+65+(window.JEMULA_TIMELINE.txops?16:0),pointerId:1,bubbles:true}));
    check(count()==='Stations: 77/78','Clicking station label hides its row');
    freshLabels(); window.jemulaApply(window.JEMULA_TIMELINE);
    check(count()==='Stations: 77/78','Hidden selection survives live snapshot');
    check(!window.testLabels.some(label=>label.text==='Ground Station Bern'),'Hidden row no longer drawn');
    document.getElementById('stationsBtn').click();
    check(dialog.open,'Station picker opens');
    check(document.querySelectorAll('#stationList input').length===78,'Every station can be restored');
    const first=document.querySelector('#stationList input'); first.click();
    check(count()==='Stations: 78/78','Checkbox restores hidden row');
    freshLabels(); document.getElementById('stationsActive').click();
    check(count()==='Stations: 4/78','Active filter includes both NAV listeners');
    check(scroll.scrollHeight===scroll.clientHeight,'Filtering compacts rows and removes vertical overflow');
    check(window.testLabels.some(label=>label.text==='Sat01' && label.y<44+4*(60+(window.JEMULA_TIMELINE.txops?16:0))),'Sat01 reflows into active rows');
    document.getElementById('stationsAll').click();
    check(count()==='Stations: 78/78','Show all restores every station');
    document.getElementById('stationsClose').click();
    check(!dialog.open,'Done closes picker');
    const before=scroll.scrollTop;
    canvas.dispatchEvent(new WheelEvent('wheel',{deltaY:240,bubbles:true,cancelable:true}));
    check(scroll.scrollTop>before,'Mouse wheel scrolls vertically');
    const previous=scroll.scrollTop;
    document.dispatchEvent(new KeyboardEvent('keydown',{key:'ArrowDown',bubbles:true,cancelable:true}));
    check(scroll.scrollTop>previous,'ArrowDown scrolls vertically');
    const zoomLabel=document.getElementById('zoomText'), zoomEdit=document.getElementById('zoomInput');
    function typeZoom(value,key='Enter') {
      zoomLabel.click();
      check(!zoomEdit.hidden && document.activeElement===zoomEdit,'Zoom input receives focus');
      zoomEdit.value=value;
      zoomEdit.dispatchEvent(new KeyboardEvent('keydown',{key,bubbles:true,cancelable:true}));
      check(zoomEdit.hidden && !zoomLabel.hidden,'Zoom editor closes');
    }
    for(const [value,label] of [['100 us','100 µs'],['250 μs','250 µs'],['5ms','5.0 ms'],
                               ['2 s','2.0 s'],['1 min','1.0 min'],['0.5 h','30 min'],['1h','1.0 h'],
                               ['2','2.0 ms'],['1e2us','100 µs']]) {
      typeZoom(value);
      check(zoomLabel.firstChild.textContent===label,'Typed zoom '+value+' gives '+label);
    }
    const unchanged=zoomLabel.textContent;
    for(const value of ['nonsense','0ms','-1s','Infinity s','5 minutes','1ms junk','1e999h']) {
      typeZoom(value);
      check(zoomLabel.textContent===unchanged,'Ignore invalid zoom '+value);
    }
    typeZoom('2 h','Escape');
    check(zoomLabel.textContent===unchanged,'Escape cancels typed zoom');
    // A long frame must keep its label at the visible left edge while panning.
    const original=window.JEMULA_TIMELINE;
    const fw=original.frameFields.length;
    let firstData;
    for(let i=0;i<original.frames.length;i+=fw) {
      if(original.labels[original.frames[i+5]]==='data') {firstData=original.frames.slice(i,i+fw);break;}
    }
    check(firstData,'DATA frame available for pan check');
    const station=firstData[2];firstData[2]=0;
    const later=firstData.slice();later[0]+=20;later[8]+=1;
    window.testBackoffs.length=0;
    window.jemulaApply({...original,stations:[original.stations[station]],stationNames:[original.stationNames[station]],
      frames:[...firstData,...later],backoffs:[firstData[0]+firstData[1]+0.1,0.018,0,1,7,0.063,firstData[4]],navs:[],txops:[]});
    scroll.scrollTop=0;typeZoom('5ms');
    const pan=document.getElementById('scrollbar');pan.value=Math.ceil((firstData[0]+firstData[1]*0.2)/(later[0]+later[1])*100000);pan.dispatchEvent(new Event('input'));
    freshLabels();window.dispatchEvent(new Event('resize'));await settle();
    const frameText='data '+firstData[8];
    const beforePan=window.testLabels.find(label=>label.text===frameText);
    check(beforePan,'Frame label visible before pan');
    const title=window.testLabels.find(l=>l.text===original.stationNames[station]);
    check(title && title.x===9 && beforePan.x===2,
      'Station names overlay the timeline and leave the full width for packets');
    freshLabels();document.dispatchEvent(new KeyboardEvent('keydown',{key:'ArrowRight',bubbles:true,cancelable:true}));
    const afterPan=window.testLabels.find(label=>label.text===frameText);
    check(afterPan && afterPan.x===beforePan.x,'Frame label sticks to visible left edge while frame scrolls');
    check(window.testBackoffs.some(rect=>rect.w>0 && rect.w<10),'Short nonzero countdown remains visible below ten pixels');
    check(window.testSlotDividers.length>0,'Contention window has visible slot dividers');
    const frameMode=document.getElementById('framesBtn');
    check(frameMode.textContent==='Frames: channel','Channel coloring is the default');
    freshLabels();window.testFrameFills.length=0;frameMode.click();
    const phyFill=window.testFrameFills[0];
    check(frameMode.textContent==='Frames: PHY mode' && window.testLabels.some(l=>l.text===frameText),'PHY-mode coloring retains frame labels');
    frameMode.click();check(frameMode.textContent==='Frames: outline','Outline mode retained');
    freshLabels();frameMode.click();
    check(frameMode.textContent==='Frames: hidden' && !window.testLabels.some(l=>l.text.startsWith('data ')),'Hidden mode retained');
    window.testFrameFills.length=0;frameMode.click();check(frameMode.textContent==='Frames: channel','Cycle restores channel coloring');
    check(phyFill && window.testFrameFills[0] && phyFill!==window.testFrameFills[0],'PHY and channel modes use different frame fills');
    window.jemulaApply({...original,packets:false,frames:[],backoffs:[],navs:[],txops:[]});
    let viewItems=Array.from(document.querySelectorAll('#tabs [role="menuitem"]'));
    check(viewItems[0].textContent==='Timeline' && viewItems[0].disabled,'Missing timeline remains visible and disabled');
    check(viewItems[0].title.includes('not recorded'),'Disabled timeline explains why');
    check(document.querySelector('#tabs .currentView').textContent===original.plots[0].title,'First plot opens with correct menu selection');
    const delayTab=viewItems.findIndex(item=>item.textContent==='Delay');
    check(delayTab>0,'Delay menu entry available');window.jemulaSelectTab(delayTab);
    check(document.querySelector('#tabs .currentView').textContent==='Delay','Plot indices stay correct without timeline data');
    window.jemulaSelectTab(0);
    check(document.querySelector('#tabs .currentView').textContent==='Delay','Disabled timeline cannot be selected');
    window.jemulaApply({...original,packets:false,frames:[],backoffs:[],navs:[],txops:[],plots:[]});
    check(Array.from(document.querySelectorAll('#tabs [role="menuitem"]')).some(item=>item.textContent==='Timeline' && item.disabled),'Timeline remains visible when there are no plots');
    window.jemulaApply(original);window.jemulaSelectTab(0);
    check(!document.querySelector('#tabs [role="menuitem"]').disabled,'Recorded timeline becomes selectable again');
    check(window.jemulaGridEnabled(),'Grid visible by default');
    const gridItem=document.querySelector('#toolbar #gridBtn');
    check(gridItem && gridItem.getAttribute('aria-pressed')==='true','Timeline grid button is enabled');
    window.testAxisLabels.length=0;gridItem.click();
    check(!window.jemulaGridEnabled() && !window.testAxisLabels.length && gridItem.getAttribute('aria-pressed')==='false','Grid hides time labels');
    gridItem.click();
    check(window.jemulaGridEnabled() && window.testAxisLabels.length>0,'Grid restores time labels');
    window.jemulaSelectTab(delayTab);
    check(!gridItem.offsetWidth,'Grid hidden outside Timeline');
    window.jemulaSelectTab(0);
    check(gridItem.offsetWidth,'Grid restored in Timeline');
    check(window.testErrors.length===0,'No viewer JavaScript errors: '+window.testErrors.join('; '));
    const empty={...original,scenario:'empty.xml',packets:false,plots:[],spectrumEnabled:false,animationFile:''};
    window.jemulaApply(empty);
    const plots=document.getElementById('plots');
    check(!plots.hidden && plots.textContent==='(results not available)','No view is available');
    check(!document.querySelector('#tabs .currentView'),'No disabled view appears selected');
    const disabled=[...document.querySelectorAll('#tabs .viewMenuPanel button:disabled')].map(el=>el.textContent);
    check(disabled.join('|')==='Timeline|Throughput|Delay|3D Spectrum|3D Animation','All standard views stay listed');
    const center=el=>{const r=el.getBoundingClientRect();return r.top+r.height/2;};
    check(Math.abs(center(plots)-center(plots.firstElementChild))<2,'Empty message is centered');
    const selected=()=>document.querySelector('#tabs .currentView')?.textContent;
    window.jemulaApply({...empty,animationFile:'animation/check.html'});
    check(selected()==='3D Animation' && !document.getElementById('animation').hidden,'Animation alone opens directly');
    window.jemulaApply({...empty,spectrumEnabled:true,animationFile:'animation/check.html'});
    check(selected()==='3D Spectrum' && !document.getElementById('spectrum').hidden,'First available 3D view opens');
    window.jemulaApply({...empty,spectrumEnabled:true,plots:[{title:'Delay',series:[]}]});
    check(selected()==='Delay' && !plots.hidden,'Delay opens before 3D views');
    window.jemulaApply({...empty,animationFile:'animation/check.html',plots:[{title:'Throughput',series:[{x:[0],y:[0]}]}]});
    check(selected()==='Throughput','First available plot opens even with zero values');
    window.jemulaApply({...original,animationFile:'animation/check.html'});
    check(selected()==='Timeline','Recorded timeline comes first');
    document.body.dataset.testResult='PASS';
  } catch(error) {document.body.dataset.testResult='FAIL: '+error.message;}
});
</script></body>`);
fs.writeFileSync(target, html);
try {
const result = spawnSync(chrome, ['--headless', '--disable-gpu',
  '--user-data-dir='+path.join(testDirectory, 'chrome-profile'), '--window-size=1200,800',
  '--virtual-time-budget=8500', '--dump-dom', 'file:///'+target.replaceAll('\\','/')],
  {encoding:'utf8',timeout:30000,maxBuffer:4*1024*1024});
if (result.error) throw result.error;
const outcome = (result.stdout || '').match(/data-test-result="([^"]*)"/);
assert.equal(outcome?.[1], 'PASS', outcome?.[1] || result.stderr || 'Chrome did not complete the checks');
console.log('PASS: scroll to last station, hide/reflow, live snapshot, checkbox restore, active station filter, show all, wheel, keyboard, no JavaScript errors.');

} finally {
  // Only remove the one directory created by this invocation.
  assert.equal(path.dirname(testDirectory), path.resolve('results'));
  fs.rmSync(testDirectory, {recursive:true,force:true,maxRetries:5,retryDelay:100});
}
