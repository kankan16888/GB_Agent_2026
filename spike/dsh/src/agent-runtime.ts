// spike/dsh/src/agent-runtime.ts
export type AgentEvent =
  | { type: 'turn.start'; turnId: string }
  | { type: 'message.delta'; text: string }
  | { type: 'plan.updated'; steps: Array<{ id: string; title: string; status: string }> }
  | { type: 'tool.start'; tool: string; argsSummary: string }
  | { type: 'tool.result'; tool: string; rows: number; durationMs: number; status: string }
  | { type: 'artifact.created'; artifactId: string; artifactType: string; title: string }
  | { type: 'turn.end'; status: 'ok' | 'cancelled' | 'failed' };

export interface TurnInput {
  tenantId: string;
  userId: string;
  sessionId: string;
  text: string;
  scope: unknown;
}

export interface AgentRuntime {
  startTurn(input: TurnInput): AsyncIterable<AgentEvent>;
  cancel(turnId: string): Promise<void>;
  resume(sessionId: string): Promise<void>;
}
