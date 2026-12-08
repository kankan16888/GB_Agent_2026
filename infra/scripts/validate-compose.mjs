import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'
import YAML from 'yaml'

const here = dirname(fileURLToPath(import.meta.url))
const composePath = join(here, '..', 'docker-compose.yml')
const envExamplePath = join(here, '..', '.env.example')

function collectReferencedVars(node, found) {
  if (typeof node === 'string') {
    const pattern = /\$\{([A-Z_][A-Z0-9_]*)/g
    let match
    while ((match = pattern.exec(node)) !== null) {
      found.add(match[1])
    }
    return
  }
  if (Array.isArray(node)) {
    node.forEach((item) => collectReferencedVars(item, found))
    return
  }
  if (node && typeof node === 'object') {
    Object.values(node).forEach((item) => collectReferencedVars(item, found))
  }
}

const compose = YAML.parse(readFileSync(composePath, 'utf8'))
const declared = new Set(
  readFileSync(envExamplePath, 'utf8')
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line && !line.startsWith('#') && line.includes('='))
    .map((line) => line.slice(0, line.indexOf('=')).trim())
)

const referenced = new Set()
collectReferencedVars(compose, referenced)

const missing = [...referenced].filter((name) => !declared.has(name)).sort()

if (missing.length > 0) {
  console.error(`.env.example is missing: ${missing.join(', ')}`)
  process.exit(1)
}

console.log('compose ok')
