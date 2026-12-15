export type Page<T> = { items: T[]; page: number; size: number; total: number };
export type Workspace = { id: string; name: string; role: 'ADMIN' | 'USER' | 'VIEWER' };
export type AuthUser = { userId: number; username: string; workspaceId: number; role: 'ADMIN' | 'USER' | 'VIEWER' };
export type AuthStatus = { setupRequired: boolean; user: AuthUser | null; workspaces: Workspace[] };
export type UserInfo = { id: string; username: string; email: string | null; role: 'ADMIN' | 'USER' | 'VIEWER'; status: string };
export type AllowedTarget = { origin: string; builtIn: boolean };
export type SnapshotSummary = { pagePath: string; scannedAt: string; totalElements: number; truncated: boolean };
export type Project = { id: string; name: string; description: string; baseUrl: string; status: string; hidden: boolean; domPagePath: string | null; domScannedAt: string | null; createdAt: string; updatedAt: string };
export type DomElement = { elementId: string; tagName: string; type: string | null; role: string | null; id: string | null; name: string | null; placeholder: string | null; ariaLabel: string | null; label: string | null; text: string | null; href: string | null; options: { value: string; label: string }[]; locatorCandidates: { strategy: string; value: string; name: string | null; verifiedUnique: boolean }[]; maxLength?: number | null; minLength?: number | null; required?: boolean | null; pattern?: string | null; pagePath?: string | null };
export type Snapshot = { pageUrl: string; pagePath: string; scannedAt: string; elements: DomElement[]; truncated: boolean; totalElements: number; blockedRequests: number; flowPages?: string[] };
export type Step = { action: string; targetElementId: string | null; params: Record<string, string | number>; expected: Record<string, string> };
export type CaseCoverage = { caseType?: string | null; technique?: string | null; priority?: string | null; tags?: string[] | null };
export type CaseTestData = { ref: string; label?: string | null; value?: string | null; sensitive?: boolean | null; description?: string | null };
export type CaseDataSet = { name?: string | null; values: Record<string, string> };
export type TestCase = { id: string; projectId: string; title: string; requirementText: string; pagePath: string; elementMap: Snapshot; steps: Step[]; coverage: CaseCoverage | null; testData: CaseTestData[]; dataSets: CaseDataSet[]; source: string; status: string; version: number; createdAt: string; updatedAt: string };
export type CaseSummary = Pick<TestCase, 'id' | 'projectId' | 'title' | 'pagePath' | 'coverage' | 'source' | 'status' | 'version' | 'updatedAt'>;
export type SkillInfo = { name: string; version: string; description: string; downloadUrl: string };
export type ScenarioStage = { index?: number; type: 'CASE' | 'RESET'; caseId?: string | null; caseTitle?: string | null; failurePolicy: 'STOP' | 'CONTINUE' };
export type Scenario = { id: string; projectId: string; name: string; description: string | null; status: string; stages: ScenarioStage[]; createdAt: string; updatedAt: string };
export type ScenarioStep = { stepIndex: number; action: string; status: string; durationMs: number; message: string; pageUrl: string | null };
export type ScenarioStageResult = { stageIndex: number; type: string; caseId: string | null; caseTitle: string | null; status: string; message: string | null; inputs: Record<string, string>; steps: ScenarioStep[]; startedAt: string; finishedAt: string | null };
export type ScenarioRun = { id: string; scenarioId: string; projectId: string; status: string; passedStages: number; failedStages: number; error: string | null; createdAt: string; startedAt: string | null; finishedAt: string | null };
export type ScenarioProgress = { run: ScenarioRun; currentStage: number; currentStageName: string | null; stopping: boolean; stages: ScenarioStageResult[] };
export type GuideNode = { seq: number; caseId: string; title: string; status: string; coverage: CaseCoverage | null; pagePath: string; requirementText: string; steps: Step[]; testData: CaseTestData[]; dataSets: CaseDataSet[] };
export type TestGuide = { id: string; projectId: string; name: string; description: string | null; source: string; status: string; nodes: GuideNode[]; createdAt: string; updatedAt: string };
export type ApiAssertion = { type: string; path?: string | null; expected?: string | null };
export type ApiVariable = { ref: string; value: string; sensitive?: boolean | null };
export type ApiCase = { id: string; projectId: string; name: string; description: string | null; method: string; path: string; headers: Record<string, string>; query: Record<string, string>; body: string | null; assertions: ApiAssertion[]; variables: ApiVariable[]; cleanup: { method: string; path: string; headers: Record<string, string>; query: Record<string, string>; body: string | null } | null; status: string; createdAt: string; updatedAt: string };
export type ApiAssertionResult = { index: number; type: string; path: string | null; expected: string | null; actual: string | null; passed: boolean; message: string };
export type ApiRun = { id: string; apiCaseId: string; projectId: string; caseName: string; status: string; httpStatus: number | null; durationMs: number | null; responseHeaders: Record<string, string>; responseBody: string | null; assertionResults: ApiAssertionResult[]; cleanupResult: { httpStatus: number | null; error: string | null } | null; passedCount: number; failedCount: number; error: string | null; createdAt: string; startedAt: string | null; finishedAt: string | null };
export type RunBatch = { group: string; scope: string; total: number; passed: number; failed: number; running: number; runs: Run[] };
export type CaseDesign = { title: string; requirementText: string; pagePath: string; additionalPages: string[] | null; coverage: CaseCoverage; testData: CaseTestData[]; steps: Step[] };
export type CoverageDimension = { caseType: string; label: string; total: number; techniques: Record<string, number>; pages: string[] };
export type CoverageReport = { totalCases: number; dimensions: CoverageDimension[]; gaps: { caseType: string; label: string; reason: string }[]; techniques: string[] };
export type Run = { id: string; projectId: string; caseId: string; caseVersion: number; status: string; passedCount: number; failedCount: number; failureReason: string | null; createdAt: string; startedAt: string | null; finishedAt: string | null; visibleBrowser: boolean; totalSteps: number; runGroup?: string | null; dataSetName?: string | null };
export type RunProgress = { run: Run; currentStep: { number: number; action: string } | null; stopping: boolean; steps: StepResult[]; browserOpen: boolean; keepOpenSecondsLeft: number };
export type StepResult = { stepIndex: number; action: string; targetElementId: string | null; status: string; durationMs: number; message: string; screenshotUrl: string | null; createdAt: string; pageUrl: string | null; expectedSummary: string | null; actualSummary: string | null; failureStage: string | null };
export type Report = { run: Run; summary: string; generatedAt: string; steps: StepResult[]; aiAnalysis: string | null; analysisStatus: string; projectName: string | null; caseTitle: string | null; pagePath: string | null; targetUrl: string | null; testData: Record<string, string>; mailStatus: string | null; mailRecipient: string | null; mailError: string | null; mailSentAt: string | null };
export type AuditEntry = { id: string; userId: string | null; username: string; action: string; targetType: string | null; targetId: string | null; summary: string; ip: string | null; userAgent: string | null; createdAt: string };
export type MailNotification = { notifyEmail: string; autoSend: boolean; ccAdmin: boolean; smtpConfigured: boolean; adminEmail: string };
export type SmtpSettings = { enabled: boolean; host: string; port: number; username: string; from: string; encryption: 'NONE' | 'STARTTLS' | 'SSL'; passwordConfigured: boolean; adminEmail: string };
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
