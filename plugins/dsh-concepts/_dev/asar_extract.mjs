// Minimal asar reader: extract a file or list a directory from an Electron asar archive.
// Usage: node asar_extract2.mjs <archive.asar> <path-in-archive> [out-file]
//   path '--' lists the directory instead of extracting.
import { readFileSync, writeFileSync } from 'node:fs';

const [, , asarPath, target, out] = process.argv;
const buf = readFileSync(asarPath);
const jsonStart = buf.indexOf(Buffer.from('{"files"'));
const jsonLen = jsonStart >= 4 ? buf.readUInt32LE(jsonStart - 4) : 0;
const header = JSON.parse(buf.slice(jsonStart, jsonStart + jsonLen).toString('utf8'));
const baseOffset = jsonStart - 8 + jsonLen + ((8 - ((jsonStart - 8) & 7)) & 7) + 0;
// choose headerSize from uint32 at 8? compute from known layout instead:
const headerSize = buf.readUInt32LE(4);
const dataBase = 8 + headerSize; // archive data region starts after header pickle

function find(path) {
  const parts = path.split(/[\\/]/).filter(Boolean);
  let node = header;
  for (const p of parts) {
    if (!node.files || !node.files[p]) throw new Error('not found: ' + p);
    node = node.files[p];
  }
  return node;
}

const node = find(target);
if (node.files) {
  const rows = Object.entries(node.files).map(([k, v]) => `${v.files ? 'D' : 'F'} ${k}${v.files ? '' : `\t${v.size}`}`);
  console.log(rows.join('\n'));
} else {
  const dataStart = dataBase + Number(node.offset);
  const slice = buf.slice(dataStart, dataStart + node.size);
  if (out) { writeFileSync(out, slice); console.error('written', out, node.size, 'bytes'); }
  else process.stdout.write(slice);
}
