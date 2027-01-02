// Renders the shiny Telly face into frame sheets for the TV (see README.md).
// Usage: node render.mjs <folder holding face.js and mesh.js> <output folder>
import {chromium} from 'playwright'
import {readFile, writeFile, mkdir} from 'node:fs/promises'
import {join, resolve} from 'node:path'

const [src, out] = process.argv.slice(2).map(p => p && resolve(p))
if (!src || !out) { console.error('usage: node render.mjs <face.js folder> <output folder>'); process.exit(1) }
await mkdir(out, {recursive: true})

const browser = await chromium.launch({args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist']})
const page = await browser.newPage({viewport: {width: 800, height: 800}, deviceScaleFactor: 1})
page.on('console', m => console.log('page:', m.text()))
await page.route('http://face.local/**', async r => {
  const name = new URL(r.request().url()).pathname.slice(1)
  if (name === '') return r.fulfill({contentType: 'text/html', body: '<!doctype html><body style="margin:0"></body>'})
  r.fulfill({contentType: 'text/javascript', body: await readFile(join(src, name))})
})
await page.goto('http://face.local/')
const sheets = await page.evaluate(async () => {
  const {Telly, ready} = await import('/face.js')
  await ready
  // Each frame is drawn at twice the size it's shown at on a 1080p TV, then halved for clean edges.
  const W = 300, H = 380, S = 2, COLS = 8, DT = 1 / 60
  const c = document.createElement('canvas')
  c.style.cssText = `width:${W * S}px;height:${H * S}px;position:absolute;left:0;top:0`
  document.body.append(c)
  const v = new Telly(c, {mode: 'face', flavour: 'cherry', idle: false})
  v.f = {x: 1652, y: 190, w: 1300, h: 1647}              // roomier than the page's framing, so a big smile or a bounce isn't cut off
  await new Promise(r => setTimeout(r, 200))           // let the ResizeObserver size the canvas
  const step = Telly.prototype.step, draw = Telly.prototype.draw
  v.step = () => {}; v.draw = () => {}                   // the page's own loop stays out of it; we drive time
  let now = 0
  const run = secs => { for (let i = 0; i < Math.round(secs / DT); i++) { step.call(v, DT / 2, now); step.call(v, DT / 2, now); now += DT * 1000 } }
  const grab = () => { draw.call(v); const f = document.createElement('canvas'); f.width = W; f.height = H; const x = f.getContext('2d'); x.imageSmoothingQuality = 'high'; x.drawImage(c, 0, 0, W, H); return f }
  const film = (secs, every = 2) => { const fs = []; for (let i = 0; i < Math.round(secs * 60); i++) { if (i % every === 0) fs.push(grab()); run(DT) } return fs }
  const sheet = fs => { const s = document.createElement('canvas'); s.width = W * Math.min(COLS, fs.length); s.height = H * Math.ceil(fs.length / COLS); const x = s.getContext('2d'); fs.forEach((f, i) => x.drawImage(f, (i % COLS) * W, Math.floor(i / COLS) * H)); return {url: s.toDataURL('image/webp', .92), frames: fs.length} }
  const out = {}

  // Poses, as in the approved prototype (brand/telly-two/page.js).
  const LISTEN = {open: 1.06, open2: 1.06, lx: .55, ly: -.1, mw: .5, md: .5, tx: .12}
  const THINK = s => ({lx: .7 * -s, ly: .95, mw: .42, md: .12, rz: .06 * s})
  const settle = () => run(2.5)

  // Listening: one frame per voice level, from a little stretched (-0.3, the bounce after a word) to fully squashed (1).
  // The app picks the frame from the live mic level, so the face moves with the real voice.
  v.set(LISTEN); settle()
  const eyes = [v.l[2], v.l[3]], base = {...v.s}
  const level = a => { eyes.forEach(q => { q.sy = 1 - .2 * a; q.sx = 1 + .1 * a; q.vsy = q.vsx = 0 }); Object.assign(v.s, base, {mw: .5 + .3 * Math.max(0, a), md: .5 + .45 * Math.max(0, a), ly: -.1 - .12 * a}); return grab() }
  const LEVELS = 20, listen = []
  for (let i = 0; i < LEVELS; i++) listen.push(level(-.3 + 1.3 * i / (LEVELS - 1)))
  out.still = sheet([level(0)])
  // A blink at rest, for when it's quiet: 7 frames at 30 fps.
  const blink = [1, .55, .1, .06, .35, .75, 1].map(o => { v.s.open = v.s.open2 = 1.06 * o; return grab() })
  Object.assign(v.s, base)
  out.listen = sheet([...listen, ...blink]); out.listen.levels = LEVELS; out.listen.blink = blink.length

  // Thinking: the eyes look up and sway. In: from listening into the first sway. Then one full sway that loops.
  v.set(LISTEN); settle()
  v.set(THINK(-1)); out.think_in = sheet(film(.72))
  v.set(THINK(1)); run(.72); v.set(THINK(-1)); run(.72); v.set(THINK(1)); run(.72); v.set(THINK(-1)); run(.72)
  const loopStart = () => { v.set(THINK(1)) }
  loopStart(); const a = film(.72); v.set(THINK(-1)); const b = film(.72)
  out.think = sheet([...a, ...b])
  // The state at the loop's start, so found and missed begin where thinking left off.
  const snap = JSON.stringify({s: v.s, l: v.l})
  const restore = () => { const o = JSON.parse(snap); Object.assign(v.s, o.s); o.l.forEach((q, i) => Object.assign(v.l[i], q)); v.set(THINK(1)); v.set(THINK(1)) }

  // Found: a big smile and a bounce. Missed: a lopsided, sorry look.
  restore(); v.set({mw: 1.12, md: 1.25, lx: .6, ly: 0}); v.poke(3.4); v.s.vrz = 1.2; out.found = sheet(film(1.3))
  restore(); v.set({open: 1.06, open2: .86, lx: .5, ly: .15, mw: .4, md: -.15, rz: -.1}); out.missed = sheet(film(1.0))
  return out
})
const meta = {fps: 30, width: 300, height: 380, columns: 8}
for (const [k, s] of Object.entries(sheets)) {
  await writeFile(join(out, `${k}.webp`), Buffer.from(s.url.split(',')[1], 'base64'))
  if (k === 'still') continue
  meta[k] = {frames: s.frames, ...(s.levels ? {levels: s.levels, blink: s.blink} : {})}
  console.log(k, s.frames, 'frames')
}
await writeFile(join(out, 'face.json'), JSON.stringify(meta, null, 1) + '\n')
await browser.close()
