import { mkdirSync, copyFileSync } from 'node:fs'

const files = ['index.html', 'app.js', 'styles.css']
mkdirSync('dist', { recursive: true })
for (const f of files) {
  copyFileSync(f, `dist/${f}`)
}
console.log('build complete: dist')