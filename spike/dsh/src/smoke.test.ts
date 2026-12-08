import { describe, expect, it } from 'vitest';

describe('dsh spike smoke', () => {
  it('runs on node 24', () => {
    expect(Number(process.versions.node.split('.')[0])).toBeGreaterThanOrEqual(24);
  });
});
