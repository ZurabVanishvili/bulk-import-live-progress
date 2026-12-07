// Converts the Playwright WebM recording to an H.264 MP4 (docs/demo.mp4) with the ffmpeg-static binary.
import { execFileSync } from 'node:child_process'
import ffmpeg from 'ffmpeg-static'

const input = process.argv[2] ?? 'e2e/.media-tmp/demo.webm'
const output = process.argv[3] ?? '../docs/demo.mp4'

execFileSync(ffmpeg, [
  '-y', '-loglevel', 'error',
  '-i', input,
  '-c:v', 'libx264', '-preset', 'veryfast', '-pix_fmt', 'yuv420p',
  '-movflags', '+faststart', '-an',
  output,
], { stdio: 'inherit' })
console.log(`encoded ${output}`)
