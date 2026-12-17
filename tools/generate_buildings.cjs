// Convert a local directory of swisstopo swissBUILDINGS3D v3 B3DM tiles to
// a small, self-contained JemulaX triangle mesh. Only this tool needs draco3d.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const {gzipSync} = require('node:zlib');
const {createDecoderModule} = require('draco3d');
const [source, longitude, latitude, output] = process.argv.slice(2);
const lon = Number(longitude) * Math.PI / 180, lat = Number(latitude) * Math.PI / 180;
if (!output || !(Math.abs(lon) <= Math.PI && Math.abs(lat) <= Math.PI/2))
  throw Error('Usage: node tools/generate_buildings.cjs tile-directory longitude latitude output.gz');

const dot = (a, b) => a[0]*b[0] + a[1]*b[1] + a[2]*b[2];
const east = [-Math.sin(lon), Math.cos(lon), 0];
const north = [-Math.cos(lon)*Math.sin(lat), -Math.sin(lon)*Math.sin(lat), Math.cos(lat)];
const up = [Math.cos(lon)*Math.cos(lat), Math.sin(lon)*Math.cos(lat), Math.sin(lat)];
const e2 = 0.0066943799901413165;
const n = 6378137 / Math.sqrt(1 - e2 * up[2]**2);
const origin = [n * up[0], n * up[1], n * (1-e2) * up[2]];

function localPoint(node, center, [a,b,c]) {
  // Apply the node quaternion and translation in glTF Y-up, then RTC in ECEF.
  const [x,y,z,w] = node.rotation;
  const i = 2*(y*c-z*b), j = 2*(z*a-x*c), k = 2*(x*b-y*a);
  const [tx,ty,tz] = node.translation;
  const offset = [
    center[0] - origin[0] + tx + a + w*i + y*k - z*j,
    center[1] - origin[1] - tz - c - w*k - x*j + y*i,
    center[2] - origin[2] + ty + b + w*j + z*i - x*k
  ];
  return [dot(offset,east), dot(offset,north), dot(offset,up)];
}

function decode(draco, buffer, attributes, transform, buildings) {
  const decoder = new draco.Decoder(), mesh = new draco.Mesh(), input = new draco.DecoderBuffer();
  const xyz = new draco.DracoFloat32Array(), face = new draco.DracoInt32Array();
  try {
    input.Init(new Int8Array(buffer.buffer, buffer.byteOffset, buffer.length), buffer.length);
    const status = decoder.DecodeBufferToMesh(input, mesh);
    if (!status.ok()) throw Error(status.error_msg());
    const attr = decoder.GetAttributeByUniqueId(mesh, attributes.POSITION);
    decoder.GetAttributeFloatForAllPoints(mesh, attr, xyz);
    const vertices = [];
    for (let i=0; i<xyz.size(); i+=3)
      vertices.push(transform([xyz.GetValue(i), xyz.GetValue(i+1), xyz.GetValue(i+2)]));
    decoder.GetAttributeFloatForAllPoints(mesh, decoder.GetAttributeByUniqueId(mesh, attributes._BATCHID), xyz);
    for (let i=0; i<mesh.num_faces(); i++) {
      decoder.GetFaceFromMesh(mesh, i, face);
      const id = Math.round(xyz.GetValue(face.GetValue(0)));
      if (!buildings.has(id)) buildings.set(id, []);
      const triangles = buildings.get(id);
      for (let j=0; j<3; j++) triangles.push(vertices[face.GetValue(j)]);
    }
  } finally {
    for (const obj of [face, xyz, mesh, input, decoder]) draco.destroy(obj);
  }
}

function convert(file, draco, triangles) {
  const raw = fs.readFileSync(file);
  const uint = i => raw.readUInt32LE(i);
  const json = (start, size) => JSON.parse(raw.toString('utf8', start, start+size));
  if (raw.toString('ascii',0,4) !== 'b3dm' || uint(4)!==1) throw Error('Expected B3DM v1');
  const {RTC_CENTER} = json(28, uint(12));
  const batch = json(28+uint(12)+uint(16), uint(20));
  const glb = 28 + uint(12)+uint(16)+uint(20)+uint(24);
  const model = json(glb+20, uint(glb+12)), binary = glb+28+uint(glb+12);
  const buildings = new Map();
  for (const node of model.nodes) {
    if (!node.rotation || !node.translation || node.scale || node.children)
      throw Error('Expected flat swissBUILDINGS3D v3 nodes with translation and rotation');
    for (const primitive of model.meshes[node.mesh].primitives) {
      const ext = primitive.extensions.KHR_draco_mesh_compression;
      const view = model.bufferViews[ext.bufferView], start = binary + (view.byteOffset || 0);
      decode(draco, raw.subarray(start, start + view.byteLength),
        ext.attributes, point => localPoint(node, RTC_CENTER, point), buildings);
    }
  }
  for (const [id, points] of buildings) {
    // Remove terrain elevation independently for each building. Retain roof
    // detail and allow basement walls below the simulation ground plane.
    const roof = points.reduce((max,p) => Math.max(max,p[2]), -Infinity);
    const base = roof - (batch.GESAMTHOEHE?.[id] || batch.Height[id]);
    for (const [x,y,z] of points) {
      for (const value of [x,y,z-base]) {
        const units = Math.round(value*50);
        if (!(Math.abs(units)<=32767)) throw Error(file + ' building ' + id + ' has an invalid coordinate or exceeds 655 m from origin');
        triangles.push(units);
      }
    }
  }
  return buildings.size;
}

(async () => {
  const draco = await createDecoderModule({});
  const triangles = [];
  let count = 0;
  for (const file of fs.readdirSync(source, {recursive:true}).sort()) {
    if (file.endsWith('.b3dm')) count += convert(path.join(source, file), draco, triangles);
  }
  if (!count) throw Error('No buildings found');
  // Little-endian header followed by triangle vertices in units of 2 cm.
  const data = Buffer.alloc(24 + 2*triangles.length);
  data.write('JXB1');
  data.writeUInt32LE(count,4);
  data.writeDoubleLE(Number(longitude),8);
  data.writeDoubleLE(Number(latitude),16);
  triangles.forEach((v,i) => data.writeInt16LE(v,24+i*2));
  fs.writeFileSync(output, gzipSync(data, {level:9}));
  console.log(count, 'buildings,', triangles.length/9, 'triangles');
})().catch(error => {console.error(error); process.exitCode = 1;});
