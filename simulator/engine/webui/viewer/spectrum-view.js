/* Receiver spectrum display. Plotly is bundled locally under its MIT license. */
(function () {
  "use strict";
  const dbm = mw => 10 * Math.log10(Math.max(Number.MIN_VALUE, mw));
  const tick = ms => Math.round(ms * 1000);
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
    const y = [...new Set(bands.flatMap(band=>Array.from({length:69},(_,i)=>
      Number((band.frequency+(-.85+i*.025)*band.bandwidth).toFixed(6)))))].sort((a,b)=>a-b);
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
  const PAGE_SIZE = 1500;
  let data = {}, records = [], intervals = [], origin = 0, page = 0, visible = [], cursor = 0;
  let animation, playing = false, lastFrame = 0, ready = false, drawVersion = 0;
  let pendingData, updateTimer;
  let powerPlots = [];
  let availableChannels = new Map(), selectedReceivers = new Map(), viewBands = [];
  const camera = {eye:{x:1.55,y:1.55,z:1.05}};

  function name(id) {
    const index = (data.stations || []).indexOf(id);
    return (data.stationNames || [])[index] || `Station ${id}`;
  }

  function theme() {
    let saved;
    try { saved = localStorage.getItem("jemulax.theme"); } catch (unavailable) {}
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
    pause();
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
    pause();records=[];viewBands=[];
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
    render();
  }

  async function render() {
    if (!intervals.length) return;
    ready = false;
    document.documentElement.dataset.spectrumReady = "false";
    const version = ++drawVersion, colors = theme();
    visible = intervals.slice(page*PAGE_SIZE,(page+1)*PAGE_SIZE);
    const band = records[0], mesh = surface(visible,band.frequency,band.bandwidth,viewBands);
    // Decorative noise texture only, applied where packet energy is negligible.
    mesh.z = mesh.z.map((row,index)=>row.map((value,column)=>{
      const interval = visible[Math.floor(column/2)];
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
    {responsive:true,displaylogo:false,toImageButtonOptions:{filename:"jemulax-spectrum",format:"png",scale:2}});
    if (version !== drawVersion) return;
    const senders = [...new Set(visible.flatMap(interval => interval.packets.map(row=>row.source)))];
    const x = mesh.x;
    const palette = ["#5380a6","#729743","#aa333b","#8998a1","#cf7ca0"];
    for(const plot of powerPlots)Plotly.purge(plot);
    powerPlots=[];
    $("power").replaceChildren();
    for(const channelBand of viewBands) {
      const plot=document.createElement('div');plot.className='channelPower';
      plot.dataset.channel=String(channelBand.channel);
      $("power").append(plot);powerPlots.push(plot);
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
        {responsive:true,displaylogo:false,toImageButtonOptions:{filename:'jemulax-channel-'+channelBand.channel,format:'png',scale:2}});
      if(version!==drawVersion)return;
    }
    if (version !== drawVersion) return;
    const pages = Math.ceil(intervals.length/PAGE_SIZE);
    $("previous").disabled = page===0; $("next").disabled = page>=pages-1;
    ready = true;
    $("time").value = "0";
    inspect(visible[0].a);
    document.documentElement.dataset.spectrumReady = "true";
  }

  function intervalAt(time) {
    let low=0,high=visible.length;
    while(low<high) {const mid=(low+high)>>1;if(visible[mid].b<=time)low=mid+1;else high=mid;}
    return visible[Math.min(low,visible.length-1)];
  }

  function inspect(time) {
    if (!ready || !visible.length) return;
    cursor=time;
    const interval=intervalAt(time),hz=records[0].bandwidth*1e6;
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
    const mesh=surface([interval],records[0].frequency,records[0].bandwidth,viewBands);
    const floor=dbm(interval.noise/hz),level=dbm(interval.total/hz);
    Plotly.restyle($("surface"),{x:[mesh.y.map(()=>time)],y:[mesh.y],z:[mesh.z.map(row=>row[0])]},[1]);
    for(const plot of powerPlots)Plotly.relayout(plot,{shapes:[{type:"line",xref:"x",yref:"paper",x0:time,x1:time,y0:0,y1:1,
      line:{color:"#8998a1",width:1,dash:"dot"}}]});
  }

  function pause() {playing=false;cancelAnimationFrame(animation);$("play").textContent="Play";}
  function play(now) {
    if(!playing)return;
    if(now-lastFrame>=100) {
      const first=visible[0].a,last=visible[visible.length-1].b;
      const next=cursor+(last-first)*(now-lastFrame)/8000;
      lastFrame=now;
      inspect(Math.min(last,next));
      $("time").value=String(Math.round((Math.min(last,next)-first)/(last-first)*10000));
      if(next>=last){pause();return;}
    }
    animation=requestAnimationFrame(play);
  }
  $("play").onclick=()=>{
    if(playing){pause();return;}
    if(!ready)return;
    if(cursor>=visible[visible.length-1].b)inspect(visible[0].a);
    playing=true;lastFrame=performance.now();$("play").textContent="Pause";animation=requestAnimationFrame(play);
  };
  $("time").oninput=()=>{pause();if(visible.length)inspect(visible[0].a+(visible[visible.length-1].b-visible[0].a)*Number($("time").value)/10000);};
  $("receiver").onchange=()=>{selectedReceivers.set(Number($("channel").value),Number($("receiver").value));page=0;rebuild();};
  $("channel").onchange=updateChannels;
  $("previous").onclick=()=>{pause();page--;render();};
  $("next").onclick=()=>{pause();page++;render();};
  $("reset").onclick=()=>Plotly.relayout($("surface"),{"scene.camera":camera});
  window.addEventListener("storage",()=>render());
  const preference=window.matchMedia && matchMedia("(prefers-color-scheme: dark)");
  if(preference && preference.addEventListener)preference.addEventListener("change",()=>render());
  let topFolded=false, foldedMinimum=0, layoutFrame;
  function layoutSpectrum() {
    if(layoutFrame)return;
    layoutFrame=requestAnimationFrame(()=>{
      layoutFrame=undefined;
      // Give the 3D plot the available viewport; keep playback and power readouts visible.
      // The separate channel graphs remain in the scrollable content below.
      $("surface").style.height=topFolded
        ? Math.max(foldedMinimum,180,window.innerHeight-$("playback").offsetHeight-$("metrics").offsetHeight)+"px"
        : "";
      if(ready){Plotly.Plots.resize($("surface"));for(const plot of powerPlots)Plotly.Plots.resize(plot);}
    });
  }
  window.addEventListener("resize",layoutSpectrum);
  const detailsObserver=new ResizeObserver(layoutSpectrum);
  detailsObserver.observe($("playback"));detailsObserver.observe($("metrics"));
  window.jemulaSpectrumApply=incoming=>{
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
  window.JemulaSpectrumDebug={get intervals(){return intervals;},get records(){return records;},get bands(){return viewBands;}};
  apply(window.JEMULA_TIMELINE);
})();
