import { createCipheriv, createDecipheriv, randomBytes } from 'node:crypto'
import fs from 'node:fs'
import { pipeline } from 'node:stream/promises'
const [mode, keyfile, src, dst] = process.argv.slice(2)
const key = fs.readFileSync(keyfile)
if (key.length !== 32) throw Error('备份密钥应为 32 字节')
const out = fs.createWriteStream(dst, { flags: 'wx', mode: 0o600 })
if (mode === 'encrypt') {
  const iv = randomBytes(12),
    enc = createCipheriv('aes-256-gcm', key, iv)
  out.write(iv)
  await pipeline(fs.createReadStream(src), enc, out)
  fs.appendFileSync(dst, enc.getAuthTag())
} else if (mode === 'decrypt') {
  const fd = fs.openSync(src, 'r'),
    iv = Buffer.alloc(12),
    tag = Buffer.alloc(16),
    n = fs.fstatSync(fd).size
  fs.readSync(fd, iv, 0, 12, 0)
  fs.readSync(fd, tag, 0, 16, n - 16)
  fs.closeSync(fd)
  const dec = createDecipheriv('aes-256-gcm', key, iv)
  dec.setAuthTag(tag)
  try {
    await pipeline(fs.createReadStream(src, { start: 12, end: n - 17 }), dec, out)
  } catch (err) {
    fs.rmSync(dst, { force: true })
    throw err
  }
} else throw Error('未知操作')
