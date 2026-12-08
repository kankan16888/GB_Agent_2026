import { describe, expect, it } from 'vitest'
import { DSH_SCAFFOLD_VERSION } from './index'

describe('dsh scaffold', () => {
  it('exposes the scaffold version', () => {
    expect(DSH_SCAFFOLD_VERSION).toBe('s1-scaffold')
  })

  it('runs on Node 24 or newer', () => {
    const major = Number(process.versions.node.split('.')[0])
    expect(major).toBeGreaterThanOrEqual(24)
  })
})
