// Exercise the real canvas viewer with the Sat01/Bern baseline in headless Chrome.
// Run: node tools/tests/timeline-navigation.cjs
const fs = require('node:fs');
const path = require('node:path');
const {spawnSync} = require('node:child_process');
const assert = require('node:assert/strict');
const directory = path.resolve('results/JemulaX_Sat01_Bern_RTS_CTS');
// Isolate each browser profile and page so repeated runs cannot retain stale state.
const testDirectory = fs.mkdtempSync(path.resolve('results/timeline-navigation-'));
const target = path.join(testDirectory, 'navigation-check.html');
fs.copyFileSync(path.join(directory, 'timeline.js'), path.join(testDirectory, 'timeline.js'));
const chrome = process.env.CHROME_BIN || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
let html = fs.readFileSync('simulator/engine/webui/viewer/timeline.html', 'utf8');
if (process.argv.includes('--no-theme')) {
  html = html.replace('<head>', '<head><script>window.matchMedia = undefined;</script>');
}
html = html.replace('<script src="timeline.js"></script>', `<script>
window.testLabels = [];
window.testErrors = [];
window.addEventListener('error', event => window.testErrors.push(event.message));
const originalText = CanvasRenderingContext2D.prototype.fillText;
CanvasRenderingContext2D.prototype.fillText = function(text,x,y) {
  if (/^(Ground Station |Zimmerwald|data |NAV |Sat|[0-9]+[/])/.test(text)) window.testLabels.push({text,y});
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
    check(count()==='Stations: 4/78','Transmitting and NAV stations initially visible');
    check(parseFloat(document.getElementById('zoomText').firstChild.textContent)===5,'Opening window is 5 ms');
    check(window.testLabels.some(l=>l.text==='Zimmerwald'),'NAV-only listener visible');
    check(window.testLabels.some(l=>l.text==='Ground Station Bern'),'Bern name');
    check(window.testLabels.some(l=>l.text==='Sat01'),'Satellite name');
    if (sessionStorage.expected) {
      check(document.documentElement.dataset.theme===sessionStorage.expected,'Manual theme after reload');
      sessionStorage.clear();
    } else {
      sessionStorage.expected=document.documentElement.dataset.theme==='light'?'dark':'light';
      document.getElementById('themeBtn').click();
      location.reload();
      return;
    }
    check(window.testLabels.some(l=>l.text==='10/15'),'Backoff slots and CW label');
    check(window.testLabels.some(l=>l.text==='NAV 1.588 ms'),'Zimmerwald NAV duration');
    const toggle=document.getElementById('labelsBtn');
    check(toggle.getAttribute('aria-pressed')==='true','Labels default on');
    freshLabels(); toggle.click();
    check(window.testLabels.every(l=>!l.text.startsWith('NAV ') && !l.text.startsWith('data ') && l.text!=='10/15'),'Hide event labels');
    check(window.testLabels.some(l=>l.text==='Sat01'),'Station names remain');
    freshLabels(); toggle.click();
    check(window.testLabels.some(l=>l.text==='10/15'),'Restore labels');
    const mode=document.documentElement.dataset.theme;
    if (mode==='dark') check(getComputedStyle(document.documentElement).getPropertyValue('--frame-line').trim()==='#fff','White frame borders');
    const systemMode=window.matchMedia && matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light';
    check(mode!==systemMode,'Override survives system preference');
    check(getComputedStyle(document.body).backgroundColor===(mode==='light'?'rgb(236, 236, 244)':'rgb(24, 26, 34)'),'Rendered theme');
    document.getElementById('themeBtn').click();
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
    for(const type of ['pointerdown','pointerup']) canvas.dispatchEvent(new PointerEvent(type,{clientX:rect.left+30,clientY:rect.top+65,pointerId:1,bubbles:true}));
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
    check(window.testLabels.some(label=>label.text==='Sat01' && label.y<200),'Sat01 reflows into active rows');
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
    check(window.testErrors.length===0,'No viewer JavaScript errors: '+window.testErrors.join('; '));
    document.body.dataset.testResult='PASS';
  } catch(error) {document.body.dataset.testResult='FAIL: '+error.message;}
});
</script></body>`);
fs.writeFileSync(target, html);
try {
const result = spawnSync(chrome, ['--headless', '--disable-gpu',
  '--user-data-dir='+path.join(testDirectory, 'chrome-profile'), '--window-size=1200,800',
  '--virtual-time-budget=4000', '--dump-dom', 'file:///'+target.replaceAll('\\','/')],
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
