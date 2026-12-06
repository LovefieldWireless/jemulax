#!/usr/bin/env python3
"""Build a code-native Lovefield rocket landmark, as Cesium mesh JSON and glTF GLB.

Silhouette and colours follow the existing Lovefield Wireless rocket logo.
JSON uses east/north/up (+Z up); the GLB converts to glTF's +Y-up convention.
No external packages are required.
"""
import json
import math
import struct
from pathlib import Path

COLOURS={'hull':'#c5cfd4','outline':'#35434c','fin':'#81929b','window':'#283a42','highlight':'#e1e8eb','base':'#657983'}

def build():
    meshes={}
    def triangle(material,a,b,c):
        # Broader proportions give a vertically compressed silhouette at 20 m height.
        a,b,c=[(point[0]*1.2,point[1]*1.2,point[2]) for point in (a,b,c)]
        u=[b[i]-a[i] for i in range(3)];v=[c[i]-a[i] for i in range(3)]
        normal=(u[1]*v[2]-u[2]*v[1],u[2]*v[0]-u[0]*v[2],u[0]*v[1]-u[1]*v[0])
        length=math.sqrt(sum(x*x for x in normal))
        if length<1e-10:return
        mesh=meshes.setdefault(material,dict(name=material,color=COLOURS[material],positions=[],normals=[]))
        for point in (a,b,c):mesh['positions'].extend(point);mesh['normals'].extend(x/length for x in normal)
    def lathe(material,profile,segments=64):
        for (z0,r0),(z1,r1) in zip(profile,profile[1:]):
            for i in range(segments):
                a,b=i*2*math.pi/segments,(i+1)*2*math.pi/segments
                p=(r0*math.cos(a),r0*math.sin(a),z0);q=(r0*math.cos(b),r0*math.sin(b),z0)
                r=(r1*math.cos(b),r1*math.sin(b),z1);s=(r1*math.cos(a),r1*math.sin(a),z1)
                triangle(material,p,q,r);triangle(material,p,r,s)
    def disc(material,center,radius,y_radius=None):
        for i in range(64):
            a,b=i*2*math.pi/64,(i+1)*2*math.pi/64
            p=(center[0]+radius*math.cos(a),center[1],center[2]+(y_radius or radius)*math.sin(a))
            q=(center[0]+radius*math.cos(b),center[1],center[2]+(y_radius or radius)*math.sin(b))
            triangle(material,center,p,q)
    lathe('hull',[(3.8,0),(3.8,2.65),(5,3.1),(8,3.4),(11,3.3),(14,2.9),(16.5,2.2),(18,1.55),(19,1.0),(19.6,.55),(20,0)])
    lathe('outline',[(3.7,2.5),(4.15,2.55)])
    lathe('outline',[(.8,1.7),(1.2,1.95),(2.0,1.7),(3.3,1.1),(3.9,1.4)])
    # Three fins at 120 degrees, with lighter inset panels and no ground pad.
    profile=[(2.4,4.3),(2.7,9.5),(5.4,1.5),(5.6,0)]
    for angle in [0,2*math.pi/3,4*math.pi/3]:
        def point(radius,width,z):
            return (radius*math.cos(angle)-width*math.sin(angle),radius*math.sin(angle)+width*math.cos(angle),z)
        sides=[]
        for width in [-.24,.24]:sides.append([point(r,width,z) for r,z in profile])
        for i in range(1,len(profile)-1):
            triangle('outline',sides[0][0],sides[0][i+1],sides[0][i]);triangle('outline',sides[1][0],sides[1][i],sides[1][i+1])
        for i in range(len(profile)):
            j=(i+1)%len(profile)
            triangle('outline',sides[0][i],sides[0][j],sides[1][j]);triangle('outline',sides[0][i],sides[1][j],sides[1][i])
        center=(sum(r for r,z in profile)/4,sum(z for r,z in profile)/4)
        inset=[(center[0]+.77*(r-center[0]),center[1]+.77*(z-center[1])) for r,z in profile]
        for width in [-.245,.245]:
            panel=[point(r,width,z) for r,z in inset]
            for i in range(1,len(panel)-1):
                a,b,c=panel[0],panel[i],panel[i+1]
                triangle('fin',a,b,c) if width>0 else triangle('fin',a,c,b)
    disc('outline',(0,-3.50,13),1.3)
    disc('window',(0,-3.52,13),1.05)
    disc('highlight',(-.38,-3.54,13.30),.16,.44)
    return dict(name='Lovefield Wireless rocket',height_m=20,fin_count=3,fin_spacing_deg=120,ground_pad=False,
        location=dict(latitude=46.9256369,longitude=7.4151673,altitude_m=0,address='Gartenstadtstrasse 5, 3098 Köniz'),
        source='Company website business pin, confirmed by user; logo-inspired procedural mesh',meshes=list(meshes.values()))

def write_kml(model,path):
    import xml.etree.ElementTree as ET
    namespace='http://www.opengis.net/kml/2.2'
    ET.register_namespace('',namespace)
    def child(parent,name,text=None,**attrs):
        item=ET.SubElement(parent,'{'+namespace+'}'+name,attrs)
        if text is not None:item.text=str(text)
        return item
    kml=ET.Element('{'+namespace+'}kml');document=child(kml,'Document')
    child(document,'name','Lovefield Wireless rocket · 20 m')
    child(document,'description','Three-fin logo-inspired rocket, fixed 20 m height, at the selected Gartenstadtstrasse 5 business pin.')
    location=model['location'];lon,lat=location['longitude'],location['latitude']
    look=child(document,'LookAt')
    for key,value in [('longitude',lon),('latitude',lat),('altitude',10),('heading',-20),('tilt',70),('range',70),('altitudeMode','relativeToGround')]:child(look,key,value)
    for mesh in model['meshes']:
        style=child(document,'Style',id='lovefield-rocket-'+mesh['name'])
        color=mesh['color'][1:];color='ff'+color[4:6]+color[2:4]+color[:2]
        child(child(style,'PolyStyle'),'color',color)
        child(style.find('{'+namespace+'}PolyStyle'),'outline',0)
        child(child(style,'LabelStyle'),'scale',0)
    folder=child(document,'Folder',id='lovefield-rocket-landmark')
    child(folder,'name','Landmarks — Lovefield Wireless')
    child(folder,'description','Gartenstadtstrasse 5, Köniz; company business pin; 20 m tall, three fins spaced 120 degrees, no display scaling.')
    for mesh in model['meshes']:
        for i in range(0,len(mesh['positions']),9):
            placemark=child(folder,'Placemark')
            child(placemark,'name','Lovefield rocket '+mesh['name']+' '+str(i//9+1))
            child(placemark,'styleUrl','#lovefield-rocket-'+mesh['name'])
            polygon=child(placemark,'Polygon');child(polygon,'altitudeMode','relativeToGround')
            ring=child(child(polygon,'outerBoundaryIs'),'LinearRing')
            coordinates=[]
            for j in range(i,i+9,3):
                east,north,up=mesh['positions'][j:j+3]
                x=lon+math.degrees(east/(6378137*math.cos(math.radians(lat))))
                y=lat+math.degrees(north/6378137)
                coordinates.append(f'{x:.12f},{y:.12f},{up:.9f}')
            child(ring,'coordinates',' '.join(coordinates+[coordinates[0]]))
    ET.ElementTree(kml).write(path,encoding='utf-8',xml_declaration=True)

def write_glb(model,path):
    binary=bytearray();views=[];accessors=[];materials=[];meshes=[];nodes=[]
    def accessor(values,normal=False):
        converted=[]
        for i in range(0,len(values),3):x,y,z=values[i:i+3];converted.extend((x,z,-y))
        offset=len(binary);binary.extend(struct.pack('<'+'f'*len(converted),*converted))
        view=len(views);views.append(dict(buffer=0,byteOffset=offset,byteLength=len(converted)*4,target=34962))
        item=dict(bufferView=view,componentType=5126,count=len(converted)//3,type='VEC3')
        if not normal:
            item['min']=[min(converted[i::3]) for i in range(3)];item['max']=[max(converted[i::3]) for i in range(3)]
        accessors.append(item);return len(accessors)-1
    for mesh in model['meshes']:
        colour=[int(mesh['color'][i:i+2],16)/255 for i in (1,3,5)]+[1]
        materials.append(dict(name=mesh['name'],pbrMetallicRoughness=dict(baseColorFactor=colour,metallicFactor=.15,roughnessFactor=.75),doubleSided=True))
        position=accessor(mesh['positions']);normal=accessor(mesh['normals'],True)
        meshes.append(dict(name=mesh['name'],primitives=[dict(attributes=dict(POSITION=position,NORMAL=normal),material=len(materials)-1,mode=4)]))
        nodes.append(dict(mesh=len(meshes)-1))
    document=dict(asset=dict(version='2.0',generator='JemulaX Lovefield rocket generator'),scene=0,scenes=[dict(nodes=list(range(len(nodes))))],
        nodes=nodes,meshes=meshes,materials=materials,buffers=[dict(byteLength=len(binary))],bufferViews=views,accessors=accessors)
    header=json.dumps(document,separators=(',',':')).encode('utf-8');header+=b' '*((-len(header))%4)
    binary+=b'\0'*((-len(binary))%4)
    result=struct.pack('<III',0x46546c67,2,12+8+len(header)+8+len(binary))+struct.pack('<II',len(header),0x4e4f534a)+header+struct.pack('<II',len(binary),0x004e4942)+binary
    path.write_bytes(result)

if __name__=='__main__':
    root=Path(__file__).resolve().parents[1]
    model=build();directory=root/'simulator/engine/webui'
    (directory/'lovefield-rocket.json').write_text(json.dumps(model,separators=(',',':'))+'\n',encoding='utf-8')
    write_glb(model,directory/'lovefield-rocket.glb')
    write_kml(model,directory/'lovefield-rocket.kml')
    print('Generated',sum(len(m['positions'])//9 for m in model['meshes']),'triangles; height',model['height_m'],'m')
