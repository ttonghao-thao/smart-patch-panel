// Only ordinary model-space geometry crosses the adapter boundary.
import { Dwg_File_Type, LibreDwg } from '@mlightcad/libredwg-web';
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const lib = await LibreDwg.create(fileURLToPath(new URL('./node_modules/@mlightcad/libredwg-web/wasm/', import.meta.url)));
const bytes = readFileSync(process.argv[2]);
const db = lib.convert(lib.dwg_read_data(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength), Dwg_File_Type.DWG));
function entity(e) {
  const { type, layer, handle, name, startPoint, endPoint, insertionPoint, xScale, yScale,
    rotation, flag, vertices, text, center, radius, startAngle, endAngle } = e;
  return { type, layer, handle, name, startPoint, endPoint, insertionPoint, xScale, yScale,
    rotation, flag, vertices, text, center, radius, startAngle, endAngle };
}
const blocks = db.tables.BLOCK_RECORD.entries.map(b => [b.name, b.basePoint, b.entities.map(entity)]);
writeFileSync(process.argv[3], JSON.stringify([db.entities.map(entity), blocks]));
