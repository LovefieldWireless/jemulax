// One store per browser origin, shared by all Earth exports. Persist the
// original compressed responses, not decoded pixel buffers or scenario data.
function sharedTileCache(report) {
  const limit=2048, clearMemory=[];
  let generation=0, connection;
  function open() {
    return new Promise((resolve,reject)=>{
      const request=indexedDB.open('jemulax-earth-tiles',1);
      request.onupgradeneeded=()=>{
        const tiles=request.result.createObjectStore('tiles',{keyPath:'url'});
        tiles.createIndex('stored','stored');
      };
      request.onblocked=request.onerror=()=>reject();
      request.onsuccess=()=>resolve(request.result);
    });
  }

  // A browser may disable storage for a file URL, in private mode or if
  // its disk quota is exhausted. The viewer still has the in-memory cache.
  async function transact(mode,work) {
    try {
      connection??=open();
      const db=await connection;
      return await new Promise((resolve,reject)=>{
        const tx=db.transaction('tiles',mode);
        const request=work(tx.objectStore('tiles'));
        tx.oncomplete=()=>resolve(request?.result);
        tx.onabort=()=>reject(tx.error);
      });
    } catch {
      report(null);
      return undefined;
    }
  }

  async function refresh() {
    const count=await transact('readonly',tiles=>tiles.count());
    if(count!==undefined) report(count);
  }
  function clearLocal() {
    generation++;
    for(const clear of clearMemory) clear();
  }
  // Notify other open viewers when the user clears the shared tiles.
  let channel;
  try {
    channel=new BroadcastChannel('jemulax-earth-tiles');
    channel.onmessage=event=>{
      if(event.data==='clear') clearLocal();
      refresh();
    };
  } catch { /* Some file viewers disable cross-tab messaging. */ }

  async function clear() {
    clearLocal();
    await transact('readwrite',tiles=>tiles.clear());
    channel?.postMessage('clear');
    await refresh();
  }
  async function get(url) {
    const entry=await transact('readonly',tiles=>tiles.get(url));
    return entry && entry.expires>Date.now() ? entry.blob : null;
  }
  let timer;
  async function put(url,blob,headers,version) {
    const policy=headers.get('Cache-Control')||'';
    const vector=url.endsWith('.pbf');
    if(/no-store|no-cache/i.test(policy) || version!==generation || blob.size>(/\.(b3dm|i3dm|glb)$/.test(url)?4096:vector?2048:512)*1024) return;
    const seconds=Number(policy.match(/max-age\s*=\s*(\d+)/i)?.[1] ?? 30*86400);
    // Building keys are stable across weekly OpenFreeMap releases.
    const remaining=Math.min(seconds-Number(headers.get('Age')||0),vector?7*86400:Infinity);
    if(!(remaining>0)) return;
    const stored=Date.now();
    const count=await transact('readwrite',tiles=>{
      if(version!==generation) return;
      tiles.put({url,blob,stored,expires:stored+remaining*1000});
      const size=tiles.count();
      size.onsuccess=()=>{
        // Evict in small batches to avoid scanning the index on every insert.
        if(size.result<=limit) return;
        let remove=size.result-limit+64;
        tiles.index('stored').openKeyCursor().onsuccess=event=>{
          const cursor=event.target.result;
          if(!cursor || remove--<=0) return;
          tiles.delete(cursor.primaryKey);
          cursor.continue();
        };
      };
      return size;
    });
    if(count===undefined) return;
    clearTimeout(timer);
    timer=setTimeout(()=>{refresh();channel?.postMessage('update');},200);
  }
  return {get,put,clear,refresh,onClear:fn=>clearMemory.push(fn),get generation(){return generation;}};
}
