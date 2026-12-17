import { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Checkbox, ConfigProvider, Empty, Form, Input, Modal, Pagination, Popconfirm, Radio, Select, Space, Switch, Table, Tag, Tour, message, theme as antdTheme } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { api, post, put, type AllowedTarget, type ApiAssertion, type ApiCase, type ApiError, type ApiRun, type ApiVariable, type AuthStatus, type CaseDataSet, type CaseDesign, type CaseSummary, type CaseTestData, type CoverageReport, type DomElement, type Page, type Project, type Report, type Run, type RunBatch, type Scenario, type ScenarioProgress, type ScenarioRun, type ScenarioStage, type Settings, type SkillInfo, type Snapshot, type SnapshotSummary, type TestCase, type TestGuide, type UserInfo } from './api';
import { actionLabels, freshStep, fromStep, StepEditor, toStep, type StepDraft } from './StepEditor';
import CaseAssistant from './CaseAssistant';
import RunMonitor from './RunMonitor';
import AuditLog from './AuditLog';
import MailSettings from './MailSettings';

type View = 'projects' | 'page' | 'cases' | 'runs' | 'scenarios' | 'api' | 'members' | 'audit' | 'settings';
type FlowItem = { id: string; title: string; status: string; pagePath: string; priority: string | null; caseType: string | null };
const pages = ['/login', '/registration', '/my-account'];
const mcpUrl = `http://127.0.0.1:${import.meta.env.VITE_WEBTEST_BACKEND_PORT || '9000'}/mcp`;
const stateText: Record<string, string> = { ACTIVE: '使用中', ARCHIVED: '已归档', DRAFT: '待审核', READY: '可执行', QUEUED: '排队中', RUNNING: '执行中', PASSED: '通过', FAILED: '失败', CANCELLED: '已停止' };
const stateColor: Record<string, string> = { ACTIVE: 'blue', ARCHIVED: 'default', DRAFT: 'gold', READY: 'cyan', QUEUED: 'default', RUNNING: 'processing', PASSED: 'success', FAILED: 'error' };
const mailText: Record<string, string> = { SENT: '已发送', FAILED: '发送失败', SENDING: '发送中', DISABLED: '个人未开启', NOT_CONFIGURED: 'SMTP 未配置', NO_RECIPIENT: '未填写邮箱' };
const caseTypeText: Record<string, string> = { FUNCTIONAL: '功能', NEGATIVE: '负向', BOUNDARY: '边界', FLOW: '流程', SECURITY: '安全', ACCESSIBILITY: '无障碍', COMPATIBILITY: '兼容', USABILITY: '可用性' };
function when(value?: string | null) { return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'; }
function errorText(error: unknown) { return (error as ApiError)?.message || '请求未完成，请检查后端服务'; }
function Status({ value }: { value: string }) { return <Tag color={stateColor[value] ?? 'default'}>{stateText[value] ?? value}</Tag>; }

export default function App({ session, refreshSession }: { session: AuthStatus; refreshSession: () => Promise<void> }) {
  const [colorMode, setColorMode] = useState<'dark' | 'light'>(() => {
    const requested = new URLSearchParams(window.location.search).get('theme');
    return (window.localStorage.getItem('test-workbench-theme') ?? requested) === 'light' ? 'light' : 'dark';
  });
  const [view, setView] = useState<View>(() => {
    const value = new URLSearchParams(window.location.search).get('view');
    return value === 'page' || value === 'cases' || value === 'runs' || value === 'settings' ? value : 'projects';
  });
  const [projects, setProjects] = useState<Project[]>([]);
  const [selectedProject, setSelectedProject] = useState<Project | null>(null);
  const [projectPage, setProjectPage] = useState(1);
  const [projectTotal, setProjectTotal] = useState(0);
  const [projectId, setProjectId] = useState('');
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null);
  const [snapshots, setSnapshots] = useState<SnapshotSummary[]>([]);
  const [pagePath, setPagePath] = useState('/login');
  const [cases, setCases] = useState<CaseSummary[]>([]);
  const [casePage, setCasePage] = useState(1);
  const [caseTotal, setCaseTotal] = useState(0);
  const [selectedCaseIds, setSelectedCaseIds] = useState<string[]>([]);
  const [runs, setRuns] = useState<Run[]>([]);
  const [runPage, setRunPage] = useState(1);
  const [runTotal, setRunTotal] = useState(0);
  const [selectedCase, setSelectedCase] = useState<TestCase | null>(null);
  const [runSetup, setRunSetup] = useState<{ item: TestCase; approve: boolean; fields: { name: string; label: string; description?: string | null; sensitive?: boolean; generated?: boolean }[] } | null>(null);
  const [runInputs, setRunInputs] = useState<Record<string, string>>({});
  const [visibleBrowser, setVisibleBrowser] = useState(false);
  const [keepBrowserOpen, setKeepBrowserOpen] = useState(true);
  const [monitoredRun, setMonitoredRun] = useState<Run | null>(null);
  const [selectedReport, setSelectedReport] = useState<Report | null>(null);
  const [editedAnalysis, setEditedAnalysis] = useState('');
  const [editedReportTitle, setEditedReportTitle] = useState('Web 自动化测试报告');
  const [settings, setSettings] = useState<Settings | null>(null);
  const [skills, setSkills] = useState<SkillInfo[]>([]);
  const [coverage, setCoverage] = useState<CoverageReport | null>(null);
  const [designOpen, setDesignOpen] = useState(false);
  const [designTechniques, setDesignTechniques] = useState<string[]>(['BOUNDARY', 'EQUIVALENCE', 'PAIRWISE']);
  const [designCases, setDesignCases] = useState<CaseDesign[]>([]);
  const [scenarios, setScenarios] = useState<Scenario[]>([]);
  const [scenarioOpen, setScenarioOpen] = useState(false);
  const [editingScenario, setEditingScenario] = useState<Scenario | null>(null);
  const [scenarioName, setScenarioName] = useState('');
  const [scenarioDescription, setScenarioDescription] = useState('');
  const [scenarioStages, setScenarioStages] = useState<ScenarioStage[]>([]);
  const [scenarioCases, setScenarioCases] = useState<CaseSummary[]>([]);
  const [scenarioProgress, setScenarioProgress] = useState<ScenarioProgress | null>(null);
  const [scenarioRunId, setScenarioRunId] = useState<string | null>(null);
  const [apiCases, setApiCases] = useState<ApiCase[]>([]);
  const [apiCaseOpen, setApiCaseOpen] = useState(false);
  const [editingApiCase, setEditingApiCase] = useState<ApiCase | null>(null);
  const [apiName, setApiName] = useState('');
  const [apiDescription, setApiDescription] = useState('');
  const [apiMethod, setApiMethod] = useState('GET');
  const [apiPath, setApiPath] = useState('/');
  const [apiHeaders, setApiHeaders] = useState('{}');
  const [apiQuery, setApiQuery] = useState('{}');
  const [apiBody, setApiBody] = useState('');
  const [apiAssertions, setApiAssertions] = useState('[]');
  const [apiVariables, setApiVariables] = useState('[]');
  const [apiCleanup, setApiCleanup] = useState('');
  const [apiRun, setApiRun] = useState<ApiRun | null>(null);
  const [apiRunId, setApiRunId] = useState<string | null>(null);
  const [batch, setBatch] = useState<RunBatch | null>(null);
  const [batchOpen, setBatchOpen] = useState(false);
  const [caseViewMode, setCaseViewMode] = useState<'list' | 'flow'>('list');
  const [guides, setGuides] = useState<TestGuide[]>([]);
  const [selectedGuideId, setSelectedGuideId] = useState<string | null>(null);
  const [savedSettings, setSavedSettings] = useState<Settings | null>(null);
  const [generateOpen, setGenerateOpen] = useState(false);
  const [apiKeyInput, setApiKeyInput] = useState('');
  const [editorOpen, setEditorOpen] = useState(false);
  const [projectOpen, setProjectOpen] = useState(false);
  const [editingProject, setEditingProject] = useState<Project | null>(null);
  const [busy, setBusy] = useState('');
  const [notice, setNotice] = useState('');
  const [draftTitle, setDraftTitle] = useState('');
  const [requirement, setRequirement] = useState('');
  const [draftSteps, setDraftSteps] = useState<StepDraft[]>([freshStep()]);
  const [draftTestData, setDraftTestData] = useState<CaseTestData[]>([]);
  const [draftDataSets, setDraftDataSets] = useState<CaseDataSet[]>([]);
  const [newProjectName, setNewProjectName] = useState('');
  const [newProjectUrl, setNewProjectUrl] = useState('http://127.0.0.1:18088');
  const [newProjectDescription, setNewProjectDescription] = useState('');
  const [allowedTargets, setAllowedTargets] = useState<AllowedTarget[]>([]);
  const [targetInput, setTargetInput] = useState('');
  const [users, setUsers] = useState<UserInfo[]>([]);
  const [newUsername, setNewUsername] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [newEmail, setNewEmail] = useState('');
  const [newRole, setNewRole] = useState<'USER' | 'ADMIN' | 'VIEWER'>('USER');
  const [resetMember, setResetMember] = useState<UserInfo | null>(null);
  const [resetValue, setResetValue] = useState('');
  const [emailMember, setEmailMember] = useState<UserInfo | null>(null);
  const [emailValue, setEmailValue] = useState('');
  const [workspaceName, setWorkspaceName] = useState('');
  const [workspaceOpen, setWorkspaceOpen] = useState(false);
  const [showHidden, setShowHidden] = useState(false);
  const [mcpOpen, setMcpOpen] = useState(false);
  const [mcpPromptMode, setMcpPromptMode] = useState<'case' | 'api'>('case');
  const [mcpToken, setMcpToken] = useState('');
  const [tourOpen, setTourOpen] = useState(() => window.localStorage.getItem(`webtest-tour-${session.user?.userId}-${session.user?.workspaceId}`) !== 'done');
  const [messageApi, contextHolder] = message.useMessage();

  useEffect(() => {
    document.documentElement.dataset.theme = colorMode;
    window.localStorage.setItem('test-workbench-theme', colorMode);
  }, [colorMode]);

  const project = selectedProject;
  const readyElements = useMemo(() => snapshot?.elements.filter(item => item.locatorCandidates.some(candidate => candidate.verifiedUnique)) ?? [], [snapshot]);
  const loadProjects = useCallback(async (page = 1) => {
    const data = await api<Page<Project>>(`/projects?page=${page}&size=15&includeHidden=${showHidden}`);
    setProjects(data.items);
    setProjectPage(data.page); setProjectTotal(data.total);
    setProjectId(current => current || data.items.find(item => item.status === 'ACTIVE')?.id || data.items[0]?.id || '');
  }, [showHidden]);
  const loadCases = useCallback(async (id: string, page = 1) => {
    const data = await api<Page<CaseSummary>>(`/projects/${id}/cases?page=${page}&size=15`);
    setCases(data.items); setCasePage(data.page); setCaseTotal(data.total);
  }, []);
  const loadRuns = useCallback(async (id: string, page = 1) => {
    const data = await api<Page<Run>>(`/projects/${id}/runs?page=${page}&size=15`);
    setRuns(data.items); setRunPage(data.page); setRunTotal(data.total);
  }, []);
  const loadGuides = useCallback(async (id = projectId) => {
    if (!id) { setGuides([]); setSelectedGuideId(null); return; }
    const list = await api<TestGuide[]>(`/projects/${id}/test-guides`);
    setGuides(list);
    setSelectedGuideId(current => current && list.some(guide => guide.id === current) ? current : list[0]?.id ?? null);
  }, [projectId]);
  const loadProjectData = useCallback(async (id: string) => {
    const results = await Promise.allSettled([
      api<Project>(`/projects/${id}`),
      api<SnapshotSummary[]>(`/projects/${id}/dom-snapshots`),
      loadCases(id), loadRuns(id),
    ]);
    setSelectedProject(results[0].status === 'fulfilled' ? results[0].value : null);
    const list = results[1].status === 'fulfilled' ? results[1].value : [];
    setSnapshots(list);
    setPagePath(list[0]?.pagePath ?? '/login');
    if (results[2].status === 'rejected') setCases([]);
    if (results[3].status === 'rejected') setRuns([]);
  }, [loadCases, loadRuns]);
  useEffect(() => { loadProjects().catch(error => setNotice(errorText(error))); }, [loadProjects]);
  useEffect(() => {
    if (view === 'cases' && projectId) loadGuides().catch(() => undefined);
  }, [view, projectId, loadGuides]);
  useEffect(() => {
    api<Settings>('/settings').then(value => { setSettings(value); setSavedSettings(value); }).catch(() => undefined);
  }, []);
  useEffect(() => {
    if (!selectedReport || !['PENDING', 'RUNNING'].includes(selectedReport.analysisStatus)) return;
    const id = selectedReport.run.id;
    const timer = window.setInterval(() => {
      api<Report>(`/runs/${id}/report`).then(updated => {
        setSelectedReport(current => current?.run.id === id ? updated : current);
        if (updated.analysisStatus === 'READY')
          setEditedAnalysis(current => current || updated.aiAnalysis || '');
      }).catch(() => undefined);
    }, 2500);
    return () => window.clearInterval(timer);
  }, [selectedReport?.run.id, selectedReport?.analysisStatus]);
  useEffect(() => { if (projectId) loadProjectData(projectId).catch(error => setNotice(errorText(error))); }, [projectId, loadProjectData]);
  useEffect(() => {
    if (!projectId) { setCoverage(null); return; }
    api<CoverageReport>(`/projects/${projectId}/coverage`).then(setCoverage).catch(() => undefined);
  }, [projectId, view]);
  useEffect(() => {
    if (!projectId || view !== 'scenarios') { setScenarios([]); return; }
    api<Scenario[]>(`/projects/${projectId}/scenarios`).then(setScenarios).catch(() => undefined);
  }, [projectId, view]);
  useEffect(() => {
    if (!projectId || view !== 'api') { setApiCases([]); return; }
    api<ApiCase[]>(`/projects/${projectId}/api-cases`).then(setApiCases).catch(() => undefined);
  }, [projectId, view]);
  useEffect(() => {
    if (!apiRunId) return;
    let cancelled = false;
    const tick = async () => {
      try {
        const run = await api<ApiRun>(`/api-runs/${apiRunId}`);
        if (cancelled) return;
        setApiRun(run);
        if (!run.finishedAt) window.setTimeout(tick, 900);
      } catch { /* 保留最后一次结果 */ }
    };
    void tick();
    return () => { cancelled = true; };
  }, [apiRunId]);
  useEffect(() => {
    if (!batchOpen || !batch || !projectId) return;
    let cancelled = false;
    const tick = async () => {
      try {
        const next = await api<RunBatch>(`/projects/${projectId}/run-batches/${batch.group}`);
        if (cancelled) return;
        setBatch(next);
        if (next.running > 0) window.setTimeout(tick, 1800);
      } catch { /* 保留最后一次结果 */ }
    };
    void tick();
    return () => { cancelled = true; };
  }, [batchOpen, batch?.group, projectId]);
  useEffect(() => {
    if (!scenarioRunId) return;
    let cancelled = false;
    const tick = async () => {
      try {
        const progress = await api<ScenarioProgress>(`/scenario-runs/${scenarioRunId}/progress`);
        if (cancelled) return;
        setScenarioProgress(progress);
        if (!progress.run.finishedAt) window.setTimeout(tick, 1200);
      } catch { /* 保留最后一次进度 */ }
    };
    void tick();
    return () => { cancelled = true; };
  }, [scenarioRunId]);
  useEffect(() => {
    if (!projectId || !pagePath) { setSnapshot(null); return; }
    const controller = new AbortController();
    api<Snapshot>(`/projects/${projectId}/dom-snapshot?pagePath=${encodeURIComponent(pagePath)}`, { signal: controller.signal })
      .then(data => { if (!controller.signal.aborted) setSnapshot(data); })
      .catch(() => { if (!controller.signal.aborted) setSnapshot(null); });
    return () => controller.abort();
  }, [projectId, pagePath]);
  useEffect(() => {
    api<AllowedTarget[]>('/target-allowlist').then(setAllowedTargets).catch(() => undefined);
    api<SkillInfo[]>('/skills').then(setSkills).catch(() => undefined);
    if (session.user?.role === 'ADMIN') api<UserInfo[]>('/auth/users').then(setUsers).catch(() => undefined);
  }, [session.user?.role, view]);  useEffect(() => {
    if (!projectId || !runs.some(run => run.status === 'QUEUED' || run.status === 'RUNNING')) return;
    const timer = window.setInterval(() => {
      loadRuns(projectId, runPage).catch(() => undefined);
    }, 2500);
    return () => window.clearInterval(timer);
  }, [projectId, runs, runPage, loadRuns]);

  const act = async (name: string, task: () => Promise<void>) => {
    setBusy(name); setNotice('');
    try { await task(); } catch (error) {
      if (name === 'member-password' || name === 'member-email' || name === 'run') messageApi.error(errorText(error));
      else setNotice(errorText(error));
    }
    finally { setBusy(''); }
  };
  const scan = () => act('scan', async () => {
    const data = await post<Snapshot>(`/projects/${projectId}/dom-scans`, { pagePath });
    setSnapshot(data); setSnapshots(await api<SnapshotSummary[]>(`/projects/${projectId}/dom-snapshots`));
    await loadProjects(projectPage);
    if (data.elements.length) messageApi.success(`已读取 ${data.elements.length} 个页面元素`);
    else messageApi.warning('页面已读取，但未发现交互元素');
  });
  const saveProject = () => act('project', async () => {
    const body = { name: newProjectName, description: newProjectDescription, baseUrl: newProjectUrl };
    const saved = editingProject ? await put<Project>(`/projects/${editingProject.id}`, body) : await post<Project>('/projects', body);
    await loadProjects(1); setSelectedProject(saved); setProjectId(saved.id);
    await loadProjectData(saved.id); setProjectOpen(false);
    messageApi.success(editingProject ? '项目已更新' : '项目已创建');
  });
  const openProjectEditor = (item?: Project) => {
    setEditingProject(item ?? null); setNewProjectName(item?.name ?? '');
    setNewProjectDescription(item?.description ?? ''); setNewProjectUrl(item?.baseUrl ?? 'http://127.0.0.1:18088');
    setProjectOpen(true);
  };
  const archiveProject = (item: Project) => act('archiveProject', async () => {
    await post<Project>(`/projects/${item.id}/archive`);
    await loadProjects(); if (projectId === item.id) await loadProjectData(item.id);
    messageApi.success('项目已归档，可在项目卡片恢复'); setProjectOpen(false);
  });
  const restoreProject = (item: Project) => act('restoreProject', async () => {
    await post<Project>(`/projects/${item.id}/restore`);
    await loadProjects(); if (projectId === item.id) await loadProjectData(item.id);
    messageApi.success('项目已恢复为启用');
  });
  const toggleProjectHidden = (item: Project) => act('hideProject', async () => {
    await put<Project>(`/projects/${item.id}/visibility`, { hidden: !item.hidden });
    await loadProjects();
    messageApi.success(item.hidden ? '项目已取消隐藏' : '项目已隐藏，可通过“显示隐藏项目”查看');
  });
  const deleteProject = (item: Project) => {
    Modal.confirm({
      title: `删除项目「${item.name}」？`,
      content: '删除后项目及其用例、扫描快照、执行记录将不再显示（软删除，可由管理员在数据库审计中追溯）。此操作不可在界面撤销。',
      okText: '确认删除', okType: 'danger', cancelText: '取消',
      onOk: () => act('deleteProject', async () => {
        await api(`/projects/${item.id}`, { method: 'DELETE' });
        await loadProjects();
        if (projectId === item.id) {
          setProjectId('');
          setSelectedProject(null);
        }
        messageApi.success('项目已删除');
      }),
    });
  };
  const openEditor = (item?: CaseSummary) => {
    if (!item) { setSelectedCase(null); setDraftTitle(''); setRequirement(''); setDraftSteps([freshStep()]); setDraftTestData([]); setDraftDataSets([]); setEditorOpen(true); return; }
    void act('case', async () => {
      const detail = await api<TestCase>(`/cases/${item.id}`);
      setSelectedCase(detail); setDraftTitle(detail.title); setRequirement(detail.requirementText);
      setDraftSteps(detail.steps.map(fromStep)); setDraftTestData(detail.testData ?? []); setDraftDataSets(detail.dataSets ?? []); setEditorOpen(true);
    });
  };
  const refreshCases = async () => { await loadCases(projectId, 1); await loadGuides(projectId); };
  const refreshCoverage = async () => {
    if (!projectId) return;
    setCoverage(await api<CoverageReport>(`/projects/${projectId}/coverage`));
  };
  const previewDesign = () => act('design', async () => {
    const designPage = assistantSnapshot?.pagePath ?? snapshot?.pagePath;
    if (!designPage) throw new Error('请先扫描当前页面，再使用测试设计');
    const result = await post<{ cases: CaseDesign[]; count: number }>(
      `/projects/${projectId}/case-designs/preview`,
      { pagePath: designPage, techniques: designTechniques, maxCases: 30 });
    setDesignCases(result.cases);
    messageApi.success(`已生成 ${result.count} 条设计预览，确认后可导入草稿`);
  });
  const importDesign = () => act('design-import', async () => {
    if (!designCases.length) return;
    const designPage = assistantSnapshot?.pagePath ?? snapshot?.pagePath;
    const result = await post<{ created: CaseSummary[]; count: number }>(
      `/projects/${projectId}/case-designs/generate`,
      { pagePath: designPage, techniques: designTechniques, maxCases: 30 });
    await refreshCases();
    await refreshCoverage();
    setDesignCases([]); setDesignOpen(false);
    messageApi.success(`已导入 ${result.count} 条规则生成的草稿，请审核后执行`);
  });
  const loadScenarios = async () => {
    if (projectId) setScenarios(await api<Scenario[]>(`/projects/${projectId}/scenarios`));
  };
  const openScenario = (item?: Scenario) => {
    setEditingScenario(item ?? null);
    setScenarioName(item?.name ?? '');
    setScenarioDescription(item?.description ?? '');
    setScenarioStages(item ? item.stages.map(stage => ({ ...stage })) : [{ type: 'CASE', caseId: null, failurePolicy: 'STOP' }]);
    setScenarioProgress(null); setScenarioRunId(null); setScenarioOpen(true);
    if (projectId) {
      api<Page<CaseSummary>>(`/projects/${projectId}/cases?page=1&size=100`)
        .then(page => setScenarioCases(page.items)).catch(() => undefined);
    }
  };
  const saveScenario = () => act('scenario-save', async () => {
    const stages = scenarioStages.map(stage => ({ type: stage.type, caseId: stage.caseId ?? null, failurePolicy: stage.failurePolicy }));
    const body = { name: scenarioName, description: scenarioDescription, stages };
    if (editingScenario) {
      await put<Scenario>(`/scenarios/${editingScenario.id}`, body);
    } else {
      await post<Scenario>(`/projects/${projectId}/scenarios`, body);
    }
    setScenarioOpen(false); await loadScenarios(); messageApi.success('场景已保存');
  });
  const archiveScenario = (item: Scenario) => act('scenario-archive', async () => {
    await api(`/scenarios/${item.id}`, { method: 'DELETE' });
    await loadScenarios(); messageApi.success('场景已归档');
  });
  const runScenario = (item: Scenario) => act('scenario-run', async () => {
    const run = await post<ScenarioRun>(`/scenarios/${item.id}/runs`);
    setScenarioProgress(null); setScenarioRunId(run.id); setScenarioOpen(false);
    messageApi.success(`场景任务 #${run.id} 已提交`);
  });
  const stopScenario = () => act('scenario-stop', async () => {
    if (!scenarioRunId) return;
    const progress = await post<ScenarioProgress>(`/scenario-runs/${scenarioRunId}/stop`);
    setScenarioProgress(progress);
  });
  const updateScenarioStage = (index: number, patch: Partial<ScenarioStage>) =>
    setScenarioStages(stages => stages.map((stage, at) => at === index ? { ...stage, ...patch } : stage));
  const loadApiCases = async () => {
    if (projectId) setApiCases(await api<ApiCase[]>(`/projects/${projectId}/api-cases`));
  };
  const openApiCase = (item?: ApiCase) => {
    setEditingApiCase(item ?? null);
    setApiName(item?.name ?? ''); setApiDescription(item?.description ?? '');
    setApiMethod(item?.method ?? 'GET'); setApiPath(item?.path ?? '/');
    setApiHeaders(JSON.stringify(item?.headers ?? {}, null, 2));
    setApiQuery(JSON.stringify(item?.query ?? {}, null, 2));
    setApiBody(item?.body ?? '');
    setApiAssertions(JSON.stringify(item?.assertions ?? [{ type: 'STATUS_2XX' }], null, 2));
    setApiVariables(JSON.stringify(item?.variables ?? [], null, 2));
    setApiCleanup(item?.cleanup ? JSON.stringify(item.cleanup, null, 2) : '');
    setApiRun(null); setApiRunId(null); setApiCaseOpen(true);
  };
  const saveApiCase = () => act('api-save', async () => {
    let headers: Record<string, string>; let query: Record<string, string>;
    let assertions: ApiAssertion[]; let variables: ApiVariable[];
    let cleanup: ApiCase['cleanup'] = null;
    try {
      headers = JSON.parse(apiHeaders || '{}');
      query = JSON.parse(apiQuery || '{}');
      assertions = JSON.parse(apiAssertions || '[]');
      variables = JSON.parse(apiVariables || '[]');
      cleanup = apiCleanup.trim() ? JSON.parse(apiCleanup) : null;
    } catch {
      throw new Error('请求头/查询参数/断言/变量/清理请求必须是合法 JSON');
    }
    const body = { name: apiName, description: apiDescription, method: apiMethod, path: apiPath,
      headers, query, body: apiBody || null, assertions, variables, cleanup };
    if (editingApiCase) await put<ApiCase>(`/api-cases/${editingApiCase.id}`, body);
    else await post<ApiCase>(`/projects/${projectId}/api-cases`, body);
    setApiCaseOpen(false); await loadApiCases(); messageApi.success('接口用例已保存');
  });
  const archiveApiCase = (item: ApiCase) => act('api-archive', async () => {
    await api(`/api-cases/${item.id}`, { method: 'DELETE' });
    await loadApiCases(); messageApi.success('接口用例已归档');
  });
  const runApiCase = (item: ApiCase) => act('api-run', async () => {
    const run = await post<ApiRun>(`/api-cases/${item.id}/runs`);
    setApiRun(null); setApiRunId(run.id); messageApi.success(`接口任务 #${run.id} 已提交`);
  });
  const startBatch = (scope: 'SMOKE' | 'REGRESSION') => act('batch', async () => {
    const result = await post<RunBatch>(`/projects/${projectId}/run-batches`, { scope });
    setBatch(result); setBatchOpen(true);
    messageApi.success(`已提交 ${result.total} 条${scope === 'SMOKE' ? '冒烟' : '回归'}用例`);
  });
  const saveCase = () => act('save', async () => {
    const testData = draftTestData.filter(row => row.ref?.trim());
    const dataSets = draftDataSets.filter(set => set.name?.trim() || Object.values(set.values).some(value => value?.trim()));
    const body = { title: draftTitle, requirementText: requirement, steps: draftSteps.map(toStep), testData, dataSets };
    const saved = selectedCase
      ? await put<TestCase>(`/cases/${selectedCase.id}`, { ...body, version: selectedCase.version })
      : await post<TestCase>(`/projects/${projectId}/cases`, { ...body, pagePath: snapshot?.pagePath });
    setSelectedCase(saved); await refreshCases(); messageApi.success('草稿已保存');
  });
  const approve = (item: CaseSummary | TestCase) => act('approve', async () => {
    const saved = await post<TestCase>(`/cases/${item.id}/approve`, { version: item.version });
    setSelectedCase(saved); await refreshCases(); messageApi.success('用例已审核，可执行');
  });
  const submitRun = async (item: TestCase, approveDraft: boolean, inputs: Record<string, string>, visible: boolean) => {
    let version = item.version;
    if (approveDraft) {
      const approved = await post<TestCase>(`/cases/${item.id}/approve`, { version: item.version });
      version = approved.version;
      setSelectedCase(approved);
      setRunSetup(current => current?.item.id === item.id ? { ...current, item: approved, approve: false } : current);
      void refreshCases().catch(() => undefined);
    }
    const run = await post<Run>(`/cases/${item.id}/runs`, { version, inputs, visibleBrowser: visible,
      keepBrowserOpenOnFailure: visible && keepBrowserOpen });
    setRunInputs({}); setRunSetup(null);
    setMonitoredRun(run);
    setSelectedReport(null); setEditorOpen(false); setView('runs'); messageApi.success(`任务 #${run.id} 已提交`);
    await loadRuns(projectId, 1);
  };
  const submitBatchRun = async (item: TestCase, approveDraft: boolean, visible: boolean) => {
    let version = item.version;
    if (approveDraft) {
      const approved = await post<TestCase>(`/cases/${item.id}/approve`, { version: item.version });
      version = approved.version;
      setSelectedCase(approved);
      void refreshCases().catch(() => undefined);
    }
    const runs = await post<Run[]>(`/cases/${item.id}/runs/batch`, {
      version, visibleBrowser: visible, keepBrowserOpenOnFailure: visible && keepBrowserOpen,
    });
    setRunSetup(null);
    setSelectedReport(null); setEditorOpen(false); setView('runs');
    if (runs.length) setMonitoredRun(runs[0]);
    messageApi.success(`已按 ${runs.length} 组数据提交任务`);
    await loadRuns(projectId, 1);
  };
  const startRun = (item: CaseSummary | TestCase, approveDraft = false) => act('run', async () => {
    const detail = 'steps' in item ? item : await api<TestCase>(`/cases/${item.id}`);
    const generated = new Map((detail.testData ?? []).map(data => [data.ref, data]));
    const references = new Map<string, { name: string; label: string; description: string | null; sensitive: boolean; generated: boolean }>();
    const initial: Record<string, string> = {};
    for (const step of detail.steps) {
      const element = detail.elementMap.elements.find(candidate => candidate.elementId === step.targetElementId);
      const name = element?.label || element?.ariaLabel || element?.placeholder || element?.name;
      for (const reference of [step.params.secretRef, step.expected.secretRef]) {
        if (typeof reference === 'string' && !references.has(reference)) {
          const data = generated.get(reference);
          if (data?.value) initial[reference] = data.value;
          references.set(reference, {
            name: reference,
            label: data?.label || name || reference.replace(/^(RUN_INPUT_|TEST_SECRET_)/, '').replace(/_/g, ' '),
            description: data?.description ?? null,
            sensitive: !!data?.sensitive,
            generated: !!data?.value,
          });
        }
      }
    }
    setRunInputs(initial);
    setRunSetup({ item: detail, approve: approveDraft, fields: Array.from(references.values()) });
  });
  const deleteCase = (item: CaseSummary | TestCase) => act('caseDelete', async () => {
    await api(`/cases/${item.id}`, { method: 'DELETE' });
    setSelectedCaseIds(current => current.filter(id => id !== item.id));
    if (selectedCase?.id === item.id) { setSelectedCase(null); setEditorOpen(false); }
    await refreshCases(); messageApi.success('用例已删除');
  });
  const deleteSelectedCases = () => act('caseDelete', async () => {
    if (!selectedCaseIds.length) return;
    const result = await post<{ deleted: number; skipped: number }>(
      `/projects/${projectId}/cases/delete`, { caseIds: selectedCaseIds });
    setSelectedCaseIds([]);
    if (selectedCase && selectedCaseIds.includes(selectedCase.id)) { setSelectedCase(null); setEditorOpen(false); }
    await refreshCases();
    messageApi.success(`已删除 ${result.deleted} 条用例` + (result.skipped ? `，${result.skipped} 条正在执行或不存在，已跳过` : ''));
  });
  const showReport = (run: Run) => act('report', async () => {
    const report = await api<Report>(`/runs/${run.id}/report`);
    setSelectedReport(report); setEditedAnalysis(report.aiAnalysis ?? '');
    setEditedReportTitle(settings?.reportTitle ?? 'Web 自动化测试报告');
  });
  const saveModel = () => act('settings', async () => {
    if (!settings || !savedSettings) return;
    const saved = await put<Settings>('/settings', {
      ...savedSettings, aiBaseUrl: settings.aiBaseUrl, aiModel: settings.aiModel,
      apiKey: apiKeyInput, clearApiKey: false,
    });
    setSavedSettings(saved);
    setSettings({ ...settings, aiBaseUrl: saved.aiBaseUrl, aiModel: saved.aiModel, apiKeyConfigured: saved.apiKeyConfigured });
    setApiKeyInput(''); messageApi.success('模型配置已保存');
  });
  const saveCaseSettings = () => act('settings', async () => {
    if (!settings || !savedSettings) return;
    const saved = await put<Settings>('/settings', {
      ...settings, aiBaseUrl: savedSettings.aiBaseUrl, aiModel: savedSettings.aiModel,
      apiKey: '', clearApiKey: false,
    });
    setSavedSettings(saved);
    setSettings({ ...saved, aiBaseUrl: settings.aiBaseUrl, aiModel: settings.aiModel });
    messageApi.success('用例与报告设置已保存');
  });
  const clearApiKey = () => act('settings', async () => {
    if (!settings || !savedSettings) return;
    const saved = await put<Settings>('/settings', { ...savedSettings, apiKey: '', clearApiKey: true });
    setSavedSettings(saved);
    setSettings({ ...settings, apiKeyConfigured: saved.apiKeyConfigured });
    setApiKeyInput(''); messageApi.success('已清除保存的 API Key');
  });
  const verifyAi = () => act('verifyAi', async () => {
    const result = await post<{ connected: boolean; model: string }>('/settings/verify-ai');
    if (result.connected) messageApi.success(`模型接口已连接：${result.model}`);
  });
  const addTarget = () => act('target', async () => {
    await post<AllowedTarget>('/target-allowlist', { origin: targetInput.trim() });
    setAllowedTargets(await api<AllowedTarget[]>('/target-allowlist'));
    setTargetInput(''); messageApi.success('站点已加入白名单');
  });
  const removeTarget = (origin: string) => act('target', async () => {
    await api('/target-allowlist', { method: 'DELETE', body: JSON.stringify({ origin }) });
    setAllowedTargets(await api<AllowedTarget[]>('/target-allowlist'));
    messageApi.success('站点已移出白名单');
  });
  const createUser = () => act('user', async () => {
    await post('/auth/users', { username: newUsername.trim(), password: newPassword, role: newRole, email: newEmail.trim() });
    setUsers(await api<UserInfo[]>('/auth/users')); setNewUsername(''); setNewPassword(''); setNewEmail('');
    messageApi.success('成员已添加');
  });
  const saveMemberEmail = () => act('member-email', async () => {
    if (!emailMember) return;
    await put(`/auth/users/${emailMember.id}/email`, { email: emailValue.trim() });
    setUsers(await api<UserInfo[]>('/auth/users'));
    setEmailMember(null); setEmailValue('');
    messageApi.success('找回密码邮箱已保存');
  });
  const changeMemberRole = (id: string, role: UserInfo['role']) => act('member-role', async () => {
    await put(`/auth/users/${id}/role`, { role });
    setUsers(await api<UserInfo[]>('/auth/users'));
    messageApi.success('成员权限已更新');
  });
  const resetMemberPassword = () => act('member-password', async () => {
    if (!resetMember) return;
    await put(`/auth/users/${resetMember.id}/password`, { password: resetValue });
    setResetMember(null); setResetValue('');
    messageApi.success('密码已重置，旧会话和 MCP 令牌已撤销');
  });
  const createWorkspace = () => act('workspace', async () => {
    await post('/auth/workspaces', { name: workspaceName.trim() });
    setWorkspaceName(''); setWorkspaceOpen(false); await refreshSession(); messageApi.success('工作空间已创建，可在顶部切换');
  });
  const switchWorkspace = (id: string) => act('workspace', async () => {
    await post(`/auth/workspaces/${id}/switch`); await refreshSession();
    setProjectId(''); setSelectedProject(null); setMcpToken(''); await loadProjects(1);
  });
  const logout = () => act('logout', async () => { await post('/auth/logout'); await refreshSession(); });
  const rotateMcpToken = () => act('mcp', async () => {
    const result = await post<{ token: string }>('/auth/mcp-token/rotate');
    setMcpToken(result.token); messageApi.success('新令牌仅显示一次，请立即保存到 Agent 客户端');
  });
  const revokeMcpToken = () => act('mcp', async () => {
    await api('/auth/mcp-token', { method: 'DELETE' }); setMcpToken('');
    messageApi.success('当前工作空间的 MCP 令牌已撤销');
  });
  const assistantSnapshot = project?.id === projectId && snapshot?.pagePath === pagePath ? snapshot : null;
  const currentWorkspaceName = session.workspaces.find(item => item.id === String(session.user?.workspaceId))?.name || '当前工作空间';
  const caseMcpPrompt = [
    '请连接本机 WebTest MCP，使用平台内置 Playwright 浏览器探索页面并设计测试用例。',
    `使用 Streamable HTTP，地址 ${mcpUrl}。Bearer 令牌由我在客户端的安全配置中填入。`,
    `当前工作空间：${currentWorkspaceName}。MCP 令牌只属于令牌生成时所在的工作空间，不是你看到的历史工作空间。`,
    `目标项目：${project?.name || '<项目名称>'}；目标地址：${project?.baseUrl || '<项目根地址>'}；起始页面：${assistantSnapshot?.pagePath || pagePath || '<页面路径>'}。`,
    '先调用 list_projects，确认返回的 workspaceName 与上面一致；如果 workspaceName 不一致，说明客户端令牌属于其他工作空间，请停止并报告，不要在旧工作空间继续，也不要猜测项目编号。',
    '调用 resolve_project（传 name/baseUrl/pagePath）或在 list_projects 中按名称与地址匹配目标项目，使用返回的 projectId；禁止使用历史编号或猜测编号。',
    '先调用 list_skills 和 get_skill("webtest-test-design") 读取测试覆盖规则。用 browser_open 打开页面，browser_snapshot 读取元素，browser_act 探索菜单/表单，完成后 browser_close。',
    '多页流程：用 scan_page 逐页扫描，再调用 get_flow_context 获取合并上下文（元素前缀 P1_/P2_/P3_）。无法从页面确认的跳转或文案标为待验证。',
    '按 Skill 的覆盖维度设计用例，为每条用例填写 coverage（caseType/technique/priority/tags）。账号、密码和可变数据使用 RUN_INPUT_ 开头的 secretRef。',
    '调用 validate_case 校验（支持 additionalPages 跨页），通过后用相同参数调用一次 import_case。以返回的编号和状态汇报，测试人员在工作台审核并执行。',
    '导入后把 import_case 返回的用例编号按测试顺序调用 create_test_guide 生成测试向导（编号必须与工作台显示一致），再调用 export_test_guide 导出 Markdown/下载地址。',
  ].join('\n');
  const apiMcpPrompt = [
    '请连接本机 WebTest MCP，为当前项目生成接口测试用例，并调用平台执行验证。',
    `使用 Streamable HTTP，地址 ${mcpUrl}。Bearer 令牌由我在客户端的安全配置中填入。`,
    `当前工作空间：${currentWorkspaceName}。目标项目：${project?.name || '<项目名称>'}；目标地址（baseUrl）：${project?.baseUrl || '<项目根地址>'}。`,
    '先调用 list_projects 核对 workspaceName 与上面一致；不一致说明令牌属于其他工作空间，停止并报告。再用 resolve_project 按名称/地址解析项目，使用返回的 projectId，禁止使用历史编号。',
    '接口用例必须基于我提供的接口文档、curl、抓包或页面可确认的信息；缺少接口路径、方法、参数或预期结果时先向我确认，禁止编造接口地址和断言期望。',
    '对每个接口调用 create_api_case，字段：name、method、path（以 / 开头，相对项目 baseUrl）、headers、query、body、assertions、variables、cleanup（可选）。',
    '断言可用：STATUS_EQUALS、STATUS_2XX、BODY_CONTAINS、JSON_PATH_EQUALS、JSON_PATH_EXISTS、HEADER_EQUALS、RESPONSE_TIME_LT。动态数据用 variables 的 API_VAR_ 变量和 {{randomEmail}} 等模板；测试数据清理用 cleanup 请求。',
    '创建后调用 run_api_case，再用 get_api_run 轮询读取结果；向我汇报每条用例编号、运行编号、HTTP 状态、断言明细和失败原因。',
    '如果我的接口信息不足，先列出需要我补充的字段，不要生成无法验证的用例。',
  ].join('\n');
  const mcpPrompt = mcpPromptMode === 'api' ? apiMcpPrompt : caseMcpPrompt;
  const copyMcpPrompt = () => act('copy-mcp', async () => {
    await navigator.clipboard.writeText(mcpPrompt);
    messageApi.success('已复制连接与导入指令');
  });
  const generateReport = () => act('generateReport', async () => {
    if (!selectedReport) return;
    const updated = await post<Report>(`/runs/${selectedReport.run.id}/report/ai-analysis`);
    setSelectedReport(updated); setEditedAnalysis(updated.aiAnalysis ?? '');
    messageApi.success('AI 报告分析已提交，生成状态会自动更新');
  });
  const exportReport = (format: 'md' | 'mdzip' | 'docx' | 'pdf') => act('export', async () => {
    if (!selectedReport) return;
    const response = await fetch(`/api/v1/runs/${selectedReport.run.id}/report/export?format=${format}`,
      { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json', 'X-Webtest-Request': '1' },
        body: JSON.stringify({ editedTitle: editedReportTitle, editedAnalysis }) });
    if (!response.ok) {
      const error = await response.json().catch(() => ({})) as { message?: string };
      throw new Error(error.message || '报告导出失败');
    }
    const url = URL.createObjectURL(await response.blob());
    const link = document.createElement('a'); link.href = url;
    link.download = `webtest-report-${selectedReport.run.id}.${format === 'mdzip' ? 'zip' : format}`;
    link.click(); window.setTimeout(() => URL.revokeObjectURL(url), 30_000);
  });

  const exportGuide = (format: 'md' | 'docx' | 'pdf') => act('guide-export', async () => {
    const guide = guides.find(item => item.id === selectedGuideId);
    if (!guide) return;
    const response = await fetch(`/api/v1/test-guides/${guide.id}/export?format=${format}`, {
      credentials: 'same-origin', headers: { 'X-Webtest-Request': '1' },
    });
    if (!response.ok) throw new Error('测试向导导出失败');
    const url = URL.createObjectURL(await response.blob());
    const link = document.createElement('a'); link.href = url;
    link.download = `test-guide-${guide.id}.${format}`;
    link.click(); window.setTimeout(() => URL.revokeObjectURL(url), 30_000);
  });
  const selectedGuide = guides.find(item => item.id === selectedGuideId) ?? null;
  const priorityRank = (priority?: string | null) => priority === 'P0' ? 0 : priority === 'P1' ? 1 : priority === 'P2' ? 2 : 3;
  const flowItems: FlowItem[] = selectedGuide
    ? selectedGuide.nodes.map(node => ({ id: node.caseId, title: node.title, status: node.status,
        pagePath: node.pagePath, priority: node.coverage?.priority ?? null, caseType: node.coverage?.caseType ?? null }))
    : [...cases].sort((left, right) => priorityRank(left.coverage?.priority) - priorityRank(right.coverage?.priority)
        || Number(left.id) - Number(right.id)).map(item => ({ id: item.id, title: item.title, status: item.status,
        pagePath: item.pagePath, priority: item.coverage?.priority ?? null, caseType: item.coverage?.caseType ?? null }));

  const elementColumns: ColumnsType<DomElement> = [
    { title: '元素', dataIndex: 'elementId', width: 90, render: value => <span className="mono strong">{value}</span> },
    { title: '类型', width: 135, render: (_, item) => <span className="mono">{item.tagName}{item.type ? `[${item.type}]` : ''}</span> },
    { title: '名称 / 文本', render: (_, item) => item.label || item.ariaLabel || item.placeholder || item.text || item.name || '—' },
    { title: '定位', width: 175, render: (_, item) => { const c = item.locatorCandidates.find(value => value.verifiedUnique); return c ? <span className="mono">{c.strategy}: {c.value}</span> : <Tag>待确认</Tag>; } },
  ];
  const caseColumns: ColumnsType<CaseSummary> = [
    { title: '编号', dataIndex: 'id', width: 80, fixed: 'left', render: value => <span className="mono strong">#{value}</span> },
    { title: '用例', dataIndex: 'title', render: (_, item) => <button className="text-link" onClick={() => openEditor(item)}>{item.title}</button> },
    { title: '页面', dataIndex: 'pagePath', width: 185, render: value => <span className="mono">{value}</span> },
    { title: '来源', dataIndex: 'source', width: 85, render: value => ({ MANUAL: '手工', AI: '模型', MCP: 'MCP', GENERATED: '规则' })[String(value)] || value },
    { title: '覆盖', width: 165, render: (_, item) => {
      const coverage = item.coverage;
      if (!coverage) return <span className="quiet-text">未标注</span>;
      return <div className="coverage-cell">
        {coverage.caseType && <Tag>{caseTypeText[coverage.caseType] || coverage.caseType}</Tag>}
        {coverage.priority && <Tag color="geekblue">{coverage.priority}</Tag>}
        {!!coverage.tags?.length && <small className="quiet-text" title={coverage.tags.join('、')}>{coverage.tags.slice(0, 2).join('、')}</small>}
      </div>;
    } },
    { title: '状态', dataIndex: 'status', width: 105, render: value => <Status value={value} /> },
    { title: '更新', dataIndex: 'updatedAt', width: 180, render: when },
    { title: '操作', width: 235, render: (_, item) => <Space>
      {item.status === 'DRAFT' && <Button size="small" onClick={() => approve(item)} loading={busy === 'approve'}>审核</Button>}
      {item.status === 'READY' && <Button size="small" type="primary" onClick={() => startRun(item)} loading={busy === 'run'}>执行</Button>}
      <Button size="small" onClick={() => openEditor(item)}>查看</Button>
      <Popconfirm title="删除此用例？" description="将从列表移除；历史执行记录仍会保留。" onConfirm={() => deleteCase(item)}>
        <Button size="small" danger loading={busy === 'caseDelete'}>删除</Button>
      </Popconfirm></Space> },
  ];
  const runColumns: ColumnsType<Run> = [
    { title: '任务', dataIndex: 'id', width: 90, render: value => <span className="mono strong">#{value}</span> },
    { title: '用例', dataIndex: 'caseId', width: 100, render: value => <span className="mono">#{value}</span> },
    { title: '状态', dataIndex: 'status', width: 105, render: value => <Status value={value} /> },
    { title: '数据行', dataIndex: 'dataSetName', width: 120, render: value => value || '—' },
    { title: '通过 / 失败', render: (_, item) => `${item.passedCount} / ${item.failedCount}` },
    { title: '创建时间', dataIndex: 'createdAt', width: 180, render: when },
    { title: '操作', width: 100, render: (_, item) => item.finishedAt
      ? <Button size="small" onClick={() => showReport(item)}>查看报告</Button>
      : <Button size="small" onClick={() => setMonitoredRun(item)}>查看进度</Button> },
  ];
  const editorSnapshot = selectedCase?.elementMap ?? snapshot;
  const hasUnsavedCaseChanges = !!selectedCase && (
    draftTitle !== selectedCase.title || requirement !== selectedCase.requirementText ||
    JSON.stringify(draftSteps) !== JSON.stringify(selectedCase.steps.map(fromStep)) ||
    JSON.stringify(draftTestData) !== JSON.stringify(selectedCase.testData ?? []) ||
    JSON.stringify(draftDataSets) !== JSON.stringify(selectedCase.dataSets ?? [])
  );
  const dataRefs = Array.from(new Set(draftTestData.map(item => item.ref?.trim()).filter(Boolean))) as string[];
  const aiReady = !!(savedSettings?.apiKeyConfigured && savedSettings.aiBaseUrl && savedSettings.aiModel);
  const isAdmin = session.user?.role === 'ADMIN';
  const modelDirty = !!apiKeyInput || savedSettings?.aiBaseUrl !== settings?.aiBaseUrl || savedSettings?.aiModel !== settings?.aiModel;
  const nav: [View, string][] = [['projects', '项目'], ['page', '页面结构'], ['cases', '测试用例'], ['runs', '执行记录'], ['scenarios', '测试场景'], ['api', '接口测试']];
  if (isAdmin) nav.push(['members', '成员管理'], ['audit', '操作日志']);
  nav.push(['settings', '设置']);

  return <ConfigProvider theme={{ algorithm: colorMode === 'dark' ? antdTheme.darkAlgorithm : antdTheme.defaultAlgorithm, token: { colorPrimary: colorMode === 'dark' ? '#a995eb' : '#6853b4', colorInfo: colorMode === 'dark' ? '#a995eb' : '#6853b4', colorSuccess: colorMode === 'dark' ? '#5fc4a7' : '#168766', colorWarning: '#c99554', colorError: '#d56d75', colorBgBase: colorMode === 'dark' ? '#18191d' : '#ffffff', borderRadius: 6, fontFamily: '"Inter", "Noto Sans SC", "Microsoft YaHei", sans-serif' }, components: { Button: { primaryShadow: 'none' }, Table: { headerBg: colorMode === 'dark' ? '#24262b' : '#f6f7f9' } } }}>
    {contextHolder}
    <Tour open={tourOpen} onClose={() => {
      setTourOpen(false);
      window.localStorage.setItem(`webtest-tour-${session.user?.userId}-${session.user?.workspaceId}`, 'done');
    }} steps={[
      { title: '建立测试项目', description: '从“项目”进入，填写目标站点，再选择要测试的页面。', target: () => document.querySelector<HTMLElement>('.nav-glyph-projects')! },
      { title: '读取页面结构', description: '扫描页面后，系统会列出可定位的交互元素。', target: () => document.querySelector<HTMLElement>('.nav-glyph-page')! },
      { title: '编写或生成用例', description: '根据页面元素编写步骤；模型草稿需要审核后才能执行。', target: () => document.querySelector<HTMLElement>('.nav-glyph-cases')! },
      { title: '执行与查看报告', description: '运行测试后，在执行记录查看真实结果、失败截图和导出文件。', target: () => document.querySelector<HTMLElement>('.nav-glyph-runs')! },
      { title: '工作台设置', description: '在这里配置模型、站点白名单和 MCP 连接。管理员可以从侧栏进入成员管理。', target: () => document.querySelector<HTMLElement>('.nav-glyph-settings')! },
    ]} />
    <div className="app-shell"><aside className="sidebar">
      <button type="button" className="sidebar-home" onClick={() => setView('projects')} aria-label="WebTest 项目首页"><span aria-hidden="true">W</span><strong>WebTest</strong></button>
      <div className="side-caption">工作空间</div><nav aria-label="主导航">
        {nav.map(([key, text]) =>
          <button key={key} aria-label={text} aria-current={view === key ? 'page' : undefined} className={`nav-item ${view === key ? 'active' : ''}`} onClick={() => setView(key)}><span className={`nav-glyph nav-glyph-${key}`} aria-hidden="true" />{text}</button>)}
        <button type="button" className="nav-item" onClick={() => { setMcpPromptMode('case'); setMcpOpen(true); }}><span className="nav-glyph nav-glyph-mcp" aria-hidden="true" />MCP 通道</button>
      </nav>
    </aside><main className="workspace"><header className="topbar">
      <div className="breadcrumbs">工作空间 <span>/</span> {project?.name || '选择项目'} <span>/</span> <strong>{nav.find(([key]) => key === view)?.[1]}</strong></div>
       <div className="topbar-actions"><Select className="workspace-picker" aria-label="切换工作空间" value={String(session.user?.workspaceId)} onChange={switchWorkspace} options={session.workspaces.map(item => ({ value: item.id, label: item.name }))} /><Select className="project-picker" value={projectId || undefined} placeholder="选择项目" onChange={setProjectId} options={[...projects, ...(project && !projects.some(item => item.id === project.id) ? [project] : [])].map(item => ({ value: item.id, label: item.name }))} /><button className="theme-toggle" type="button" aria-label={`切换到${colorMode === 'dark' ? '浅色' : '深色'}界面`} aria-pressed={colorMode === 'dark'} onClick={() => setColorMode(current => current === 'dark' ? 'light' : 'dark')}><span className="theme-toggle-glyph" aria-hidden="true" />{colorMode === 'dark' ? '深色' : '浅色'}</button><Button size="small" onClick={logout}>{session.user?.username} · 退出</Button></div>
    </header><div className="content">
      {notice && <Alert className="notice" type="error" showIcon message={notice} closable onClose={() => setNotice('')} />}
      {view === 'projects' && <><div className="page-heading"><div><h1>测试项目</h1><p>管理目标站点，并从一个页面开始扫描。</p></div><Space wrap><Checkbox checked={showHidden} onChange={event => setShowHidden(event.target.checked)}>显示隐藏项目</Checkbox>{isAdmin && <Button onClick={() => setWorkspaceOpen(true)}>新建工作空间</Button>}<Button type="primary" onClick={() => openProjectEditor()}>新建项目</Button></Space></div>
        <div className="project-grid">{projects.map(item => <div key={item.id} className={`project-tile ${item.id === projectId ? 'selected' : ''}`} role="button" tabIndex={0}
          onClick={() => { setProjectId(item.id); setView('page'); }}
          onKeyDown={event => { if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); setProjectId(item.id); setView('page'); } }}>
          <span className="tile-top"><span className="tile-icon">{item.name.slice(0, 1)}</span><span><Status value={item.status} />{item.hidden && <Tag style={{ marginLeft: 6 }}>已隐藏</Tag>}</span></span>
          <strong>{item.name}</strong><span className="mono tile-url">{item.baseUrl}</span><span className="tile-description">{item.description || '暂无项目说明'}</span>
          <span className="tile-actions" onClick={event => event.stopPropagation()} onKeyDown={event => event.stopPropagation()}>
            <Button size="small" onClick={() => openProjectEditor(item)}>管理</Button>
            {item.status === 'ARCHIVED'
              ? <Button size="small" onClick={() => restoreProject(item)}>恢复</Button>
              : <Button size="small" onClick={() => archiveProject(item)}>归档</Button>}
            <Button size="small" onClick={() => toggleProjectHidden(item)}>{item.hidden ? '显示' : '隐藏'}</Button>
            <Button size="small" danger onClick={() => deleteProject(item)}>删除</Button>
          </span>
          <span className="tile-bottom"><span>最近扫描：{item.domPagePath || '尚未扫描'}</span><span>打开项目</span></span>
        </div>)}</div>{projectTotal > 15 && <Pagination className="list-pagination" current={projectPage} pageSize={15} total={projectTotal} showSizeChanger={false} onChange={page => void loadProjects(page)} />}{!projects.length && <Empty description={showHidden ? '尚无项目。' : '尚无项目。创建项目后即可扫描页面。'} />}</>}
      {view === 'page' && <><div className="page-heading"><div><h1>页面结构</h1><p>浏览器读取交互元素，并验证可用的定位方式。</p></div><Space><span className="context-url mono">{project?.baseUrl || '未选择项目'}</span>{project && <Button onClick={() => openProjectEditor(project)}>管理项目</Button>}</Space></div>
        <section className="scan-bar"><div><label>页面路径{project && <small> · 项目 #{project.id}</small>}</label><Input list="known-page-paths" value={pagePath} onChange={event => setPagePath(event.target.value)} placeholder="/login" /><datalist id="known-page-paths">{Array.from(new Set([...pages, ...snapshots.map(item => item.pagePath)])).map(value => <option value={value} key={value} />)}</datalist></div>
          <Button type="primary" loading={busy === 'scan'} disabled={!projectId || project?.status !== 'ACTIVE'} onClick={scan}>扫描页面</Button></section>
        {!!snapshots.length && <div className="snapshot-list"><strong>已保存的页面</strong><div>{snapshots.map(item => <button className={pagePath === item.pagePath ? 'selected' : ''} key={item.pagePath} onClick={() => setPagePath(item.pagePath)}><span className="mono">{item.pagePath}</span><small>{item.totalElements} 个元素 · {when(item.scannedAt)}{item.truncated ? ' · 已截断' : ''}</small></button>)}</div></div>}
        {snapshot ? <><div className="section-heading"><div><h2>元素清单</h2><p><span className="mono">{snapshot.pagePath}</span> · 扫描于 {when(snapshot.scannedAt)}</p></div><div className="scan-count"><strong>{readyElements.length}</strong><span>个可定位元素</span></div></div>
          {snapshot.truncated && <Alert type="warning" showIcon message="元素列表已截断，请缩小页面范围" />}
          <Table className="data-table" rowKey="elementId" columns={elementColumns} dataSource={snapshot.elements} pagination={{ pageSize: 15 }} scroll={{ x: 760 }} size="middle" />
          <div className="table-foot">页面共有 {snapshot.totalElements} 个交互元素；拦截了 {snapshot.blockedRequests} 个非授权请求。</div>
          {!snapshot.elements.length && <Alert type="warning" showIcon message="此快照没有交互元素。若页面应有表单或按钮，请重新扫描并查看提示。" />}
          <Button className="next-action" onClick={() => { setView('cases'); openEditor(); }}>基于此页面编写用例</Button>
        </> : <div className="quiet-empty"><Empty description="先选择页面路径并执行扫描，元素会显示在这里。" /></div>}</>}
      {view === 'cases' && <><div className="page-heading"><div><h1>测试用例</h1><p>当前页面快照 <span className="mono">{assistantSnapshot?.pagePath || '未选择'}</span></p></div><Space wrap><Button disabled={!projectId} onClick={() => act('cases', refreshCases)}>刷新</Button><Popconfirm title={`删除选中的 ${selectedCaseIds.length} 条用例？`} description="将从列表移除；正在执行或历史记录不会被删除。" disabled={!selectedCaseIds.length} onConfirm={deleteSelectedCases}><Button danger disabled={!selectedCaseIds.length} loading={busy === 'caseDelete'}>删除选中{selectedCaseIds.length ? `（${selectedCaseIds.length}）` : ''}</Button></Popconfirm><Button disabled={!assistantSnapshot} onClick={() => { setDesignCases([]); setDesignOpen(true); }}>测试设计</Button><Button disabled={!projectId} loading={busy === 'batch'} onClick={() => startBatch('SMOKE')}>冒烟</Button><Button disabled={!projectId} loading={busy === 'batch'} onClick={() => startBatch('REGRESSION')}>回归</Button><Button onClick={() => { setMcpPromptMode('case'); setMcpOpen(true); }}>MCP 通道</Button><Button onClick={() => setGenerateOpen(true)}>测试助手</Button><Button type="primary" disabled={!assistantSnapshot} onClick={() => openEditor()}>编写用例</Button></Space></div>
        <div className="case-view-bar">
          <Radio.Group value={caseViewMode} onChange={event => setCaseViewMode(event.target.value)} optionType="button" buttonStyle="solid">
            <Radio.Button value="list">列表视图</Radio.Button>
            <Radio.Button value="flow">流程图视图</Radio.Button>
          </Radio.Group>
          <span className="quiet-text">列表显示编号；流程图按测试向导顺序展示「开始 → 用例节点 → 结束」。</span>
        </div>
        {caseViewMode === 'list'
          ? <Table className="data-table" rowKey="id" columns={caseColumns} dataSource={cases} loading={busy === 'cases'}
              rowSelection={{ selectedRowKeys: selectedCaseIds, onChange: keys => setSelectedCaseIds(keys.map(String)) }}
              pagination={{ current: casePage, pageSize: 15, total: caseTotal, showSizeChanger: false, onChange: page => void loadCases(projectId, page) }} scroll={{ x: 1260 }} locale={{ emptyText: '暂无用例。先扫描页面，再编写测试步骤。' }} />
          : <div className="flow-panel">
              <div className="guide-toolbar">
                <Select allowClear showSearch optionFilterProp="label" style={{ minWidth: 320 }}
                  value={selectedGuideId ?? undefined} placeholder="未选择测试向导（按优先级临时排序）"
                  options={guides.map(guide => ({ value: guide.id, label: `#${guide.id} ${guide.name}（${guide.nodes.length} 步）` }))}
                  onChange={value => setSelectedGuideId(value ?? null)} />
                <Space wrap>
                  <Button disabled={!selectedGuide} loading={busy === 'guide-export'} onClick={() => exportGuide('md')}>导出 MD</Button>
                  <Button disabled={!selectedGuide} loading={busy === 'guide-export'} onClick={() => exportGuide('docx')}>导出 Word</Button>
                  <Button disabled={!selectedGuide} loading={busy === 'guide-export'} onClick={() => exportGuide('pdf')}>导出 PDF</Button>
                </Space>
                <span className="quiet-text">{selectedGuide ? `向导来源：${selectedGuide.source}；步骤数：${selectedGuide.nodes.length}` : '暂无测试向导：按 P0 → P1 → P2 临时排序，可由 MCP 调用 create_test_guide 生成。'}</span>
              </div>
              {flowItems.length ? <div className="flow-canvas">
                <div className="flow-pill start">开始</div>
                {flowItems.map((item, index) => <div className="flow-step" key={`${item.id}-${index}`}>
                  <span className="flow-arrow">→</span>
                  <button className={`flow-node status-${item.status.toLowerCase()}`} onClick={() => openEditor({ id: item.id } as CaseSummary)}>
                    <span className="flow-order">{index + 1}</span>
                    <strong>#{item.id} {item.title}</strong>
                    <span className="flow-node-tags">
                      {item.priority && <Tag color="geekblue">{item.priority}</Tag>}
                      {item.caseType && <Tag>{caseTypeText[item.caseType] || item.caseType}</Tag>}
                      <Status value={item.status} />
                    </span>
                    <small className="mono quiet-text">{item.pagePath}</small>
                  </button>
                </div>)}
                <span className="flow-arrow">→</span><div className="flow-pill end">结束</div>
              </div> : <Empty description="当前项目还没有可放入流程图的用例" />}
            </div>}
        {coverage && <section className="coverage-panel">
          <div className="section-heading"><div><h2>覆盖矩阵</h2><p>项目共 {coverage.totalCases} 条带覆盖标签的用例；按测试类型与设计方法统计。</p></div></div>
          <div className="coverage-grid">{coverage.dimensions.map(item => <div key={item.caseType} className={item.total > 0 ? 'coverage-item covered' : 'coverage-item gap'}>
            <span>{item.label}</span><strong>{item.total}</strong>
            <small>{Object.entries(item.techniques).map(([key, value]) => `${key}:${value}`).join(' · ') || '—'}</small>
          </div>)}</div>
          {!!coverage.gaps.length && <p className="assistant-context">缺口：{coverage.gaps.map(item => item.label).join('、')}</p>}
        </section>}
      </>}
      {view === 'runs' && <><div className="page-heading"><div><h1>执行记录</h1><p>结果来自独立 Chromium 任务；失败时保留步骤与截图。</p></div><Button onClick={() => projectId && loadProjectData(projectId)}>刷新记录</Button></div>
        {monitoredRun?.projectId === projectId && <RunMonitor key={monitoredRun.id} runId={monitoredRun.id} onReport={showReport} onClose={() => setMonitoredRun(null)} />}
        <Table className="data-table" rowKey="id" columns={runColumns} dataSource={runs} pagination={{ current: runPage, pageSize: 15, total: runTotal, showSizeChanger: false, onChange: page => void loadRuns(projectId, page) }} scroll={{ x: 700 }} locale={{ emptyText: '尚无执行记录。审核用例后启动测试。' }} />
        {selectedReport && <section className="report-panel"><div className="section-heading"><div><h2>任务 #{selectedReport.run.id} 报告</h2><p>{selectedReport.summary}</p></div><Status value={selectedReport.run.status} /></div>
          <div className="report-overview"><div><strong>{selectedReport.run.passedCount}</strong><span>通过步骤</span></div><div><strong>{selectedReport.run.failedCount}</strong><span>失败步骤</span></div><div className="result-meter"><span style={{ width: `${100 * selectedReport.run.passedCount / Math.max(1, selectedReport.run.passedCount + selectedReport.run.failedCount)}%` }} /></div></div>
          <div className="report-meta"><span>项目：{selectedReport.projectName || `#${selectedReport.run.projectId}`}</span><span>用例：{selectedReport.caseTitle || `#${selectedReport.run.caseId}`}</span><span>页面：{selectedReport.pagePath || '—'}</span><span>开始：{when(selectedReport.run.startedAt)}</span><span>结束：{when(selectedReport.run.finishedAt)}</span><span>用例版本：{selectedReport.run.caseVersion}</span><span>邮件：{mailText[selectedReport.mailStatus || ''] || '未发送'}{selectedReport.mailRecipient ? `（${selectedReport.mailRecipient}）` : ''}</span>{selectedReport.mailStatus === 'FAILED' && selectedReport.mailError && <span className="mail-error">原因：{selectedReport.mailError}</span>}</div>
          {!!Object.keys(selectedReport.testData || {}).length && <div className="report-testdata"><h3>测试数据（运行时实际值）</h3><div className="testdata-list">{Object.entries(selectedReport.testData).map(([ref, value]) => <div key={ref}><span className="mono">{ref}</span><code>{value || '（空）'}</code></div>)}</div></div>}
          <div className="step-results">{selectedReport.steps.map(step => <div className="result-entry" key={step.stepIndex}><div className="result-row"><span className="mono">{String(step.stepIndex).padStart(2, '0')}</span><Status value={step.status} /><strong>{actionLabels[step.action] || step.action}</strong><span>{step.message}</span><span className="mono">{step.durationMs} ms</span>{step.screenshotUrl && <a href={step.screenshotUrl} target="_blank" rel="noreferrer">失败截图</a>}</div>{step.status === 'FAILED' && <div className="result-evidence"><span>页面：{step.pageUrl || '未记录'}</span><span>预期：{step.expectedSummary || '未记录'}</span><span>实际：{step.actualSummary || '未记录'}</span><span>阶段：{step.failureStage || '未记录'}</span><span>严重程度：待人工评估</span>{step.failureStage === 'ASSERTION' && <span className="evidence-hint">判定提示：断言按页面实际地址和内容严格比较。若页面已按预期跳转，请核对断言地址；部分站点登录后会先回到首页，可改为验证登录后可见的文案，或先访问目标页面再断言。</span>}</div>}</div>)}</div>
          <div className="report-analysis"><div className="section-heading"><div><h2>分析与建议</h2><p>状态：{({ READY: 'AI 已生成', PENDING: '等待分析', RUNNING: '正在分析', NOT_CONFIGURED: '模型未配置', DISABLED: '自动分析已关闭', FAILED: '生成失败' } as Record<string, string>)[selectedReport.analysisStatus] || selectedReport.analysisStatus}。下方修改仅用于本次导出。</p></div><Button disabled={!aiReady || ['PENDING', 'RUNNING'].includes(selectedReport.analysisStatus)} loading={busy === 'generateReport'} onClick={generateReport}>重新生成 AI 分析</Button></div><label className="report-edit-label">报告标题<Input value={editedReportTitle} onChange={event => setEditedReportTitle(event.target.value)} maxLength={150} /></label><label className="report-edit-label">分析文字<Input.TextArea value={editedAnalysis} onChange={event => setEditedAnalysis(event.target.value)} rows={5} maxLength={5000} placeholder="可临时补充分析与建议；执行状态和步骤记录不可修改" /></label><div className="export-actions"><span>导出包含浏览器执行证据；Word/PDF 内嵌截图，ZIP 附带离线 Markdown 与截图。</span><Space wrap><Button loading={busy === 'export'} onClick={() => exportReport('md')}>导出 MD</Button><Button loading={busy === 'export'} onClick={() => exportReport('mdzip')}>下载证据包</Button><Button loading={busy === 'export'} onClick={() => exportReport('docx')}>导出 Word</Button><Button loading={busy === 'export'} onClick={() => exportReport('pdf')}>导出 PDF</Button></Space></div></div></section>}</>}
      {view === 'settings' && <>
        <div className="page-heading"><div><h1>工作台设置</h1></div>
          <Button onClick={() => setTourOpen(true)}>重新查看导览</Button></div>
        {settings ? <div className="settings-layout">
          <section className="settings-panel"><h2>外观</h2><div className="setting-row"><div><strong>界面主题</strong><p>只保存在当前浏览器。</p></div><Select value={colorMode} style={{ width: 130 }} onChange={setColorMode} options={[{ value: 'dark', label: '深色' }, { value: 'light', label: '浅色' }]} /></div></section>
          <section className="settings-panel"><h2>被测站点白名单</h2><p className="settings-help">管理员可添加明确授权的公网 HTTPS 站点。本地测试站由服务器配置管理；新增站点经过地址与 DNS 校验。</p>
            <div className="allowlist">{allowedTargets.map(item => <div key={item.origin}><span className="mono">{item.origin}</span><span>{item.builtIn ? '内置' : '管理员添加'}</span>{isAdmin && !item.builtIn && <Popconfirm title="移除此站点？" description="现有项目的后续扫描和执行会被拒绝。" onConfirm={() => removeTarget(item.origin)}><Button danger size="small">移除</Button></Popconfirm>}</div>)}</div>
            {isAdmin && <Space.Compact className="setting-input-row"><Input value={targetInput} onChange={event => setTargetInput(event.target.value)} placeholder="https://example.com" /><Button type="primary" loading={busy === 'target'} disabled={!targetInput.trim()} onClick={addTarget}>加入白名单</Button></Space.Compact>}
          </section>
          <section className="settings-panel"><h2>模型接口</h2><p className="settings-help">Web 智能分析使用 OpenAI 兼容 Chat Completions 接口，与 MCP Agent 通道相互独立。</p>
            <Form layout="vertical"><Form.Item label="接口基址"><Input disabled={!isAdmin} value={settings.aiBaseUrl} onChange={event => setSettings({ ...settings, aiBaseUrl: event.target.value })} placeholder="https://api.openai.com/v1" /></Form.Item>
              <Form.Item label="模型名"><Input disabled={!isAdmin} value={settings.aiModel} onChange={event => setSettings({ ...settings, aiModel: event.target.value })} placeholder="支持图像输入的模型名" /></Form.Item>
              {isAdmin && <Form.Item label={`API Key（${settings.apiKeyConfigured ? '已配置' : '未配置'}）`}><Input.Password value={apiKeyInput} onChange={event => setApiKeyInput(event.target.value)} autoComplete="new-password" placeholder="留空则保留现有 Key" /></Form.Item>}</Form>
            {isAdmin && <Space wrap><Button type="primary" loading={busy === 'settings'} onClick={saveModel}>保存模型配置</Button><Button disabled={!aiReady || modelDirty || busy === 'settings'} loading={busy === 'verifyAi'} onClick={verifyAi}>测试连接</Button><Button danger size="small" disabled={!settings.apiKeyConfigured || modelDirty || busy === 'settings'} onClick={clearApiKey}>清除已保存 Key</Button></Space>}
            <p className="settings-help">先保存配置，再测试连接。Key 加密保存在服务器，不在查询接口中回显。允许的 AI 主机：{settings.allowedAiHosts}</p></section>
          <section className="settings-panel"><h2>智能用例与报告</h2><div className="setting-row"><div><strong>发送页面截图</strong><p>生成用例时发送当前视口截图与结构化 DOM；请确认页面内容适合发送给模型服务。</p></div><Switch disabled={!isAdmin} checked={settings.visionEnabled} onChange={visionEnabled => setSettings({ ...settings, visionEnabled })} /></div>
            <div className="setting-row"><div><strong>每次生成用例数</strong><p>模型结果仍需审核。</p></div><Select disabled={!isAdmin} value={settings.maxCases} style={{ width: 90 }} onChange={maxCases => setSettings({ ...settings, maxCases })} options={[1, 2, 3].map(value => ({ value, label: String(value) }))} /></div>
            <div className="setting-row"><div><strong>完成后自动 AI 分析</strong><p>真实执行结果会先保存，模型失败不改变测试结论。</p></div><Switch disabled={!isAdmin} checked={settings.autoAiReport} onChange={autoAiReport => setSettings({ ...settings, autoAiReport })} /></div>
            <Form layout="vertical"><Form.Item label="报告标题"><Input disabled={!isAdmin} value={settings.reportTitle} onChange={event => setSettings({ ...settings, reportTitle: event.target.value })} maxLength={150} /></Form.Item></Form>
            {isAdmin && <Button loading={busy === 'settings'} onClick={saveCaseSettings}>保存用例与报告设置</Button>}</section>
          <MailSettings isAdmin={isAdmin} />
          <section className="settings-panel"><h2>测试规则 Skill</h2>
            <p className="settings-help">内置 Web 测试覆盖规则包（功能/负向/边界/流程/安全/无障碍）与用例设计契约。MCP 工具先调用 list_skills，再调用 get_skill 读取全文作为生成用例的上下文；这里提供 zip 下载。</p>
            {skills.length ? skills.map(item => <div className="setting-row" key={item.name}>
              <div><strong>{item.name} · v{item.version}</strong><p>{item.description}</p></div>
              <Button href={item.downloadUrl} target="_blank" rel="noreferrer">下载 zip</Button>
            </div>) : <p className="settings-help">Skill 尚未打包，请运行 scripts/build-test-skill.ps1。</p>}
            <div className="mcp-prompt">
              <label htmlFor="skill-mcp-flow">MCP 使用顺序</label>
              <Input.TextArea id="skill-mcp-flow" readOnly rows={3}
                value={'1) list_skills → get_skill("webtest-test-design")\n2) browser_open / browser_snapshot / get_flow_context 读取页面\n3) 按 Skill 覆盖规则设计用例（填写 coverage）\n4) validate_case → import_case'} />
            </div>
          </section>
          <section className="settings-panel"><h2>MCP Agent 通道</h2><p className="settings-help">使用当前工作空间的 MCP 令牌连接 Agent。Agent 可以用平台 Playwright 探索页面、读取测试规则、导入带覆盖标签的用例草稿。</p>
            <ol className="setup-steps"><li>生成当前空间令牌。在 Agent 客户端配置 Streamable HTTP 地址 <code>{mcpUrl}</code> 和 <code>Authorization: Bearer &lt;令牌&gt;</code>。</li><li>调用 list_skills 读取内置测试规则；用 browser_open/browser_act 探索页面，多页用 get_flow_context。</li><li>按返回的用例编号在列表找到 MCP 草稿，审核后填写运行数据并启动。</li></ol>
            <Space wrap><Button loading={busy === 'mcp'} onClick={rotateMcpToken}>生成或轮换令牌</Button><Popconfirm title="撤销当前工作空间令牌？" onConfirm={revokeMcpToken}><Button danger>撤销令牌</Button></Popconfirm></Space>
            {mcpToken && <div className="token-once"><strong>请立即复制，离开页面后无法再次查看</strong><Space.Compact className="setting-input-row"><Input.Password readOnly value={mcpToken} /><Button onClick={() => void navigator.clipboard.writeText(mcpToken).then(() => messageApi.success('已复制令牌'))}>复制</Button></Space.Compact></div>}
            <div className="mcp-prompt">
              <label htmlFor="mcp-agent-prompt">Agent 连接与导入指令</label>
              <Input.TextArea id="mcp-agent-prompt" readOnly value={caseMcpPrompt} rows={5} />
              <Button loading={busy === 'copy-mcp'} onClick={copyMcpPrompt}>复制 Agent 指令</Button>
            </div>
          </section>
        </div> : <Empty description="设置尚未加载，请确认后端服务已启动" />}
      </>}
      {view === 'api' && <><div className="page-heading"><div><h1>接口测试</h1><p>在项目允许的目标地址内发送 HTTP 请求，校验状态码、响应体、JSON 路径、响应头与耗时。</p></div><Space wrap><Button onClick={() => { setMcpPromptMode('api'); setMcpOpen(true); }}>MCP 生成接口用例</Button><Button onClick={() => void loadApiCases()}>刷新</Button><Button type="primary" onClick={() => openApiCase()}>新建接口用例</Button></Space></div>
        <Table className="data-table" rowKey="id" dataSource={apiCases} pagination={false} scroll={{ x: 900 }}
          locale={{ emptyText: '暂无接口用例。创建后可直接运行并查看断言报告。' }}
          columns={[
            { title: '名称', dataIndex: 'name', render: (value, item) => <div><strong>{value}</strong><div className="quiet-text">{item.description || '—'}</div></div> },
            { title: '方法', dataIndex: 'method', width: 90, render: value => <Tag color="blue">{value}</Tag> },
            { title: '路径', dataIndex: 'path', width: 300, render: value => <span className="mono">{value}</span> },
            { title: '断言', width: 80, render: (_, item) => item.assertions.length },
            { title: '状态', dataIndex: 'status', width: 90, render: value => value === 'ACTIVE' ? '启用' : '已归档' },
            { title: '操作', width: 220, render: (_, item) => <Space>
              <Button size="small" type="primary" disabled={item.status !== 'ACTIVE'} loading={busy === 'api-run'} onClick={() => runApiCase(item)}>运行</Button>
              <Button size="small" disabled={item.status !== 'ACTIVE'} onClick={() => openApiCase(item)}>编辑</Button>
              <Popconfirm title="归档此接口用例？" onConfirm={() => archiveApiCase(item)}><Button size="small" danger disabled={item.status !== 'ACTIVE'}>归档</Button></Popconfirm>
            </Space> },
          ]} />
      </>}
      {view === 'scenarios' && <><div className="page-heading"><div><h1>测试场景</h1><p>多个用例共享一个浏览器会话；可插入“重置会话”阶段模拟退出登录。</p></div><Space wrap><Button onClick={() => void loadScenarios()}>刷新</Button><Button type="primary" onClick={() => openScenario()}>新建场景</Button></Space></div>
        <Table className="data-table" rowKey="id" dataSource={scenarios} pagination={false} scroll={{ x: 900 }}
          locale={{ emptyText: '暂无场景。创建场景把多个已审核用例串成一条业务链路。' }}
          columns={[
            { title: '场景', dataIndex: 'name', render: (value, item) => <div><strong>{value}</strong><div className="quiet-text">{item.description || '—'}</div></div> },
            { title: '阶段', width: 420, render: (_, item) => item.stages.map(stage => stage.type === 'RESET' ? '重置会话' : `#${stage.caseId} ${stage.caseTitle ?? ''}`).join(' → ') },
            { title: '状态', dataIndex: 'status', width: 90, render: value => <Tag color={value === 'ACTIVE' ? 'green' : 'default'}>{value === 'ACTIVE' ? '启用' : '已归档'}</Tag> },
            { title: '操作', width: 220, render: (_, item) => <Space>
              <Button size="small" type="primary" disabled={item.status !== 'ACTIVE'} loading={busy === 'scenario-run'} onClick={() => runScenario(item)}>运行</Button>
              <Button size="small" disabled={item.status !== 'ACTIVE'} onClick={() => openScenario(item)}>编辑</Button>
              <Popconfirm title="归档此场景？" onConfirm={() => archiveScenario(item)}><Button size="small" danger disabled={item.status !== 'ACTIVE'}>归档</Button></Popconfirm>
            </Space> },
          ]} />
      </>}
      {view === 'members' && isAdmin && <>
        <div className="page-heading"><div><h1>成员管理</h1><p>{session.workspaces.find(item => item.id === String(session.user?.workspaceId))?.name} / {users.length} 位成员</p></div></div>
        <section className="member-create" aria-label="发放工作台账号">
          <Input aria-label="用户名" value={newUsername} onChange={event => setNewUsername(event.target.value)} placeholder="用户名" />
          <Input.Password aria-label="初始密码" value={newPassword} onChange={event => setNewPassword(event.target.value)} placeholder="初始密码，至少 10 位" autoComplete="new-password" />
          <Input aria-label="找回密码邮箱" value={newEmail} onChange={event => setNewEmail(event.target.value)} placeholder="邮箱（用于找回密码，可选）" autoComplete="email" />
          <Select aria-label="初始权限" value={newRole} onChange={setNewRole} options={[{ value: 'USER', label: '普通用户' }, { value: 'ADMIN', label: '管理员' }, { value: 'VIEWER', label: '只读成员' }]} />
          <Button type="primary" loading={busy === 'user'} disabled={!newUsername.trim() || newPassword.length < 10} onClick={createUser}>创建账号</Button>
        </section>
        <Table<UserInfo> className="data-table" rowKey="id" dataSource={users} pagination={{ pageSize: 15 }} scroll={{ x: 820 }} columns={[
          { title: '账号', render: (_, item) => <>{item.username}{item.id === String(session.user?.userId) && <small>（当前账号）</small>}</> },
          { title: '找回邮箱', dataIndex: 'email', render: value => value || <span className="quiet-text">未绑定</span> },
          { title: '状态', dataIndex: 'status', render: value => value === 'ACTIVE' ? '可用' : '停用' },
          { title: '空间权限', render: (_, item) => <Select aria-label={`${item.username} 的权限`} value={item.role} disabled={item.id === String(session.user?.userId) || busy === 'member-role'} onChange={role => changeMemberRole(item.id, role)} options={[{ value: 'USER', label: '普通用户' }, { value: 'ADMIN', label: '管理员' }, { value: 'VIEWER', label: '只读成员' }]} /> },
          { title: '操作', render: (_, item) => <Space>
            <Button disabled={item.id === String(session.user?.userId)} onClick={() => { setResetValue(''); setResetMember(item); }}>重置密码</Button>
            <Button disabled={busy === 'member-email'} onClick={() => { setEmailValue(item.email ?? ''); setEmailMember(item); }}>找回邮箱</Button>
          </Space> },
        ]} />
      </>}
      {view === 'audit' && <AuditLog isAdmin={isAdmin} />}
    </div></main></div>
    <Modal title={`重置 ${resetMember?.username ?? ''} 的密码`} open={!!resetMember} onCancel={() => { setResetMember(null); setResetValue(''); }} onOk={resetMemberPassword} okText="重置密码" confirmLoading={busy === 'member-password'} okButtonProps={{ disabled: resetValue.length < 10 }}>
      <p>重置后，此账号需用新密码登录，旧 MCP 令牌会失效。</p>
      <Input.Password aria-label="新密码" value={resetValue} onChange={event => setResetValue(event.target.value)} placeholder="新密码，至少 10 位" autoComplete="new-password" />
    </Modal>
    <Modal title={`${emailMember?.username ?? ''} 的找回邮箱`} open={!!emailMember}
      onCancel={() => { setEmailMember(null); setEmailValue(''); }} onOk={saveMemberEmail}
      okText="保存邮箱" confirmLoading={busy === 'member-email'}>
      <p>绑定邮箱后，成员可在登录页通过“忘记密码”接收验证码并自行重置密码。留空则清除绑定。</p>
      <Input aria-label="成员邮箱" value={emailValue} onChange={event => setEmailValue(event.target.value)}
        placeholder="name@example.com" autoComplete="email" />
    </Modal>
    <CaseAssistant key={`${projectId}:${assistantSnapshot?.pagePath ?? ''}:${assistantSnapshot?.scannedAt ?? ''}`}
      open={generateOpen} projectId={projectId} snapshot={assistantSnapshot} pages={snapshots} configured={aiReady}
      onClose={() => setGenerateOpen(false)}
      onScan={() => { setGenerateOpen(false); setView('page'); }}
      onSettings={() => { setGenerateOpen(false); setView('settings'); }}
      onSaved={refreshCases}
      onReview={item => { setGenerateOpen(false); void openEditor(item); }} />
    <Modal title="运行设置" open={!!runSetup} zIndex={1200}
      onCancel={() => { if (busy !== 'run') { setRunSetup(null); setRunInputs({}); } }}
      onOk={() => runSetup && act('run', () => runSetup.item.dataSets?.length
        ? submitBatchRun(runSetup.item, runSetup.approve, visibleBrowser)
        : submitRun(runSetup.item, runSetup.approve,
          Object.fromEntries(Object.entries(runInputs).filter(([, value]) => value.length > 0)), visibleBrowser))}
      okText={runSetup?.item.dataSets?.length
        ? (runSetup.approve ? `审核并启动 ${runSetup.item.dataSets.length} 组` : `启动 ${runSetup.item.dataSets.length} 组`)
        : (runSetup?.approve ? '审核并启动' : '启动测试')}
      cancelText="取消"
      confirmLoading={busy === 'run'} cancelButtonProps={{ disabled: busy === 'run' }} okButtonProps={{ disabled: runSetup?.item.dataSets?.length ? false : runSetup?.fields.some(field =>
        field.name.startsWith('RUN_INPUT_') && !runInputs[field.name]?.trim()) }}>
      <Form layout="vertical">
        <Form.Item label="浏览器模式">
          <Radio.Group value={visibleBrowser} onChange={event => setVisibleBrowser(event.target.value)}
            options={[{ label: '后台运行', value: false }, { label: '可见运行', value: true }]} />
          <p className="assistant-context">{visibleBrowser ? 'Chromium 将在运行 WebTest 后端的电脑上弹出。' : '浏览器在后台执行，工作台仍会显示进度。'}</p>
        </Form.Item>
        {visibleBrowser && <div className="setting-row run-keep-open"><div><strong>失败时保留浏览器现场</strong>
          <p>失败后浏览器窗口停留在出错页面，可点击“关闭浏览器”或等待自动关闭。</p></div>
          <Switch checked={keepBrowserOpen} onChange={setKeepBrowserOpen} /></div>}
        {!!runSetup?.fields.length && !runSetup?.item.dataSets?.length && <p className="assistant-context">已自动填入用例测试数据（模板在运行时解析），可覆盖；空值需要手动填写。</p>}
        {!!runSetup?.item.dataSets?.length && <Alert type="info" showIcon style={{ marginBottom: 12 }}
          message={`该用例配置了 ${runSetup.item.dataSets.length} 组数据，将按数据行逐组执行（每组独立浏览器任务）。`}
          description={runSetup.item.dataSets.map((set, index) => `${index + 1}. ${set.name || '数据行 ' + (index + 1)}：${Object.entries(set.values).map(([ref, value]) => `${ref}=${value}`).join('，') || '使用默认测试数据'}`).join('\n')} />}
        {!runSetup?.item.dataSets?.length && runSetup?.fields.map(field => <Form.Item key={field.name} label={field.label}
          required={field.name.startsWith('RUN_INPUT_')}
          extra={field.description || undefined}>
          {field.sensitive
            ? <Input.Password aria-label={field.label} autoComplete="off" maxLength={500}
                placeholder={field.generated ? '已填入用例测试数据，可修改' : '输入本次测试数据'}
                value={runInputs[field.name] ?? ''} onChange={event =>
                  setRunInputs(current => ({ ...current, [field.name]: event.target.value }))} />
            : <Input aria-label={field.label} autoComplete="off" maxLength={500}
                placeholder={field.generated ? '已填入用例测试数据，可修改' : '输入本次测试数据'}
                value={runInputs[field.name] ?? ''} onChange={event =>
                  setRunInputs(current => ({ ...current, [field.name]: event.target.value }))} />}
        </Form.Item>)}
      </Form>
    </Modal>
    <Modal title="测试设计（规则生成）" open={designOpen}
      onCancel={() => { if (busy !== 'design-import') { setDesignOpen(false); setDesignCases([]); } }}
      footer={null} width={920} destroyOnHidden>
      <p className="assistant-context">基于当前页面快照与字段约束生成草稿：边界值、等价类、两两组合。导入后为“待审核”，不会自动执行。</p>
      <Checkbox.Group value={designTechniques}
        onChange={values => { setDesignTechniques(values.map(String)); setDesignCases([]); }}
        options={[
          { value: 'BOUNDARY', label: '边界值' },
          { value: 'EQUIVALENCE', label: '等价类' },
          { value: 'PAIRWISE', label: '两两组合' },
        ]} />
      <Space style={{ margin: '16px 0' }}>
        <Button loading={busy === 'design'} onClick={previewDesign}>生成预览</Button>
        <Button type="primary" disabled={!designCases.length} loading={busy === 'design-import'}
          onClick={importDesign}>导入 {designCases.length ? `${designCases.length} ` : ''}条草稿</Button>
      </Space>
      {designCases.length
        ? <div className="design-list">{designCases.map((item, index) => <div className="design-item" key={index}>
            <strong>{item.title}</strong>
            <div>
              <Tag>{item.coverage.caseType}</Tag>
              <Tag>{item.coverage.technique}</Tag>
              <small className="quiet-text">{item.testData.map(data => `${data.ref}=${data.value}`).join(' · ')}</small>
            </div>
          </div>)}</div>
        : <Empty description="选择测试方法后点击“生成预览”" />}
    </Modal>
    <Modal title={editingApiCase ? `接口用例 #${editingApiCase.id}` : '新建接口用例'} open={apiCaseOpen}
      onCancel={() => setApiCaseOpen(false)} onOk={saveApiCase} okText="保存" cancelText="取消"
      confirmLoading={busy === 'api-save'} width={980} destroyOnHidden>
      <Form layout="vertical">
        <div className="form-grid">
          <Form.Item label="名称" required><Input value={apiName} maxLength={150} onChange={event => setApiName(event.target.value)} /></Form.Item>
          <Form.Item label="方法"><Select value={apiMethod} onChange={setApiMethod} options={['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS'].map(value => ({ value, label: value }))} /></Form.Item>
        </div>
        <Form.Item label="路径" required><Input value={apiPath} onChange={event => setApiPath(event.target.value)} placeholder="/login 或 /api/orders/{{API_VAR_ID}}" /></Form.Item>
        <Form.Item label="说明"><Input value={apiDescription} maxLength={500} onChange={event => setApiDescription(event.target.value)} /></Form.Item>
        <div className="form-grid">
          <Form.Item label="请求头 JSON"><Input.TextArea rows={5} value={apiHeaders} onChange={event => setApiHeaders(event.target.value)} /></Form.Item>
          <Form.Item label="查询参数 JSON"><Input.TextArea rows={5} value={apiQuery} onChange={event => setApiQuery(event.target.value)} /></Form.Item>
        </div>
        <Form.Item label="请求体"><Input.TextArea rows={4} value={apiBody} onChange={event => setApiBody(event.target.value)} placeholder='{"email":"{{API_VAR_EMAIL}}"}' /></Form.Item>
        <Form.Item label="清理请求 JSON（可选，主请求后执行）"><Input.TextArea rows={4} value={apiCleanup} onChange={event => setApiCleanup(event.target.value)}
          placeholder='{"method":"DELETE","path":"/api/orders/{{API_VAR_ID}}","headers":{},"query":{},"body":null}' /></Form.Item>
        <div className="form-grid">
          <Form.Item label="断言 JSON"><Input.TextArea rows={6} value={apiAssertions} onChange={event => setApiAssertions(event.target.value)}
            placeholder='[{"type":"STATUS_EQUALS","expected":"200"},{"type":"BODY_CONTAINS","expected":"Sign in"}]' /></Form.Item>
          <Form.Item label="变量 JSON"><Input.TextArea rows={6} value={apiVariables} onChange={event => setApiVariables(event.target.value)}
            placeholder='[{"ref":"API_VAR_EMAIL","value":"{{randomEmail}}","sensitive":false}]' /></Form.Item>
        </div>
      </Form>
      <p className="assistant-context">断言类型：STATUS_EQUALS / STATUS_2XX / BODY_CONTAINS / JSON_PATH_EQUALS / JSON_PATH_EXISTS / HEADER_EQUALS / RESPONSE_TIME_LT。未配置断言时默认校验 2xx。</p>
    </Modal>
    <Modal title="接口执行报告" open={!!apiRunId} onCancel={() => { setApiRunId(null); setApiRun(null); }} width={920}
      footer={<Button onClick={() => { setApiRunId(null); setApiRun(null); }}>关闭</Button>}>
      {!apiRun ? <p className="assistant-context">正在执行…</p> : <>
        <Space wrap style={{ marginBottom: 12 }}><Status value={apiRun.status} /><span>HTTP {apiRun.httpStatus ?? '—'}</span>
          <span>{apiRun.durationMs ?? '—'} ms</span><span>断言 {apiRun.passedCount}/{apiRun.assertionResults.length}</span>
          {apiRun.cleanupResult && <span>清理 {apiRun.cleanupResult.error ? `失败：${apiRun.cleanupResult.error}` : `HTTP ${apiRun.cleanupResult.httpStatus}`}</span>}
          {apiRun.error && <span className="danger-text">{apiRun.error}</span>}</Space>
        <Table size="small" rowKey="index" pagination={false} dataSource={apiRun.assertionResults}
          columns={[{ title: '断言', dataIndex: 'type', width: 150 }, { title: '路径/期望', render: (_, item) => item.path || item.expected || '—' },
            { title: '实际', dataIndex: 'actual', ellipsis: true }, { title: '结果', dataIndex: 'passed', width: 80, render: value => value ? 'PASSED' : 'FAILED' },
            { title: '说明', dataIndex: 'message', ellipsis: true }]} />
        <h3 style={{ marginTop: 16 }}>响应体</h3>
        <pre className="api-response-preview">{apiRun.responseBody || '(空)'}</pre>
      </>}
    </Modal>
    <Modal title={`${batch?.scope === 'SMOKE' ? '冒烟' : '回归'}批量执行`} open={batchOpen}
      onCancel={() => setBatchOpen(false)} footer={<Button onClick={() => setBatchOpen(false)}>关闭</Button>} width={920}>
      {!batch ? <p className="assistant-context">正在加载…</p> : <>
        <Space wrap style={{ marginBottom: 12 }}><strong>{batch.group}</strong>
          <Tag color="blue">共 {batch.total}</Tag><Tag color="green">通过 {batch.passed}</Tag>
          <Tag color="red">失败 {batch.failed}</Tag><Tag color="gold">进行中 {batch.running}</Tag></Space>
        <Table size="small" rowKey="id" pagination={false} dataSource={batch.runs}
          columns={[{ title: '运行', dataIndex: 'id', width: 80 }, { title: '用例', dataIndex: 'caseId', width: 80 },
            { title: '状态', dataIndex: 'status', width: 100, render: value => <Status value={value} /> },
            { title: '通过/失败', render: (_, item) => `${item.passedCount} / ${item.failedCount}` },
            { title: '数据行', dataIndex: 'dataSetName', width: 120 }]} />
      </>}
    </Modal>
    <Modal title={editingScenario ? `编辑场景 #${editingScenario.id}` : '新建测试场景'} open={scenarioOpen}
      onCancel={() => setScenarioOpen(false)} onOk={saveScenario} okText="保存" cancelText="取消"
      confirmLoading={busy === 'scenario-save'} width={920} destroyOnHidden>
      <Form layout="vertical">
        <Form.Item label="场景名称" required><Input value={scenarioName} maxLength={150}
          onChange={event => setScenarioName(event.target.value)} placeholder="例如：注册 → 退出 → 登录" /></Form.Item>
        <Form.Item label="说明"><Input.TextArea value={scenarioDescription} maxLength={500} rows={2}
          onChange={event => setScenarioDescription(event.target.value)} placeholder="这条链路验证什么" /></Form.Item>
      </Form>
      <div className="editor-steps-heading"><h3>阶段</h3><Button size="small" onClick={() => setScenarioStages([...scenarioStages, { type: 'CASE', caseId: null, failurePolicy: 'STOP' }])}>添加阶段</Button></div>
      {scenarioStages.map((stage, index) => <div className="scenario-stage-row" key={index}>
        <span className="mono">#{index + 1}</span>
        <Select value={stage.type} style={{ width: 110 }} options={[{ value: 'CASE', label: '执行用例' }, { value: 'RESET', label: '重置会话' }]}
          onChange={value => updateScenarioStage(index, { type: value, caseId: value === 'RESET' ? null : stage.caseId })} />
        {stage.type === 'CASE'
          ? <Select showSearch optionFilterProp="label" value={stage.caseId ?? undefined} style={{ flex: 1, minWidth: 260 }}
              placeholder="选择已审核用例" options={scenarioCases.filter(item => item.status === 'READY').map(item => ({ value: item.id, label: `#${item.id} ${item.title}` }))}
              onChange={value => updateScenarioStage(index, { caseId: value })} />
          : <span className="quiet-text" style={{ flex: 1, minWidth: 260 }}>清空 Cookie 与 localStorage/sessionStorage，模拟退出登录</span>}
        <Select value={stage.failurePolicy} style={{ width: 120 }} options={[{ value: 'STOP', label: '失败停止' }, { value: 'CONTINUE', label: '失败继续' }]}
          onChange={value => updateScenarioStage(index, { failurePolicy: value })} />
        <Button danger size="small" disabled={scenarioStages.length <= 1} onClick={() => setScenarioStages(scenarioStages.filter((_, at) => at !== index))}>删除</Button>
      </div>)}
    </Modal>
    <Modal title="场景执行" open={!!scenarioRunId} onCancel={() => { setScenarioRunId(null); setScenarioProgress(null); }} width={920}
      footer={<Space><Button onClick={() => { setScenarioRunId(null); setScenarioProgress(null); }}>关闭</Button>
        <Button danger disabled={!scenarioProgress || !!scenarioProgress.run.finishedAt} loading={busy === 'scenario-stop'} onClick={stopScenario}>停止</Button></Space>}>
      {!scenarioProgress ? <p className="assistant-context">正在加载场景进度…</p> : <>
        <Space wrap style={{ marginBottom: 12 }}><Status value={scenarioProgress.run.status} />
          <span>通过 {scenarioProgress.run.passedStages} / 失败 {scenarioProgress.run.failedStages}</span>
          {scenarioProgress.run.error && <span className="danger-text">{scenarioProgress.run.error}</span>}</Space>
        <div className="scenario-stage-list">{scenarioProgress.stages.map(stage => <div className="scenario-stage-card" key={stage.stageIndex}>
          <div className="scenario-stage-card-head"><strong>#{stage.stageIndex} {stage.type === 'RESET' ? '重置会话' : stage.caseTitle || `用例 #${stage.caseId}`}</strong>
            <Status value={stage.status} /></div>
          {stage.message && <p className="quiet-text">{stage.message}</p>}
          {!!stage.steps.length && <Table size="small" rowKey="stepIndex" pagination={false} dataSource={stage.steps}
            columns={[{ title: '步', dataIndex: 'stepIndex', width: 45 }, { title: '动作', dataIndex: 'action', width: 100 },
              { title: '结果', dataIndex: 'status', width: 90, render: value => <Status value={value} /> },
              { title: '耗时', dataIndex: 'durationMs', width: 80, render: value => `${value}ms` },
              { title: '信息', dataIndex: 'message', ellipsis: true }]} />}
        </div>)}</div>
      </>}
    </Modal>
    <Modal title="MCP 通道" open={mcpOpen} onCancel={() => setMcpOpen(false)} footer={null} width={780}>
      <Alert type="info" showIcon style={{ marginBottom: 12 }} message={`当前工作空间：${currentWorkspaceName}`}
        description="MCP 令牌只属于生成令牌时所在的工作空间。切换工作空间后，请在这里重新生成令牌；Agent 必须先调用 list_projects 核对 workspaceName，再按名称/地址解析项目，不能沿用旧项目编号。" />
      <div className="mcp-entry">
        <label>MCP 地址</label>
        <Space.Compact style={{ width: '100%' }}><Input readOnly value={mcpUrl} /><Button onClick={() => void navigator.clipboard.writeText(mcpUrl).then(() => messageApi.success('地址已复制'))}>复制</Button></Space.Compact>
        <label>目标项目</label>
        <div>{project ? <><strong>{project.name}</strong><span className="mono"> · {project.baseUrl}</span></> : <span className="quiet-text">请先在顶部选择一个项目</span>}</div>
        <label>起始页面</label>
        <div className="mono">{assistantSnapshot?.pagePath || pagePath || '—'}</div>
      </div>
      <Space wrap style={{ margin: '12px 0' }}>
        <Button loading={busy === 'mcp'} onClick={rotateMcpToken}>生成或轮换当前空间令牌</Button>
        <Popconfirm title="撤销当前工作空间令牌？" onConfirm={revokeMcpToken}><Button danger>撤销令牌</Button></Popconfirm>
      </Space>
      {mcpToken && <div className="token-once"><strong>请立即复制，离开页面后无法再次查看</strong><Space.Compact className="setting-input-row"><Input.Password readOnly value={mcpToken} /><Button onClick={() => void navigator.clipboard.writeText(mcpToken).then(() => messageApi.success('已复制令牌'))}>复制</Button></Space.Compact></div>}
      <div className="mcp-prompt">
        <label htmlFor="mcp-entry-prompt">Agent 连接与导入指令</label>
        <Input.TextArea id="mcp-entry-prompt" readOnly value={mcpPrompt} rows={9} />
        <Button loading={busy === 'copy-mcp'} onClick={copyMcpPrompt}>复制 Agent 指令</Button>
      </div>
    </Modal>
    <Modal title="新建工作空间" open={workspaceOpen} onCancel={() => { setWorkspaceOpen(false); setWorkspaceName(''); }}
      onOk={createWorkspace} okText="创建工作空间" cancelText="取消" confirmLoading={busy === 'workspace'}
      okButtonProps={{ disabled: !workspaceName.trim() }}>
      <Input aria-label="工作空间名称" value={workspaceName} onChange={event => setWorkspaceName(event.target.value)} maxLength={100} placeholder="工作空间名称" />
    </Modal>
    <Modal title={editingProject ? '管理测试项目' : '新建测试项目'} open={projectOpen} onCancel={() => setProjectOpen(false)} onOk={saveProject} okText={editingProject ? '保存修改' : '创建项目'} confirmLoading={busy === 'project'}
      footer={(_, { OkBtn, CancelBtn }) => <div className="project-modal-footer">{editingProject?.status === 'ACTIVE' && <Popconfirm title="归档此项目？" description="历史用例与报告会保留。" onConfirm={() => archiveProject(editingProject)}><Button danger>归档项目</Button></Popconfirm>}<Space><CancelBtn /><OkBtn /></Space></div>}>
      <Form layout="vertical"><Form.Item label="项目名称" required><Input value={newProjectName} onChange={event => setNewProjectName(event.target.value)} maxLength={100} placeholder="例如：PrestaShop 本地商城" /></Form.Item>
        <Form.Item label="目标站点根地址" required><Input value={newProjectUrl} onChange={event => setNewProjectUrl(event.target.value)} placeholder="http://127.0.0.1:18088" /></Form.Item>
        <Form.Item label="说明"><Input.TextArea value={newProjectDescription} onChange={event => setNewProjectDescription(event.target.value)} rows={2} /></Form.Item></Form>
    </Modal>
    <Modal title={selectedCase ? `用例 #${selectedCase.id}` : '编写测试用例'} open={editorOpen} onCancel={() => setEditorOpen(false)} footer={null} width={980} className="case-modal">
      {!editorSnapshot ? <Empty description="请先扫描页面" /> : <div className="case-editor">
        <div className="editor-context"><span className="mono">{editorSnapshot.flowPages?.length ? editorSnapshot.flowPages.join(' → ') : editorSnapshot.pagePath}</span>{selectedCase && <Status value={selectedCase.status} />}<span>起始快照扫描于 {when(editorSnapshot.scannedAt)}</span></div>
        <Form layout="vertical"><Form.Item label="用例标题" required><Input value={draftTitle} onChange={event => setDraftTitle(event.target.value)} maxLength={150} placeholder="例如：登录失败时显示错误提示" /></Form.Item>
          <Form.Item label="测试需求" required><Input.TextArea value={requirement} onChange={event => setRequirement(event.target.value)} rows={2} maxLength={2000} placeholder="描述要验证的用户行为" /></Form.Item></Form>
        <div className="editor-steps-heading"><h3>测试数据</h3><Space>
          <Button size="small" onClick={() => {
            const refs = new Set<string>();
            for (const row of draftSteps) {
              const step = toStep(row);
              for (const field of [step.params, step.expected]) {
                if (typeof field.secretRef === 'string') refs.add(field.secretRef);
              }
            }
            const existing = new Set(draftTestData.map(item => item.ref));
            const additions = Array.from(refs).filter(ref => !existing.has(ref)).map(ref => ({
              ref, label: ref.replace(/^(RUN_INPUT_|TEST_SECRET_)/, '').replace(/_/g, ' '),
              value: '', sensitive: /PASSWORD|SECRET|TOKEN/i.test(ref), description: '',
            }));
            if (additions.length) setDraftTestData([...draftTestData, ...additions]);
          }}>从步骤同步变量</Button>
          <Button size="small" onClick={() => setDraftTestData([...draftTestData, {
            ref: '', label: '', value: '', sensitive: false, description: '',
          }])}>添加一行</Button>
        </Space></div>
        {!draftTestData.length && <p className="assistant-context">可留空；AI/MCP 生成或点击“从步骤同步变量”后，运行时会自动填入。</p>}
        <p className="assistant-context">支持模板：{ '{{randomEmail}}、{{randomString:12}}、{{randomInt:1:99}}、{{uuid}}、{{timestamp}}、{{lastRun:用例ID:RUN_INPUT_X}}' }（运行时解析）。</p>
        {draftTestData.map((row, index) => <div className="test-data-row" key={index}>
          <Input aria-label="测试数据引用" value={row.ref ?? ''} onChange={event => setDraftTestData(draftTestData.map((item, at) =>
            at === index ? { ...item, ref: event.target.value } : item))} placeholder="RUN_INPUT_EMAIL" />
          <Input aria-label="测试数据名称" value={row.label ?? ''} onChange={event => setDraftTestData(draftTestData.map((item, at) =>
            at === index ? { ...item, label: event.target.value } : item))} placeholder="名称" />
          {row.sensitive
            ? <Input.Password aria-label="测试数据值" value={row.value ?? ''} onChange={event => setDraftTestData(draftTestData.map((item, at) =>
                at === index ? { ...item, value: event.target.value } : item))} placeholder="值或模板，如 {{randomEmail}}" />
            : <Input aria-label="测试数据值" value={row.value ?? ''} onChange={event => setDraftTestData(draftTestData.map((item, at) =>
                at === index ? { ...item, value: event.target.value } : item))} placeholder="值或模板，如 {{randomEmail}}" />}
          <label className="test-data-sensitive"><Switch size="small" checked={!!row.sensitive}
            onChange={checked => setDraftTestData(draftTestData.map((item, at) =>
              at === index ? { ...item, sensitive: checked } : item))} /> 敏感</label>
          <Input aria-label="测试数据说明" value={row.description ?? ''} onChange={event => setDraftTestData(draftTestData.map((item, at) =>
            at === index ? { ...item, description: event.target.value } : item))} placeholder="生成依据，如：边界 maxLength+1" />
          <Button danger size="small" onClick={() => setDraftTestData(draftTestData.filter((_, at) => at !== index))}>删除</Button>
        </div>)}
        <div className="editor-steps-heading"><h3>数据驱动（可选）</h3><Space>
          <Button size="small" disabled={!dataRefs.length} onClick={() => setDraftDataSets([...draftDataSets, {
            name: `数据行 ${draftDataSets.length + 1}`,
            values: Object.fromEntries(dataRefs.map(ref => [ref, ''])),
          }])}>添加数据行</Button>
        </Space></div>
        <p className="assistant-context">每行会在运行时独立执行一次；空值回退到测试数据的默认值/模板。数据行不配置时按单次执行。</p>
        {draftDataSets.map((set, index) => <div className="data-set-row" key={index}>
          <Input aria-label="数据行名称" value={set.name ?? ''} placeholder="数据行名称"
            onChange={event => setDraftDataSets(draftDataSets.map((item, at) =>
              at === index ? { ...item, name: event.target.value } : item))} />
          {dataRefs.map(ref => <Input key={ref} aria-label={`${ref} 的值`} placeholder={ref}
            value={set.values?.[ref] ?? ''} onChange={event => setDraftDataSets(draftDataSets.map((item, at) =>
              at === index ? { ...item, values: { ...item.values, [ref]: event.target.value } } : item))} />)}
          <Button danger size="small" onClick={() => setDraftDataSets(draftDataSets.filter((_, at) => at !== index))}>删除</Button>
        </div>)}
        <StepEditor rows={draftSteps} snapshot={editorSnapshot} onChange={setDraftSteps} />
        <div className="editor-actions"><span>步骤会在服务端再次校验；密码仅接受环境变量引用。</span><Space>
          <Button onClick={() => setEditorOpen(false)}>关闭</Button>
          {selectedCase?.status === 'DRAFT' && <Button onClick={() => approve(selectedCase)} loading={busy === 'approve'}>审核用例</Button>}
          {selectedCase?.status === 'DRAFT' && selectedCase.source !== 'MANUAL' && <Button
            disabled={hasUnsavedCaseChanges || busy === 'approve'} onClick={() => startRun(selectedCase, true)}
            loading={busy === 'run'}>审核并运行</Button>}
          {selectedCase?.status === 'READY' && <Button onClick={() => startRun(selectedCase)} loading={busy === 'run'}>执行用例</Button>}
          {selectedCase && selectedCase.status !== 'ARCHIVED' && <Popconfirm title="删除此用例？" description="将从列表移除；历史执行记录仍会保留。" onConfirm={() => deleteCase(selectedCase)}><Button danger loading={busy === 'caseDelete'}>删除</Button></Popconfirm>}
          {selectedCase?.status !== 'ARCHIVED' && <Button type="primary" onClick={saveCase} loading={busy === 'save'}>保存草稿</Button>}
        </Space></div>
      </div>}
    </Modal>
  </ConfigProvider>;
}
