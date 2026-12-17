import http from 'node:http'
import { existsSync, readFileSync } from 'node:fs'
import { extname, join } from 'node:path'

const port = Number(process.argv[2] || 4173)
const root = join(process.cwd(), 'dist')
const types = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8'
}

const server = http.createServer((req, res) => {
  let path = (req.url || '/').split('?')[0]
  if (path === '/') path = '/index.html'
  const file = join(root, path)
  if (!existsSync(file)) {
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' })
    res.end('not found')
    return
  }
  res.writeHead(200, { 'Content-Type': types[extname(file)] || 'application/octet-stream' })
  res.end(readFileSync(file))
})

server.listen(port, '127.0.0.1', () => {
  console.log(`web-101 fixture serving on http://127.0.0.1:${port}`)
})