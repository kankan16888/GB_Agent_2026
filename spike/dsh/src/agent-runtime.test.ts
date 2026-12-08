// spike/dsh/src/agent-runtime.test.ts
import { describe, expect, it } from 'vitest';
import type { AgentEvent } from './agent-runtime.js';
import { FakeAgentRuntime } from './fake-runtime.js';

const input = {
  tenantId: 'tnt_001',
  userId: 'u_001',
  sessionId: 'ses_001',
  text: '昨天我这几家店卖得怎么样？',
  scope: { stores: ['S001'], categories: ['女装'] },
};

describe('agent runtime contract', () => {
  it('streams plan, tool, artifact and end in order', async () => {
    const runtime = new FakeAgentRuntime();
    const types: string[] = [];
    for await (const event of runtime.startTurn(input)) {
      types.push(event.type);
    }
    expect(types).toEqual([
      'turn.start',
      'plan.updated',
      'tool.start',
      'tool.result',
      'artifact.created',
      'turn.end',
    ]);
  });

  it('cancel prevents later tool events', async () => {
    const runtime = new FakeAgentRuntime();
    const events: string[] = [];
    for await (const event of runtime.startTurn(input)) {
      events.push(event.type);
      if (event.type === 'turn.start') {
        await runtime.cancel('trn_001');
      }
    }
    expect(events).toEqual(['turn.start', 'turn.end']);
  });

  it('caps steps and reports failed turn on overflow', async () => {
    const runtime = new FakeAgentRuntime({ maxSteps: 2, steps: 5 });
    const events: AgentEvent[] = [];
    for await (const event of runtime.startTurn(input)) {
      events.push(event);
    }
    const end = events[events.length - 1];
    expect(end.type).toBe('turn.end');
    if (end.type === 'turn.end') {
      expect(end.status).toBe('failed');
    }
  });
});
