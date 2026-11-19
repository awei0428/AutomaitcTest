export type Page<T> = { items: T[]; page: number; size: number; total: number };
export type Workspace = { id: string; name: string; role: 'ADMIN' | 'USER' };
export type AuthUser = { userId: number; username: string; workspaceId: number; role: 'ADMIN' | 'USER' };
export type AuthStatus = { setupRequired: boolean; user: AuthUser | null; workspaces: Workspace[] };
export type UserInfo = { id: string; username: string; role: 'ADMIN' | 'USER'; status: string };
export type AllowedTarget = { origin: string; builtIn: boolean };
export type SnapshotSummary = { pagePath: string; scannedAt: string; totalElements: number; truncated: boolean };
export type Project = { id: string; name: string; description: string; baseUrl: string; status: string; domPagePath: string | null; domScannedAt: string | null; createdAt: string; updatedAt: string };
export type DomElement = { elementId: string; tagName: string; type: string | null; role: string | null; id: string | null; name: string | null; placeholder: string | null; ariaLabel: string | null; label: string | null; text: string | null; href: string | null; options: { value: string; label: string }[]; locatorCandidates: { strategy: string; value: string; name: string | null; verifiedUnique: boolean }[]; pagePath?: string | null };
export type Snapshot = { pageUrl: string; pagePath: string; scannedAt: string; elements: DomElement[]; truncated: boolean; totalElements: number; blockedRequests: number; flowPages?: string[] };
export type Step = { action: string; targetElementId: string | null; params: Record<string, string | number>; expected: Record<string, string> };
export type TestCase = { id: string; projectId: string; title: string; requirementText: string; pagePath: string; elementMap: Snapshot; steps: Step[]; source: string; status: string; version: number; createdAt: string; updatedAt: string };
export type CaseSummary = Pick<TestCase, 'id' | 'projectId' | 'title' | 'pagePath' | 'source' | 'status' | 'version' | 'updatedAt'>;
export type Run = { id: string; projectId: string; caseId: string; caseVersion: number; status: string; passedCount: number; failedCount: number; failureReason: string | null; createdAt: string; startedAt: string | null; finishedAt: string | null; visibleBrowser: boolean; totalSteps: number };
export type RunProgress = { run: Run; currentStep: { number: number; action: string } | null; stopping: boolean; steps: StepResult[] };
export type StepResult = { stepIndex: number; action: string; targetElementId: string | null; status: string; durationMs: number; message: string; screenshotUrl: string | null; createdAt: string; pageUrl: string | null; expectedSummary: string | null; actualSummary: string | null; failureStage: string | null };
export type Report = { run: Run; summary: string; generatedAt: string; steps: StepResult[]; aiAnalysis: string | null; analysisStatus: string; projectName: string | null; caseTitle: string | null; pagePath: string | null; targetUrl: string | null };
export type Settings = { aiBaseUrl: string; aiModel: string; apiKeyConfigured: boolean; visionEnabled: boolean; maxCases: number; autoAiReport: boolean; reportTitle: string; allowedTargets: string; allowedAiHosts: string; browser: string; runConcurrency: number; scanConcurrency: number; defaultTimeoutMs: number };
export class ApiError extends Error { constructor(public status: number, public code: string, message: string) { super(message); } }
export async function api<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`/api/v1${path}`, { ...init, credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-Webtest-Request': '1', ...init?.headers } });
  if (!response.ok) {
    const data = await response.json().catch(() => ({})) as { code?: string; message?: string };
    if (response.status === 401 && !path.startsWith('/auth/')) window.dispatchEvent(new Event('webtest-auth-expired'));
    throw new ApiError(response.status, data.code ?? 'HTTP_ERROR', data.message ?? `请求失败 (${response.status})`);
  }
  return response.json() as Promise<T>;
}
export const post = <T>(path: string, body?: unknown, signal?: AbortSignal) =>
  api<T>(path, { method: 'POST', body: JSON.stringify(body ?? {}), signal });
export const put = <T>(path: string, body: unknown) => api<T>(path, { method: 'PUT', body: JSON.stringify(body) });
