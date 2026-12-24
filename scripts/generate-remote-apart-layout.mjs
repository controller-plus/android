// Usage: node scripts/generate-remote-apart-layout.mjs /path/to/sdk
// Regenerates app/src/test/resources/remote-apart-layout.json from the developer kit's own
// Remote layout (web/remote-layout.mjs), for a view whose stick is for the other thumb
// (stickHand: "other"), sideways and upright, inside the CSS shell insets (24 across sideways, 20
// upright, 12 down). The same cases of remote-v5-layout.json (every other Remote) are computed again too,
// each with the outline of its body.
import fs from 'node:fs';
import path from 'node:path';
import {createHash} from 'node:crypto';
import {pathToFileURL, fileURLToPath} from 'node:url';
const sdk = process.argv[2];
if (!sdk) throw new Error('Pass the developer kit folder.');
const {remoteLayout, remoteOutline} = await import(pathToFileURL(path.resolve(sdk, 'web/remote-layout.mjs')));
const cases = [];
for (const [width, height] of [[844, 390], [932, 430], [667, 375], [568, 320], [390, 844], [430, 932], [375, 667], [320, 568]]) for (const hand of ['right', 'left']) for (const buttons of [1, 2]) {
  const side = width > height ? 24 : 20, shell = {x: side, y: 12, width: width - 2 * side, height: height - 24};
  const l = remoteLayout(shell.width, shell.height, {hand, buttons, stick: true, stickHand: 'other'});
  const layout = {landscape: l.landscape, scale: l.scale, controls: l.controls, header: l.header, keys: l.keys, aim: l.aim, deck: l.deck, ...(l.pad ? {pad: l.pad} : {})};
  cases.push({width, height, hand, buttons, stick: true, stickHand: 'other', shell, layout});
}
const out = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../app/src/test/resources/remote-apart-layout.json');
fs.writeFileSync(out, JSON.stringify({source: 'Public SDK web/remote-layout.mjs, stickHand: other; CSS shell insets 24 (sideways) or 20 (upright) horizontally and 12 vertically', cases}, null, 2) + '\n');
console.log(cases.length, 'cases,', cases.filter(c => c.layout.pad).length, 'with the stick apart');
const named = path.join(path.dirname(out), 'remote-v5-layout.json'), old = JSON.parse(fs.readFileSync(named, 'utf8'));
for (const c of old.cases) {
  const l = remoteLayout(c.shell.width, c.shell.height, {hand: c.hand, buttons: c.buttons, stick: c.stick});
  c.layout = Object.fromEntries(Object.keys(c.layout).map(key => [key, l[key]]));
  c.outline = remoteOutline(c.shell.width, c.shell.height);
}
old.sourceSha256 = createHash('sha256').update(fs.readFileSync(path.resolve(sdk, 'web/remote-layout.mjs'))).digest('hex');
fs.writeFileSync(named, JSON.stringify(old, null, 2) + '\n');
console.log(old.cases.length, 'cases of every other Remote');
