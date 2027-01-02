// Draws the TV banner (the Home tile) from the flat face: black on white, no name. See README.md.
// Usage: node banner.mjs <design/telly/telly-face.svg> <out.png>
import {chromium} from 'playwright'
import {readFile} from 'node:fs/promises'
const [svgPath, out] = process.argv.slice(2)
const svg = await readFile(svgPath, 'utf8')
const browser = await chromium.launch()
const page = await browser.newPage({viewport: {width: 640, height: 360}, deviceScaleFactor: 1})
// The face is 72% of the tile's height, as approved beside the other apps.
await page.setContent(`<body style="margin:0;width:640px;height:360px;background:#fff;display:grid;place-items:center">
  <div style="height:259px">${svg.replace('width="764" height="1090"', 'style="height:259px;width:auto;display:block"')}</div></body>`)
await page.screenshot({path: out, omitBackground: false})
await browser.close()
