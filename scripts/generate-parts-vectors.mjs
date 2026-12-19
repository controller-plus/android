// Writes app/src/test/resources/parts-vectors.json from the developer kit's own parts module, so
// the app's port of "build your own controller" can be checked number for number against the
// browser controller (GamepadPartsTest).
// Usage: node scripts/generate-parts-vectors.mjs <path to the SDK checkout> [output file]
import fs from "node:fs";
import path from "node:path";
import { pathToFileURL, fileURLToPath } from "node:url";

const sdk = path.resolve(process.argv[2] || "");
const out = process.argv[3] || fileURLToPath(new URL("../app/src/test/resources/parts-vectors.json", import.meta.url));
const load = name => import(pathToFileURL(path.join(sdk, "web", name)).href);
const P = await load("gamepad-parts.mjs"), L = await load("gamepad-layout.mjs");
const { STANDARD_LABELS } = await import(pathToFileURL(path.join(sdk, "src", "controls.mjs")).href);

const r = v => typeof v === "number" ? Math.round(v * 1000) / 1000 : v;
const pt = p => p ? [r(p[0]), r(p[1])] : null;
const key = p => `${p.left}+${p.right}+${p.shoulders}`;
// The nine parts every phone that knows parts has, in every combination.
const OLD = P.PART_IDS.slice(0, 9), TWO = P.PART_IDS.slice(9);
const combos = OLD.flatMap(left => OLD.flatMap(right => P.SHOULDER_IDS.map(shoulders => ({ left, right, shoulders }))));
// Two parts on a side: each of the eight alone on either side, beside four buttons, beside a stick
// over a D-pad, and on both sides.
const twoPart = TWO.flatMap(id => [[id, "none"], ["none", id], [id, "buttons-4"], ["stick-dpad", id], [id, id]].flatMap(([left, right]) => P.SHOULDER_IDS.map(shoulders => ({ left, right, shoulders }))));

function screenOf(size, insets = {}) {
  const s = L.screenFit(size[0], size[1], insets), b = L.hardwareBounds(s);
  return { w: r(s.size[0]), h: r(s.size[1]), scale: s.scale, side: r(s.side), bottom: r(s.bottom), bounds: [r(b.left), r(b.top), r(b.right), r(b.bottom)], fit: s };
}
function element(e) {
  const o = { side: e.side, part: e.part, type: e.type, role: e.role, center: pt(e.center), radius: r(e.radius) };
  for (const k of ["shape", "outer", "dish", "cap", "spread", "recess", "arm", "well", "pitch"]) if (e[k] !== undefined) o[k] = r(e[k]);
  if (e.plate) o.plate = [r(e.plate.half), r(e.plate.corner)];
  if (e.caps) o.caps = e.caps.map(c => pt(c.center));
  if (e.rows) o.rows = e.rows.map(w => [r(w.pivot[0]), r(w.pivot[1]), r(w.radius), r(w.from), r(w.to), r(w.half)]);
  return o;
}
// A part control's target is named only (its numbers are in `controls`); the others in full:
// [id, kind, x, y, "rect", left, top, width, height] | [.., "box", width, height, angle] | [.., "circle", radius].
function target(t) {
  if (t.control) return [t.id, t.kind, t.control];
  const head = [t.id, t.kind, r(t.center[0]), r(t.center[1])];
  if (t.rect) return [...head, "rect", ...t.rect.map(r)];
  if (t.radius) return [...head, "circle", r(t.radius)];
  return [...head, "box", r(t.width), r(t.height), r(t.angle || 0)];
}
function layout(parts, screen, { triggerStyle = "inner", body = "grip", start = false, full = true, targets = full, builtIn = false } = {}) {
  // `builtIn`: a named combination with names or colours of its own keeps the built-in layout's numbers.
  const l = P.partsLayout(parts, { screen: screen.fit, triggerStyle, body, start, engine: !builtIn });
  const o = { parts: key(parts), body, triggerStyle, compactStart: start, kind: l.kind, fit: [r(l.fit.left), r(l.fit.right), l.fit.scaled, l.fit.tight],
    lcd: l.lcd.map(r), brand: pt(l.brand), brandSize: l.brandSize, select: pt(l.select), start: pt(l.start), menu: pt(l.menu), menuRadius: l.menuRadius,
    pillLength: l.pillLength, pillThickness: l.pillThickness, nameGap: L.keyNameGap(l), triggers: l.triggers, triggerStyleOut: l.triggerStyle, shoulderRow: l.shoulderRow };
  if (l.grips) { o.grips = l.grips.map(g => [pt(g.peak), pt(g.side), pt(g.base)]); o.topDip = r(l.topDip); o.waist = r(l.waist); }
  // The sides whose second part this screen has no room for.
  if (l.fit.dropped.length) o.dropped = l.fit.dropped;
  if (body === "compact") o.bounds = [r(l.bounds.left), r(l.bounds.top), r(l.bounds.right), r(l.bounds.bottom)];
  if (l.partTriggers) o.partTriggers = l.partTriggers.map(t => [r(t.center[0]), r(t.center[1]), t.length, t.thickness, t.angle]);
  // [id, target, x, y, radius, width (the nine's square cell), cap, arm, travel]; null where a control has none.
  o.controls = l.controls.map(c => [c.id, c.target, r(c.center[0]), r(c.center[1]), c.width ? null : r(c.radius), c.width ? r(c.width) : null, c.cap === undefined ? null : r(c.cap), c.arm ? r(c.arm) : null, c.travel === undefined ? null : r(c.travel)]);
  if (targets) o.targets = L.padTargets(l).map(target);
  if (full) {
    o.pods = l.pods.map(element);
    o.dpadTargets = L.dpadTargets(l).map(t => [t.id, r(t.center[0]), r(t.center[1]), r(t.width), t.button, t.pad]);
    o.captions = Object.fromEntries(Object.entries(L.padCaptionBoxes(l)).map(([id, b]) => [id, b.map(r)]));
  }
  return o;
}

const screens = {
  phone: screenOf([844, 390]),
  notched: screenOf([874, 402], { left: 62, right: 62, bottom: 21 }),
  small: screenOf([667, 375]),
};
const layouts = [];
for (const parts of combos) layouts.push(layout(parts, screens.phone));
for (const parts of combos) layouts.push(layout(parts, screens.phone, { body: "compact", start: parts.left !== "none", full: false, targets: true }));
for (const parts of combos) if (parts.shoulders === "lr-triggers") layouts.push(layout(parts, screens.phone, { triggerStyle: "stacked", full: false }));
for (const parts of combos) layouts.push({ screen: "notched", ...layout(parts, screens.notched, { full: false }) });
for (const parts of combos) layouts.push({ screen: "small", ...layout(parts, screens.small, { full: false }) });
for (const [id, parts] of Object.entries(P.NAMED_PARTS)) for (const triggerStyle of ["inner", "stacked"])
  layouts.push({ named: id, ...layout({ ...parts, names: { "part.right.1": "OK" }, colors: { "part.right.2": 0 } }, screens.phone, { triggerStyle, builtIn: true }) });
for (const parts of twoPart) layouts.push(layout(parts, screens.phone));
for (const parts of twoPart) layouts.push(layout(parts, screens.phone, { body: "compact", start: parts.left !== "none", full: false, targets: true }));
for (const parts of twoPart) if (parts.shoulders === "lr-triggers") layouts.push(layout(parts, screens.phone, { triggerStyle: "stacked", full: false }));
for (const parts of twoPart) layouts.push({ screen: "notched", ...layout(parts, screens.notched, { full: false }) });
for (const parts of twoPart) layouts.push({ screen: "small", ...layout(parts, screens.small, { full: false }) });
// The small body of a small phone: a D-pad's 44 point arrows do not fit under nine buttons there.
for (const parts of twoPart) layouts.push({ screen: "small", ...layout(parts, screens.small, { body: "compact", start: parts.left !== "none", full: false, targets: true }) });
for (const l of layouts) l.screen ||= "phone";

const controls = {};
for (const parts of [...combos, ...twoPart]) for (const body of ["grip", "compact"]) {
  controls[key(parts) + (body === "compact" ? "@compact" : "")] = P.partsControls(parts, { body }).map(c => [c.id, c.kind, c.sends, c.press, c.name ?? null, c.color ?? null, P.controlName(c, STANDARD_LABELS)]);
}
const vectors = {
  generatedFrom: "developer kit web/gamepad-parts.mjs and web/gamepad-layout.mjs",
  names: { parts: P.PART_IDS, shoulders: P.SHOULDER_IDS, partNames: P.PART_NAMES, partShort: P.PART_SHORT, shoulderNames: P.SHOULDER_NAMES, shoulderShort: P.SHOULDER_SHORT, help: P.PART_HELP, named: P.NAMED_PARTS },
  nearest: Object.fromEntries([...combos, ...twoPart].map(p => [key(p), P.nearestLayout(p)])),
  // Two parts on a side: what each part is made of, what a picker offers, and the part a choice gives.
  first: P.FIRST_IDS, second: P.SECOND_IDS,
  sides: Object.fromEntries(P.PART_IDS.map(id => [id, P.sideParts({ left: id }, "left")])),
  under: Object.fromEntries(P.PART_IDS.map(id => [id, P.under(id)])),
  pairPart: [...P.FIRST_IDS, "stick-dpad", "wheel"].flatMap(first => [null, "none", "stick", "dpad", "buttons-2", "buttons-9", "wheel"].map(second => [first, second, P.pairPart(first, second ?? undefined)])),
  needsTwoParts: Object.fromEntries(P.PART_IDS.map(id => [id, P.needsTwoParts({ left: id, right: "none" })])),
  floors: Object.fromEntries(Object.entries(screens).map(([name, s]) => [name, Object.fromEntries(P.PART_IDS.map(id => [id, r(P.partScaleFloor(id, s.fit))]))])),
  normalize: [
    [{ left: "dpad", right: "buttons-6" }, P.normalizeParts({ left: "dpad", right: "buttons-6" })],
    [{ left: "wheel", right: "buttons-6", shoulders: "lr" }, null],
    [{ left: "dpad", right: "buttons-6", shoulders: "lr", names: { "part.right.3": "RB", "part.right.4": "TOOLONG", "part.left.1": "X" }, colors: { "part.right.3": 1, "part.right.6": 7 } },
      P.normalizeParts({ left: "dpad", right: "buttons-6", shoulders: "lr", names: { "part.right.3": "RB", "part.right.4": "TOOLONG", "part.left.1": "X" }, colors: { "part.right.3": 1, "part.right.6": 7 } })],
    [[1, 2], null], ["dpad", null], [{ left: "dpad", right: "buttons-6", shoulders: "both" }, null],
    [{ left: "buttons-9-over-stick", right: "buttons-4" }, P.normalizeParts({ left: "buttons-9-over-stick", right: "buttons-4" })],
    [{ left: "buttons-9-over-buttons-2", right: "none" }, null], [{ left: "stick-over-dpad", right: "none", shoulders: "lr" }, null],
    [{ left: "dpad-over-stick", right: "buttons-6-over-dpad", shoulders: "none", names: { "part.right.3": "RB", "part.left.1": "X" }, colors: { "part.right.6": 2 } },
      P.normalizeParts({ left: "dpad-over-stick", right: "buttons-6-over-dpad", shoulders: "none", names: { "part.right.3": "RB", "part.left.1": "X" }, colors: { "part.right.6": 2 } })],
  ],
  screens: Object.fromEntries(Object.entries(screens).map(([name, s]) => [name, { w: s.w, h: s.h, scale: s.scale, side: s.side, bottom: s.bottom, bounds: s.bounds }])),
  controls, layouts,
};
fs.writeFileSync(out, JSON.stringify(vectors));
console.log(`${layouts.length} layouts, ${Object.keys(controls).length} control lists -> ${out} (${(fs.statSync(out).size / 1024).toFixed(0)} KB)`);
