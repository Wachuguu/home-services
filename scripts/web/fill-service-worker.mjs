// Writes the list of app files, and a version made from their contents, into sw.js.
import { createHash } from 'node:crypto';
import { readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join, relative } from 'node:path';

const root = process.argv[2];
const files = readdirSync(root, { recursive: true, withFileTypes: true })
  .filter((entry) => entry.isFile())
  .map((entry) => relative(root, join(entry.parentPath, entry.name)))
  // Chrome only needs its own drawing engine. Photos are kept when they are first shown.
  .filter((name) => !/^sw\.js$|\.symbols$|\.map$|NOTICES|\.last_build_id|^flutter_service_worker\.js$|^version\.json$/.test(name))
  .filter((name) => !name.startsWith('canvaskit/') || name.startsWith('canvaskit/chromium/'))
  .sort();

const hash = createHash('sha256');
for (const name of files) hash.update(name).update(readFileSync(join(root, name)));

const list = ['./', ...files.filter((name) => name !== 'index.html')];
const worker = readFileSync(join(root, 'sw.js'), 'utf8')
  .replace('__VERSION__', hash.digest('hex').slice(0, 12))
  .replace('/*__FILES__*/', list.map((name) => JSON.stringify(name)).join(', '));
if (/__(VERSION|FILES)__/.test(worker)) throw new Error('sw.js was not filled in');
writeFileSync(join(root, 'sw.js'), worker);
console.log(`Offline list: ${list.length} files`);
