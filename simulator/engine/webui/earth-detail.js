// Standard Cesium imagery keeps the embedded NASA base visible while tiles load.
function createDetailedEarth(viewer,C) {
  const state={ready:false,loading:true,error:null};
  const provider=new C.UrlTemplateImageryProvider({
    url:'https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}',
    maximumLevel:19,
    credit:'Imagery: Esri, Maxar, Earthstar Geographics, and the GIS User Community'
  });
  provider.errorEvent.addEventListener(error=>{state.error=error.message;});
  const layer=viewer.imageryLayers.addImageryProvider(provider);
  viewer.scene.globe.tileLoadProgressEvent.addEventListener(pending=>{
    state.loading=pending>0;
    if(!pending){state.ready=true;}
  });
  state.layer=layer;
  return state;
}
