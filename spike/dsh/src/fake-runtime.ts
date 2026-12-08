// spike/dsh/src/fake-runtime.ts
import type { AgentEvent, AgentRuntime, TurnInput } from './agent-runtime.js';

export class FakeAgentRuntime implements AgentRuntime {
  private cancelled = new Set<string>();
  private readonly maxSteps: number;
  private readonly steps: number;

  constructor(options: { maxSteps?: number; steps?: number } = {}) {
    this.maxSteps = options.maxSteps ?? 12;
    this.steps = options.steps ?? 1;
  }

  async cancel(turnId: string): Promise<void> {
    this.cancelled.add(turnId);
  }

  async resume(_sessionId: string): Promise<void> {
    return;
  }

  async *startTurn(_input: TurnInput): AsyncIterable<AgentEvent> {
    const turnId = 'trn_001';
    yield { type: 'turn.start', turnId };

    if (this.steps > this.maxSteps) {
      yield { type: 'turn.end', status: 'failed' };
      return;
    }

    for (let i = 0; i < this.steps; i++) {
      if (this.cancelled.has(turnId)) {
        yield { type: 'turn.end', status: 'cancelled' };
        return;
      }
      yield { type: 'plan.updated', steps: [{ id: String(i + 1), title: `步骤${i + 1}`, status: 'running' }] };
      yield { type: 'tool.start', tool: 'erp.query', argsSummary: 'table=零售明细' };
      yield { type: 'tool.result', tool: 'erp.query', rows: 100, durationMs: 120, status: 'ok' };
    }

    yield { type: 'artifact.created', artifactId: 'art_001', artifactType: 'table', title: '销售汇总' };
    yield { type: 'turn.end', status: 'ok' };
  }
}
