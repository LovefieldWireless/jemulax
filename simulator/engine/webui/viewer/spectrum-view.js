/* Receiver spectrum display. Plotly is bundled locally under its MIT license. */
(function () {
  "use strict";
  const dbm = mw => 10 * Math.log10(Math.max(Number.MIN_VALUE, mw));
  const tick = ms => Math.round(ms * 1000);
  // 5% bandwidth steps include the centre and both envelope breakpoints.
  const FREQUENCY_SAMPLES = 35;
  const PALETTE = ["#000060", "#0000cc", "#0055ff", "#00ccff", "#00ffcc",
    "#55ff00", "#ddff00", "#ffff00", "#ff9900", "#ff2200", "#a00000"];

  function signals(data, receiver, channel) {
    const a = data.spectrum || [], width = (data.spectrumFields || []).length;
    const result = [];
    if (width !== 11) return result;
    for (let i = 0; i < a.length; i += width) {
      if (a[i + 2] !== receiver || a[i + 3] !== channel) continue;
      result.push({start:tick(a[i]), end:tick(a[i]) + tick(a[i + 1]), receiver:a[i + 2],
        channel:a[i + 3], source:a[i + 4], type:(data.labels || [])[a[i + 5]] || "packet",
        sequence:a[i + 6], power:a[i + 7], noise:a[i + 8], frequency:a[i + 9], bandwidth:a[i + 10]});
    }
    return result;
  }

  /** Exact half-open interval sweep, using scheduler microseconds as map keys. */
  function steps(records, endMs, cutMs, noiseMw) {
    if (!records.length) return {segments:[], origin:0};
    const origin = records.reduce((min,row) => Math.min(min,row.start), Infinity);
    const last = records.reduce((max,row) => Math.max(max,row.end), origin);
    const padding = Math.max(1, Math.round((last - origin) * 0.04));
    const begin = Math.max(0, origin - padding);
    const horizon = Math.min(Number.isFinite(endMs) ? tick(endMs) : Infinity,
      Number.isFinite(cutMs) ? tick(cutMs) : Infinity, last + padding);
    if (horizon <= begin) return {segments:[], origin};
    const events = new Map(), active = new Map(), segments = [];
    function at(time) {
      if (!events.has(time)) events.set(time, {starts:[], ends:[]});
      return events.get(time);
    }
    at(begin); at(horizon);
    records.forEach((row,index) => {
      if (row.end <= row.start || row.start >= horizon) return;
      at(row.start).starts.push([index,row]);
      at(Math.min(row.end,horizon)).ends.push(index);
    });
    const times = [...events.keys()].filter(t => t >= begin && t <= horizon).sort((a,b) => a - b);
    const noise = noiseMw === undefined ? records[0].noise : noiseMw;
    for (let i = 0; i < times.length - 1; i++) {
      const time = times[i], event = events.get(time);
      for (const id of event.ends) active.delete(id);
      for (const [id,row] of event.starts) active.set(id,row);
      const packets = [...active.values()].sort((a,b) => a.source - b.source || a.sequence - b.sequence || a.start - b.start);
      const power = packets.reduce((sum,row) => sum + row.power, 0);
      segments.push({a:(time-origin)/1000, b:(times[i+1]-origin)/1000, power, noise, total:noise+power, packets});
    }
    return {segments, origin};
  }

  // Illustrative OFDM-like envelope, not a standards-compliant spectral mask.
  // Flat over 90% of nominal bandwidth; cosine shoulders end at 140%.
  function envelope(offset, bandwidth) {
    const distance = Math.abs(offset)/bandwidth;
    if (distance <= .45) return 1;
    if (distance >= .7) return 0;
    return .5*(1+Math.cos(Math.PI*(distance-.45)/.25));
  }

  function surface(segments, frequency, bandwidth, selectedBands) {
    const bands = selectedBands || [{frequency,bandwidth}];
    const y = [...new Set(bands.flatMap(band=>Array.from({length:FREQUENCY_SAMPLES},(_,i)=>
      Number((band.frequency+(-.85+1.7*i/(FREQUENCY_SAMPLES-1))*band.bandwidth).toFixed(6)))))].sort((a,b)=>a-b);
    const x = [], hover = [];
    const density = f => {
      const band = bands.reduce((near,band)=>Math.abs(band.frequency-f)<Math.abs(near.frequency-f)?band:near,bands[0]);
      return (band.noise === undefined ? segments[0].noise : band.noise)/(band.bandwidth*1e6);
    };
    const z = y.map(f=>segments.flatMap(interval=>{
      let energy = 0;
      if (selectedBands) for (const packet of interval.packets)
        energy += packet.power/(1.15*packet.bandwidth*1e6)*envelope(f-packet.frequency,packet.bandwidth);
      else energy = interval.power/(1.15*bandwidth*1e6)*envelope(f-frequency,bandwidth);
      const level = dbm(density(f)+energy);
      return [level,level];
    }));
    for (const interval of segments) {
      x.push(interval.a,interval.b);
      const detail = `${interval.packets.length} active packet(s)<br>${selectedBands && bands.length>1?"Combined":"Total"} ${dbm(interval.total).toFixed(2)} dBm`;
      hover.push(detail,detail);
    }
    return {x,y,z,customdata:y.map(()=>hover),noiseDensity:y.map(density),
      floor:Math.min(...y.map(f=>dbm(density(f)))),
      ceiling:z.reduce((max,row)=>Math.max(max,...row),-Infinity)};
  }

  const math = {dbm, signals, steps, surface, envelope, PALETTE};
  if (typeof module !== "undefined" && module.exports) module.exports = math;
  if (typeof window === "undefined" || typeof document === "undefined") return;
  window.JemulaSpectrumMath = math;

  const $ = id => document.getElementById(id);
  // Each interval contributes two vertices per frequency sample. Limit the
  // surface size across all bands without averaging away short packets.
  const MAX_SURFACE_POINTS = 14000;
  let pageSize=1, pages=0;
  let data = {}, records = [], intervals = [], origin = 0, page = 0, visible = [];
  let ready = false, drawVersion = 0;
  let busy=false, drawTimer, pendingDraw=false;
  let pendingData, updateTimer;
  let powerPlots = [];
  let availableChannels = new Map(), selectedReceivers = new Map(), viewBands = [];
  const camera = {eye:{x:1.55,y:1.55,z:1.05}};

  function name(id) {
    const index = (data.stations || []).indexOf(id);
    return (data.stationNames || [])[index] || `Station ${id}`;
  }

  let parentTheme;
  function theme() {
    let saved;
    try { saved = localStorage.getItem("jemulax.theme"); } catch (unavailable) {}
    if (parentTheme) saved = parentTheme;
    const dark = saved === "dark" || (saved !== "light" && window.matchMedia && matchMedia("(prefers-color-scheme: dark)").matches);
    document.documentElement.dataset.theme = dark ? "dark" : "light";
    return {bg:dark?"#181a22":"#f6f6fb", ink:dark?"#e8eaf2":"#1a1c24", grid:dark?"#52606b":"#ccd5d9"};
  }

  function apply(incoming) {
    data = incoming || {};
    const raw=data.spectrum||[], width=(data.spectrumFields||[]).length;
    availableChannels = new Map();
    if(width===11)for(let i=0;i<raw.length;i+=width) {
      if(!availableChannels.has(raw[i+3]))availableChannels.set(raw[i+3],new Set());
      availableChannels.get(raw[i+3]).add(raw[i+2]);
    }
    const previous=$('channel').value;
    $('channel').replaceChildren();
    if(availableChannels.size>1)$('channel').add(new Option('All channels','all'));
    for(const ch of [...availableChannels.keys()].sort((a,b)=>a-b))$('channel').add(new Option(String(ch),String(ch)));
    if(previous==='all'&&availableChannels.size>1 || availableChannels.has(Number(previous)))$('channel').value=previous;
    $('main').hidden=!availableChannels.size;$('empty').hidden=!!availableChannels.size;
    $('empty').textContent=data.spectrumEnabled?'Waiting for received packet energy…':'This run did not record spectrum data. Enable recordSpectrum with power reception and rerun.';
    if(availableChannels.size)updateChannels();
  }

  function receiverOptions(select,channel) {
    select.replaceChildren();
    const receivers=availableChannels.get(channel);
    for(const id of [...receivers].sort((a,b)=>a-b))select.add(new Option(name(id),String(id)));
    if(receivers.has(selectedReceivers.get(channel)))select.value=String(selectedReceivers.get(channel));
    selectedReceivers.set(channel,Number(select.value));
  }

  function updateChannels() {

    const all=$('channel').value==='all';
    $('receiver').disabled=all;
    $('receiver').parentElement.hidden=all;
    $('locations').replaceChildren();$('locations').hidden=!all;
    if(all)for(const channel of [...availableChannels.keys()].sort((a,b)=>a-b)) {
      const label=document.createElement('label'),select=document.createElement('select');
      label.append(`Channel ${channel} at `,select);
      select.setAttribute('aria-label',`Station for channel ${channel}`);
      receiverOptions(select,channel);
      select.onchange=()=>{selectedReceivers.set(channel,Number(select.value));page=0;rebuild();};
      $('locations').append(label);
    }
    else receiverOptions($('receiver'),Number($('channel').value));
    page=0;rebuild();
  }

  function rebuild() {
    records=[];viewBands=[];
    const channels=$('channel').value==='all'?[...availableChannels.keys()].sort((a,b)=>a-b):[Number($('channel').value)];
    for(const channel of channels) {
      const receiver=selectedReceivers.get(channel), rows=signals(data,receiver,channel);
      if(!rows.length)continue;
      for(const row of rows)records.push(row);
      viewBands.push({channel,receiver,frequency:rows[0].frequency,bandwidth:rows[0].bandwidth,noise:rows[0].noise});
    }
    const noise=viewBands.reduce((sum,band)=>sum+band.noise,0);
    const sweep=steps(records,data.spectrumEndMs,data.spectrumCutMs,noise);
    intervals=sweep.segments;origin=sweep.origin;
    pageSize=Math.max(1,Math.floor(MAX_SURFACE_POINTS/(2*FREQUENCY_SAMPLES*viewBands.length)));
    pages=Math.ceil(intervals.length/pageSize);
    const windows=$("window");
    windows.hidden=pages<=1;
    windows.replaceChildren();
    if(pages>1) {
      const options=document.createDocumentFragment();
      for(let i=0;i<pages;i++){
        const first=intervals[i*pageSize],last=intervals[Math.min((i+1)*pageSize,intervals.length)-1];
        options.append(new Option((i+1)+" / "+pages+" · "+first.a.toFixed(3)+"–"+last.b.toFixed(3)+" ms",i));
      }
      windows.append(options);
    }
    render();
  }

  function render() {
    if (!intervals.length) return;
    page=Math.min(pages-1,Math.max(0,page));
    $("previous").disabled=page===0;
    $("next").disabled=page===pages-1;
    $("window").value=String(page);
    ready = false;
    document.documentElement.dataset.spectrumReady = "false";
    drawVersion++;
    pendingDraw=true;
    scheduleDraw();
  }

  // Plotly mutates the graph during react/restyle. Never run two updates on
  // the same graph at once, even when a user switches receivers rapidly.
  function scheduleDraw() {
    clearTimeout(drawTimer);
    if(!pendingDraw || busy || document.hidden || !innerWidth || !innerHeight) return;
    drawTimer=setTimeout(async()=>{
      if(busy || document.hidden || !innerWidth || !innerHeight) return;
      pendingDraw=false;
      busy=true;
      const version=drawVersion;
      try {
        $("empty").hidden=true;
        await draw(version);
      } catch(error) {
        console.error(error);
        $("empty").textContent="Could not draw the spectrum. Choose another window or reset the view.";
        $("empty").hidden=false;
        document.documentElement.dataset.spectrumReady="error";
      } finally {
        busy=false;
        scheduleDraw();
      }
    },40);
  }

  async function draw(version) {
    const colors=theme();
    visible = intervals.slice(page*pageSize,(page+1)*pageSize);
    const band = records[0], mesh = surface(visible,band.frequency,band.bandwidth,viewBands);
    // Decorative noise texture only, applied where packet energy is negligible.
    mesh.z = mesh.z.map((row,index)=>row.map((value,column)=>{
      const floor = dbm(mesh.noiseDensity[index]);
      if (value > floor+.001) return value;
      const seed = Math.sin(mesh.x[column]*173.17+mesh.y[index]*71.37)*43758.5453;
      return value+.7*((seed-Math.floor(seed))-.5);
    }));
    const colorscale = PALETTE.map((color,index) => [index/(PALETTE.length-1),color]);
    const axis = title => ({title:{text:title},gridcolor:colors.grid,zeroline:false,showbackground:true,backgroundcolor:colors.bg});
    const key = `${viewBands.map(b=>b.channel+":"+b.receiver).join("/")}/${page}`;
    await Plotly.react($("surface"), [{type:"surface",x:mesh.x,y:mesh.y,z:mesh.z,customdata:mesh.customdata,
      colorscale,cmin:mesh.floor-1,cmax:Math.max(mesh.floor+1,mesh.ceiling),
      colorbar:{title:{text:"PSD<br>dBm/Hz"},thickness:15,len:.75},
      lighting:{ambient:.85,diffuse:.65,specular:.1,roughness:.9},
      hovertemplate:"Time %{x:.3f} ms<br>Frequency %{y:.3f} MHz<br>PSD %{z:.2f} dBm/Hz<br>%{customdata}<extra></extra>"},
      {type:"scatter3d",mode:"lines",x:[],y:[],z:[],line:{color:colors.ink,width:5},hoverinfo:"skip",showlegend:false}],
    {paper_bgcolor:colors.bg,font:{color:colors.ink},margin:{l:4,r:45,t:10,b:0},uirevision:key,
      scene:{xaxis:axis("Time from first arrival (ms)"),yaxis:axis("Frequency (MHz)"),zaxis:axis("PSD (dBm/Hz)"),
        aspectmode:"manual",aspectratio:{x:1.65,y:1,z:.9},camera}},
    {plotGlPixelRatio:1,displaylogo:false,toImageButtonOptions:{filename:"jemulax-spectrum",format:"png",scale:2}});
    if (version !== drawVersion) return;
    const x = mesh.x;
    const palette = ["#5380a6","#729743","#aa333b","#8998a1","#cf7ca0"];
    while(powerPlots.length>viewBands.length) {
      const plot=powerPlots.pop();
      Plotly.purge(plot);
      plot.remove();
    }
    for(const [index,channelBand] of viewBands.entries()) {
      let plot=powerPlots[index];
      if(!plot) {
        plot=document.createElement('div');plot.className='channelPower';
        $("power").append(plot);powerPlots.push(plot);
      }
      plot.dataset.channel=String(channelBand.channel);
      const channelPackets=visible.map(interval=>interval.packets.filter(row=>row.channel===channelBand.channel));
      const channelSenders=[...new Set(channelPackets.flatMap(packets=>packets.map(row=>row.source)))];
      const totals=channelPackets.flatMap(packets=>{
        const power=channelBand.noise+packets.reduce((sum,row)=>sum+row.power,0);
        return [dbm(power),dbm(power)];
      });
      const curves=[{type:'scatter',mode:'lines',name:'Total',x,y:totals,line:{color:'#dea954',width:3}},
        {type:'scatter',mode:'lines',name:'Noise',x,y:x.map(()=>dbm(channelBand.noise)),line:{color:colors.ink,width:1,dash:'dot'}}];
      channelSenders.slice(0,12).forEach((source,index)=>{
        const values=channelPackets.flatMap(packets=>{
          const power=channelBand.noise+packets.filter(row=>row.source===source).reduce((sum,row)=>sum+row.power,0);
          return [dbm(power),dbm(power)];
        });
        curves.push({type:'scatter',mode:'lines',name:`${name(source)} + noise`,x,y:values,
          line:{color:palette[index%palette.length],width:1.5}});
      });
      curves.forEach(curve=>curve.hovertemplate="%{x:.3f} ms<br>%{y:.2f} dBm<extra>%{fullData.name}</extra>");
      await Plotly.react(plot,curves,{paper_bgcolor:colors.bg,plot_bgcolor:colors.bg,font:{color:colors.ink},
        title:{text:`Channel ${channelBand.channel} · ${name(channelBand.receiver)}`,x:.08,font:{size:14}},
        margin:{l:65,r:20,t:75,b:55},uirevision:key+'/'+channelBand.channel,legend:{orientation:'h',y:1.15},
        xaxis:{title:{text:'Time from first arrival (ms)'},gridcolor:colors.grid,range:[x[0],x[x.length-1]]},
        yaxis:{title:{text:'Channel power (dBm)'},gridcolor:colors.grid},shapes:[]},
        {displaylogo:false,toImageButtonOptions:{filename:'jemulax-channel-'+channelBand.channel,format:'png',scale:2}});
      if(version!==drawVersion)return;
    }
    if (version !== drawVersion) return;
    ready = true;
    if (!$("surface").jemulaInspectBound) {
      $("surface").on("plotly_click", event => {
        const time = Number(event.points?.[0]?.x);
        if (Number.isFinite(time)) inspect(time);
      });
      $("surface").jemulaInspectBound = true;
    }
    // The initial readout does not need another full WebGL update.
    inspect(visible[0].a,false);
    document.documentElement.dataset.spectrumReady = "true";
  }

  function intervalAt(time) {
    let low=0,high=visible.length;
    while(low<high) {const mid=(low+high)>>1;if(visible[mid].b<=time)low=mid+1;else high=mid;}
    return visible[Math.min(low,visible.length-1)];
  }

  async function inspect(time,mark=true) {
    if (!ready || !visible.length || (mark && busy)) return;
    const interval=intervalAt(time);
    $("clock").textContent=`${time.toFixed(3)} ms`;
    $("total").textContent=`${dbm(interval.total).toFixed(2)} dBm`;
    $("signal").textContent=interval.power>0?`${dbm(interval.power).toFixed(2)} dBm`:"None";
    $("noise").textContent=`${dbm(interval.noise).toFixed(2)} dBm`;
    $("packets").replaceChildren();
    for(const packet of interval.packets) {
      const row=document.createElement("tr");
      for(const text of [`Ch ${packet.channel} · ${name(packet.source)} · ${packet.type.toUpperCase()} #${packet.sequence}`,
        `${dbm(packet.power).toFixed(2)} dBm`,`${((packet.start-origin)/1000).toFixed(3)} ms`,
        `${((packet.end-origin)/1000).toFixed(3)} ms`]) {
        const cell=document.createElement("td");cell.textContent=text;row.appendChild(cell);
      }
      $("packets").appendChild(row);
    }
    if(!interval.packets.length) {
      const row=document.createElement("tr"),cell=document.createElement("td");cell.colSpan=4;
      cell.textContent="No packet energy at this instant";row.appendChild(cell);$("packets").appendChild(row);
    }
    if(!mark) return;
    busy=true;
    try {
      const mesh=surface([interval],records[0].frequency,records[0].bandwidth,viewBands);
      await Promise.all([
        Plotly.restyle($("surface"),{x:[mesh.y.map(()=>time)],y:[mesh.y],z:[mesh.z.map(row=>row[0])]},[1]),
        ...powerPlots.map(plot=>Plotly.relayout(plot,{shapes:[{type:"line",xref:"x",yref:"paper",x0:time,x1:time,y0:0,y1:1,
          line:{color:"#8998a1",width:1,dash:"dot"}}]}))
      ]);
    } finally {
      busy=false;
      scheduleDraw();
    }
  }

  $("receiver").onchange=()=>{selectedReceivers.set(Number($("channel").value),Number($("receiver").value));page=0;rebuild();};
  $("channel").onchange=updateChannels;
  $("window").onchange=()=>{page=Number($("window").value);render();};
  $("previous").onclick=()=>{page--;render();};
  $("next").onclick=()=>{page++;render();};
  $("reset").onclick=()=>{
    if(!busy && ready) Plotly.relayout($("surface"),{"scene.camera":camera});
    else if(!busy) render();
  };
  window.addEventListener("storage",e=>{if(e.key==="jemulax.theme" && !parentTheme)render();});
  document.addEventListener("visibilitychange",scheduleDraw);
  const preference=window.matchMedia && matchMedia("(prefers-color-scheme: dark)");
  if(preference && preference.addEventListener)preference.addEventListener("change",()=>render());
  let topFolded=false, foldedMinimum=0, layoutFrame;
  function layoutSpectrum() {
    if(layoutFrame)return;
    layoutFrame=requestAnimationFrame(()=>{
      layoutFrame=undefined;
      // Give the 3D plot the available viewport; keep power readouts visible.
      // The separate channel graphs remain in the scrollable content below.
      $("surface").style.height=topFolded
        ? Math.max(foldedMinimum,180,window.innerHeight-$("metrics").offsetHeight)+"px"
        : "";
      if(!innerWidth || !innerHeight || document.hidden)return;
      if(pendingDraw) scheduleDraw();
      if(ready && !busy)for(const plot of [$("surface"),...powerPlots]){
        if(plot.clientWidth!==plot._fullLayout?.width || plot.clientHeight!==plot._fullLayout?.height)
          Plotly.Plots.resize(plot).catch(error=>{if(plot.clientWidth && plot.clientHeight)console.warn(error);});
      }
    });
  }
  window.addEventListener("resize",layoutSpectrum);
  const detailsObserver=new ResizeObserver(layoutSpectrum);
  detailsObserver.observe($("metrics"));
  window.jemulaSpectrumApply=incoming=>{
    // Console snapshots append energy events. Skip unchanged recordings
    // during the long orbit that follows a short packet exchange.
    if(data.runStartedAt && incoming.runStartedAt===data.runStartedAt &&
       incoming.spectrum?.length===data.spectrum?.length &&
       incoming.spectrumCutMs===data.spectrumCutMs) return;
    pendingData=incoming;
    clearTimeout(updateTimer);
    updateTimer=setTimeout(()=>apply(pendingData),100);
  };
  window.jemulaSpectrumTop=open=>{
    if(!open && !topFolded)foldedMinimum=$("surface").offsetHeight+$("controls").offsetHeight;
    topFolded=!open;
    $("controls").hidden=!open;
    layoutSpectrum();
  };
  window.jemulaSpectrumTheme=()=>render();
  if (location.protocol==="file:" && window.parent!==window) {
    window.addEventListener("message",event=>{
      if (event.source!==window.parent || typeof event.data?.jemulaSpectrumTop!=="boolean") return;
      window.jemulaSpectrumTop(event.data.jemulaSpectrumTop);
      const mode=event.data.theme;
      if (mode==="light" || mode==="dark") {
        parentTheme=mode;
        if (document.documentElement.dataset.theme!==mode) render();
      }
    });
  }
  window.JemulaSpectrumDebug={get intervals(){return intervals;},get records(){return records;},get bands(){return viewBands;}};
  apply(window.JEMULA_TIMELINE);
})();
