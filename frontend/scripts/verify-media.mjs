// Prints and checks the dimensions of the PNG media and the resolution/duration of docs/demo.mp4.
// Fails if docs/cover.png is not exactly 1600x1200.
import { spawnSync } from 'node:child_process'
import { existsSync, readFileSync, readdirSync } from 'node:fs'
import ffmpeg from 'ffmpeg-static'

const DOCS = '../docs'

function pngSize(path) {
  const bytes = readFileSync(path)
  if (bytes.toString('ascii', 12, 16) !== 'IHDR') throw new Error(`${path} is not a PNG`)
  return { width: bytes.readUInt32BE(16), height: bytes.readUInt32BE(20) }
}

const results = {}
for (const name of readdirSync(DOCS).filter((f) => f.endsWith('.png'))) {
  results[`docs/${name}`] = pngSize(`${DOCS}/${name}`)
}

const video = `${DOCS}/demo.mp4`
if (existsSync(video)) {
  // ffmpeg prints stream info on stderr and exits non-zero without an output file; that is expected.
  const info = spawnSync(ffmpeg, ['-hide_banner', '-i', video], { encoding: 'utf8' }).stderr
  const duration = /Duration: (\d+):(\d+):([\d.]+)/.exec(info)
  const size = /Video: h264.*?, (\d{2,5})x(\d{2,5})/.exec(info)
  results['docs/demo.mp4'] = {
    codec: /Video: (\w+)/.exec(info)?.[1],
    width: Number(size?.[1]),
    height: Number(size?.[2]),
    seconds: duration ? Number(duration[1]) * 3600 + Number(duration[2]) * 60 + Number(duration[3]) : null,
  }
}

console.log(JSON.stringify(results, null, 2))
const cover = results['docs/cover.png']
if (!cover || cover.width !== 1600 || cover.height !== 1200) {
  console.error('docs/cover.png must be exactly 1600x1200')
  process.exit(1)
}
