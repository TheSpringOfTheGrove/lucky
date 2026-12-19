import { readdir, readFile, stat } from 'node:fs/promises'
import { resolve } from 'node:path'

const outputDirectory = resolve(process.argv[2] || 'dist')
const forbiddenApiOrigins = [
  'http://localhost:48080/admin-api',
  'https://localhost:48080/admin-api',
  'http://127.0.0.1:48080/admin-api',
  'https://127.0.0.1:48080/admin-api'
]
const textExtensions = /\.(?:css|html|js|json|mjs)$/i
const violations = []

const scan = async (path) => {
  const entryStat = await stat(path)
  if (entryStat.isDirectory()) {
    for (const entry of await readdir(path)) {
      await scan(resolve(path, entry))
    }
    return
  }
  if (!textExtensions.test(path)) return

  const content = await readFile(path, 'utf8')
  for (const origin of forbiddenApiOrigins) {
    if (content.includes(origin)) violations.push(`${path}: ${origin}`)
  }
}

await scan(outputDirectory)

if (violations.length > 0) {
  console.error('Production build contains a local backend API address:')
  for (const violation of violations) console.error(`- ${violation}`)
  process.exit(1)
}

console.log(`Production API origin check passed: ${outputDirectory}`)
