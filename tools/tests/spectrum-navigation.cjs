// Check the static spectrum viewer against recorded three-channel results.
const fs = require('node:fs');
const path = require('node:path');
const {spawnSync} = require('node:child_process');
const assert = require('node:assert/strict');
const base = path.resolve('results');
const dir = fs.mkdtempSync(path.join(base, 'spectrum-navigation-'));
const chrome = process.env.CHROME_BIN || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
try {
  const source = path.join(base, 'JemulaX_Spectrum_ThreeChannels_RTS_CTS');
  for (const name of ['timeline.js', 'plotly-3.1.0.min.js']) fs.copyFileSync(path.join(source, name), path.join(dir, name));
  fs.copyFileSync('simulator/engine/webui/viewer/spectrum-view.js', path.join(dir, 'spectrum-view.js'));
  let html = fs.readFileSync('simulator/engine/webui/viewer/spectrum.html', 'utf8');
  html = html.replace('<head>', `<head><script>
window.viewerErrors=[];
window.addEventListener('error', e=>viewerErrors.push(e.message));
window.addEventListener('unhandledrejection', e=>viewerErrors.push(String(e.reason)));
</script>`);
  html = html.replace('</body>', `<script>
window.addEventListener('load', async()=>{
  const check=(ok,message)=>{if(!ok)throw Error(message);};
  const wait=()=>new Promise(r=>setTimeout(r,100));
  try {
    for(let i=0;i<100 && !document.documentElement.dataset.spectrumReady;i++)await wait();
    check(document.documentElement.dataset.spectrumReady==='true','Spectrum renders');
    check(!document.getElementById('play') && !document.getElementById('time') && !document.getElementById('playback'),'No playback controls');
    const surface=document.getElementById('surface');
    const clock=document.getElementById('clock');
    const point=Number(surface.data[0].x[3]);
    surface.emit('plotly_click',{points:[{x:point}]});
    await wait();
    check(clock.textContent===point.toFixed(3)+' ms','Surface click inspects time');
    check(document.getElementById('previous') && document.getElementById('next'),'Time-window navigation retained');
    const normal=surface.getBoundingClientRect().height;
    window.jemulaSpectrumTop(false);await wait();
    check(document.getElementById('controls').hidden,'Fold hides selectors');
    check(surface.getBoundingClientRect().height>=normal,'Fold expands graph');
    window.jemulaSpectrumTop(true);await wait();
    check(!document.getElementById('controls').hidden,'Expand restores selectors');
    check(viewerErrors.length===0,viewerErrors.join('; '));
    document.body.dataset.testResult='PASS';
  } catch(error) {document.body.dataset.testResult='FAIL: '+error.message;}
});
</script></body>`);
  const target=path.join(dir,'spectrum.html');fs.writeFileSync(target,html);
  const run=spawnSync(chrome,['--headless','--disable-gpu','--enable-unsafe-swiftshader',
    '--user-data-dir='+path.join(dir,'profile'),'--window-size=1200,900',
    '--virtual-time-budget=15000','--dump-dom','file:///'+target.replaceAll('\\','/')],
    {encoding:'utf8',timeout:60000,maxBuffer:8*1024*1024});
  if(run.error)throw run.error;
  const outcome=(run.stdout||'').match(/data-test-result="([^"]*)"/);
  assert.equal(outcome?.[1],'PASS',outcome?.[1]||run.stderr||'Chrome did not finish');
  console.log('PASS: static spectrum, surface inspection, no playback, folding, no JavaScript errors.');
} finally {
  assert.equal(path.dirname(dir),base);
  fs.rmSync(dir,{recursive:true,force:true,maxRetries:5,retryDelay:100});
}
