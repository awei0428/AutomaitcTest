import { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, ConfigProvider, Empty, Form, Input, Modal, Pagination, Popconfirm, Radio, Select, Space, Switch, Table, Tag, Tour, message, theme as antdTheme } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { api, post, put, type AllowedTarget, type ApiError, type AuthStatus, type CaseSummary, type DomElement, type Page, type Project, type Report, type Run, type Settings, type Snapshot, type SnapshotSummary, type TestCase, type UserInfo } from './api';
import { actionLabels, freshStep, fromStep, StepEditor, toStep, type StepDraft } from './StepEditor';
import CaseAssistant from './CaseAssistant';
import RunMonitor from './RunMonitor';

type View = 'projects' | 'page' | 'cases' | 'runs' | 'members' | 'settings';
const pages = ['/login', '/checkboxes', '/dropdown', '/add_remove_elements/', '/dynamic_controls', '/tables'];
const mcpUrl = `http://127.0.0.1:${import.meta.env.VITE_WEBTEST_BACKEND_PORT || '9000'}/mcp`;
const stateText: Record<string, string> = { ACTIVE: '使用中', ARCHIVED: '已归档', DRAFT: '待审核', READY: '可执行', QUEUED: '排队中', RUNNING: '执行中', PASSED: '通过', FAILED: '失败', CANCELLED: '已停止' };
const stateColor: Record<string, string> = { ACTIVE: 'blue', ARCHIVED: 'default', DRAFT: 'gold', READY: 'cyan', QUEUED: 'default', RUNNING: 'processing', PASSED: 'success', FAILED: 'error' };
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
  const [runs, setRuns] = useState<Run[]>([]);
  const [runPage, setRunPage] = useState(1);
  const [runTotal, setRunTotal] = useState(0);
  const [selectedCase, setSelectedCase] = useState<TestCase | null>(null);
  const [runSetup, setRunSetup] = useState<{ item: TestCase; approve: boolean; fields: { name: string; label: string }[] } | null>(null);
  const [runInputs, setRunInputs] = useState<Record<string, string>>({});
  const [visibleBrowser, setVisibleBrowser] = useState(false);
  const [monitoredRun, setMonitoredRun] = useState<Run | null>(null);
  const [selectedReport, setSelectedReport] = useState<Report | null>(null);
  const [editedAnalysis, setEditedAnalysis] = useState('');
  const [editedReportTitle, setEditedReportTitle] = useState('Web 自动化测试报告');
  const [settings, setSettings] = useState<Settings | null>(null);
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
  const [newProjectName, setNewProjectName] = useState('');
  const [newProjectUrl, setNewProjectUrl] = useState('http://localhost:5000');
  const [newProjectDescription, setNewProjectDescription] = useState('');
  const [allowedTargets, setAllowedTargets] = useState<AllowedTarget[]>([]);
  const [targetInput, setTargetInput] = useState('');
  const [users, setUsers] = useState<UserInfo[]>([]);
  const [newUsername, setNewUsername] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [newRole, setNewRole] = useState<'USER' | 'ADMIN'>('USER');
  const [resetMember, setResetMember] = useState<UserInfo | null>(null);
  const [resetValue, setResetValue] = useState('');
  const [workspaceName, setWorkspaceName] = useState('');
  const [workspaceOpen, setWorkspaceOpen] = useState(false);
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
    const data = await api<Page<Project>>(`/projects?page=${page}&size=15`);
    setProjects(data.items);
    setProjectPage(data.page); setProjectTotal(data.total);
    setProjectId(current => current || data.items.find(item => item.status === 'ACTIVE')?.id || data.items[0]?.id || '');
  }, []);
  const loadCases = useCallback(async (id: string, page = 1) => {
    const data = await api<Page<CaseSummary>>(`/projects/${id}/cases?page=${page}&size=15`);
    setCases(data.items); setCasePage(data.page); setCaseTotal(data.total);
  }, []);
  const loadRuns = useCallback(async (id: string, page = 1) => {
    const data = await api<Page<Run>>(`/projects/${id}/runs?page=${page}&size=15`);
    setRuns(data.items); setRunPage(data.page); setRunTotal(data.total);
  }, []);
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
    if (!projectId || !pagePath) { setSnapshot(null); return; }
    const controller = new AbortController();
    api<Snapshot>(`/projects/${projectId}/dom-snapshot?pagePath=${encodeURIComponent(pagePath)}`, { signal: controller.signal })
      .then(data => { if (!controller.signal.aborted) setSnapshot(data); })
      .catch(() => { if (!controller.signal.aborted) setSnapshot(null); });
    return () => controller.abort();
  }, [projectId, pagePath]);
  useEffect(() => {
    api<AllowedTarget[]>('/target-allowlist').then(setAllowedTargets).catch(() => undefined);
    if (session.user?.role === 'ADMIN') api<UserInfo[]>('/auth/users').then(setUsers).catch(() => undefined);
  }, [session.user?.role, view]);
  useEffect(() => {
    if (!projectId || !runs.some(run => run.status === 'QUEUED' || run.status === 'RUNNING')) return;
    const timer = window.setInterval(() => {
      loadRuns(projectId, runPage).catch(() => undefined);
    }, 2500);
    return () => window.clearInterval(timer);
  }, [projectId, runs, runPage, loadRuns]);

  const act = async (name: string, task: () => Promise<void>) => {
    setBusy(name); setNotice('');
    try { await task(); } catch (error) {
      if (name === 'member-password' || name === 'run') messageApi.error(errorText(error));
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
    setNewProjectDescription(item?.description ?? ''); setNewProjectUrl(item?.baseUrl ?? 'http://localhost:5000');
    setProjectOpen(true);
  };
  const archiveProject = (item: Project) => act('archiveProject', async () => {
    await api<Project>(`/projects/${item.id}`, { method: 'DELETE' });
    await loadProjects(); await loadProjectData(item.id); messageApi.success('项目已归档'); setProjectOpen(false);
  });
  const openEditor = (item?: CaseSummary) => {
    if (!item) { setSelectedCase(null); setDraftTitle(''); setRequirement(''); setDraftSteps([freshStep()]); setEditorOpen(true); return; }
    void act('case', async () => {
      const detail = await api<TestCase>(`/cases/${item.id}`);
      setSelectedCase(detail); setDraftTitle(detail.title); setRequirement(detail.requirementText);
      setDraftSteps(detail.steps.map(fromStep)); setEditorOpen(true);
    });
  };
  const refreshCases = async () => loadCases(projectId, 1);
  const saveCase = () => act('save', async () => {
    const body = { title: draftTitle, requirementText: requirement, steps: draftSteps.map(toStep) };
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
    const run = await post<Run>(`/cases/${item.id}/runs`, { version, inputs, visibleBrowser: visible });
    setRunInputs({}); setRunSetup(null);
    setMonitoredRun(run);
    setSelectedReport(null); setEditorOpen(false); setView('runs'); messageApi.success(`任务 #${run.id} 已提交`);
    await loadRuns(projectId, 1);
  };
  const startRun = (item: CaseSummary | TestCase, approveDraft = false) => act('run', async () => {
    const detail = 'steps' in item ? item : await api<TestCase>(`/cases/${item.id}`);
    const references = new Map<string, string>();
    for (const step of detail.steps) {
      const element = detail.elementMap.elements.find(candidate => candidate.elementId === step.targetElementId);
      const name = element?.label || element?.ariaLabel || element?.placeholder || element?.name;
      for (const reference of [step.params.secretRef, step.expected.secretRef]) {
        if (typeof reference === 'string' && !references.has(reference)) {
          references.set(reference, name || reference.replace(/^(RUN_INPUT_|TEST_SECRET_)/, '').replace(/_/g, ' '));
        }
      }
    }
    setRunInputs({});
    setRunSetup({ item: detail, approve: approveDraft,
      fields: Array.from(references, ([name, label]) => ({ name, label })) });
  });
  const archiveCase = (item: TestCase) => act('archiveCase', async () => {
    const archived = await api<TestCase>(`/cases/${item.id}`, { method: 'DELETE' });
    setSelectedCase(archived); await refreshCases(); messageApi.success('用例已归档');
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
    await post('/auth/users', { username: newUsername.trim(), password: newPassword, role: newRole });
    setUsers(await api<UserInfo[]>('/auth/users')); setNewUsername(''); setNewPassword('');
    messageApi.success('成员已添加');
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
  const mcpPrompt = [
    '请连接本机 WebTest MCP 并为已授权的页面设计功能测试。',
    `使用 Streamable HTTP，地址 ${mcpUrl}。Bearer 令牌由我在客户端的安全配置中填入。`,
    '如果客户端还没有配置此 MCP，先指导我添加连接。请勿索取或输出令牌。',
    `项目编号：${projectId || '<填写项目编号>'}。页面：${assistantSnapshot?.pagePath || '<填写页面路径>'}。`,
    '先调用 list_dom_snapshots 确认页面，再用 get_dom_snapshot 读取元素。若没有快照，请让我先在 WebTest 扫描该页。',
    '根据快照追问缺少的场景和预期结果。对账号、密码和可变表单数据使用 RUN_INPUT_ 开头的 secretRef，测试人员在工作台运行前填写实际值。',
    '对每条用例调用 import_case，通过 testCase 提交 title、requirementText、pagePath、steps。只使用快照里的元素 ID 和工具规定的动作。',
    '返回导入后的用例编号、标题与仍需补充的前置条件。我会在 WebTest 刷新列表，查看步骤并审核运行。',
  ].join('\n');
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

  const elementColumns: ColumnsType<DomElement> = [
    { title: '元素', dataIndex: 'elementId', width: 90, render: value => <span className="mono strong">{value}</span> },
    { title: '类型', width: 135, render: (_, item) => <span className="mono">{item.tagName}{item.type ? `[${item.type}]` : ''}</span> },
    { title: '名称 / 文本', render: (_, item) => item.label || item.ariaLabel || item.placeholder || item.text || item.name || '—' },
    { title: '定位', width: 175, render: (_, item) => { const c = item.locatorCandidates.find(value => value.verifiedUnique); return c ? <span className="mono">{c.strategy}: {c.value}</span> : <Tag>待确认</Tag>; } },
  ];
  const caseColumns: ColumnsType<CaseSummary> = [
    { title: '用例', dataIndex: 'title', render: (_, item) => <button className="text-link" onClick={() => openEditor(item)}>{item.title}</button> },
    { title: '页面', dataIndex: 'pagePath', width: 185, render: value => <span className="mono">{value}</span> },
    { title: '来源', dataIndex: 'source', width: 85, render: value => ({ MANUAL: '手工', AI: '模型', MCP: 'MCP' })[String(value)] || value },
    { title: '状态', dataIndex: 'status', width: 105, render: value => <Status value={value} /> },
    { title: '更新', dataIndex: 'updatedAt', width: 180, render: when },
    { title: '操作', width: 180, render: (_, item) => <Space>
      {item.status === 'DRAFT' && <Button size="small" onClick={() => approve(item)} loading={busy === 'approve'}>审核</Button>}
      {item.status === 'READY' && <Button size="small" type="primary" onClick={() => startRun(item)} loading={busy === 'run'}>执行</Button>}
      <Button size="small" onClick={() => openEditor(item)}>查看</Button></Space> },
  ];
  const runColumns: ColumnsType<Run> = [
    { title: '任务', dataIndex: 'id', width: 90, render: value => <span className="mono strong">#{value}</span> },
    { title: '用例', dataIndex: 'caseId', width: 100, render: value => <span className="mono">#{value}</span> },
    { title: '状态', dataIndex: 'status', width: 105, render: value => <Status value={value} /> },
    { title: '通过 / 失败', render: (_, item) => `${item.passedCount} / ${item.failedCount}` },
    { title: '创建时间', dataIndex: 'createdAt', width: 180, render: when },
    { title: '操作', width: 100, render: (_, item) => item.finishedAt
      ? <Button size="small" onClick={() => showReport(item)}>查看报告</Button>
      : <Button size="small" onClick={() => setMonitoredRun(item)}>查看进度</Button> },
  ];
  const editorSnapshot = selectedCase?.elementMap ?? snapshot;
  const hasUnsavedCaseChanges = !!selectedCase && (
    draftTitle !== selectedCase.title || requirement !== selectedCase.requirementText ||
    JSON.stringify(draftSteps) !== JSON.stringify(selectedCase.steps.map(fromStep))
  );
  const aiReady = !!(savedSettings?.apiKeyConfigured && savedSettings.aiBaseUrl && savedSettings.aiModel);
  const isAdmin = session.user?.role === 'ADMIN';
  const modelDirty = !!apiKeyInput || savedSettings?.aiBaseUrl !== settings?.aiBaseUrl || savedSettings?.aiModel !== settings?.aiModel;
  const nav: [View, string][] = [['projects', '项目'], ['page', '页面结构'], ['cases', '测试用例'], ['runs', '执行记录']];
  if (isAdmin) nav.push(['members', '成员管理']);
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
      </nav>
    </aside><main className="workspace"><header className="topbar">
      <div className="breadcrumbs">工作空间 <span>/</span> {project?.name || '选择项目'} <span>/</span> <strong>{nav.find(([key]) => key === view)?.[1]}</strong></div>
       <div className="topbar-actions"><Select className="workspace-picker" aria-label="切换工作空间" value={String(session.user?.workspaceId)} onChange={switchWorkspace} options={session.workspaces.map(item => ({ value: item.id, label: item.name }))} /><Select className="project-picker" value={projectId || undefined} placeholder="选择项目" onChange={setProjectId} options={[...projects, ...(project && !projects.some(item => item.id === project.id) ? [project] : [])].map(item => ({ value: item.id, label: item.name }))} /><button className="theme-toggle" type="button" aria-label={`切换到${colorMode === 'dark' ? '浅色' : '深色'}界面`} aria-pressed={colorMode === 'dark'} onClick={() => setColorMode(current => current === 'dark' ? 'light' : 'dark')}><span className="theme-toggle-glyph" aria-hidden="true" />{colorMode === 'dark' ? '深色' : '浅色'}</button><Button size="small" onClick={logout}>{session.user?.username} · 退出</Button></div>
    </header><div className="content">
      {notice && <Alert className="notice" type="error" showIcon message={notice} closable onClose={() => setNotice('')} />}
      {view === 'projects' && <><div className="page-heading"><div><h1>测试项目</h1><p>管理目标站点，并从一个页面开始扫描。</p></div><Space wrap>{isAdmin && <Button onClick={() => setWorkspaceOpen(true)}>新建工作空间</Button>}<Button type="primary" onClick={() => openProjectEditor()}>新建项目</Button></Space></div>
        <div className="project-grid">{projects.map(item => <button key={item.id} className={`project-tile ${item.id === projectId ? 'selected' : ''}`} onClick={() => { setProjectId(item.id); setView('page'); }}>
          <span className="tile-top"><span className="tile-icon">{item.name.slice(0, 1)}</span><Status value={item.status} /></span>
          <strong>{item.name}</strong><span className="mono tile-url">{item.baseUrl}</span><span className="tile-description">{item.description || '暂无项目说明'}</span>
          <span className="tile-bottom"><span>最近扫描：{item.domPagePath || '尚未扫描'}</span><span>打开项目</span></span>
        </button>)}</div>{projectTotal > 15 && <Pagination className="list-pagination" current={projectPage} pageSize={15} total={projectTotal} showSizeChanger={false} onChange={page => void loadProjects(page)} />}{!projects.length && <Empty description="尚无项目。创建项目后即可扫描页面。" />}</>}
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
      {view === 'cases' && <><div className="page-heading"><div><h1>测试用例</h1><p>当前页面快照 <span className="mono">{assistantSnapshot?.pagePath || '未选择'}</span></p></div><Space wrap><Button disabled={!projectId} onClick={() => act('cases', refreshCases)}>刷新</Button><Button onClick={() => setGenerateOpen(true)}>测试助手</Button><Button type="primary" disabled={!assistantSnapshot} onClick={() => openEditor()}>编写用例</Button></Space></div>
        <Table className="data-table" rowKey="id" columns={caseColumns} dataSource={cases} loading={busy === 'cases'} pagination={{ current: casePage, pageSize: 15, total: caseTotal, showSizeChanger: false, onChange: page => void loadCases(projectId, page) }} scroll={{ x: 850 }} locale={{ emptyText: '暂无用例。先扫描页面，再编写测试步骤。' }} /></>}
      {view === 'runs' && <><div className="page-heading"><div><h1>执行记录</h1><p>结果来自独立 Chromium 任务；失败时保留步骤与截图。</p></div><Button onClick={() => projectId && loadProjectData(projectId)}>刷新记录</Button></div>
        {monitoredRun?.projectId === projectId && <RunMonitor key={monitoredRun.id} runId={monitoredRun.id} onReport={showReport} onClose={() => setMonitoredRun(null)} />}
        <Table className="data-table" rowKey="id" columns={runColumns} dataSource={runs} pagination={{ current: runPage, pageSize: 15, total: runTotal, showSizeChanger: false, onChange: page => void loadRuns(projectId, page) }} scroll={{ x: 700 }} locale={{ emptyText: '尚无执行记录。审核用例后启动测试。' }} />
        {selectedReport && <section className="report-panel"><div className="section-heading"><div><h2>任务 #{selectedReport.run.id} 报告</h2><p>{selectedReport.summary}</p></div><Status value={selectedReport.run.status} /></div>
          <div className="report-overview"><div><strong>{selectedReport.run.passedCount}</strong><span>通过步骤</span></div><div><strong>{selectedReport.run.failedCount}</strong><span>失败步骤</span></div><div className="result-meter"><span style={{ width: `${100 * selectedReport.run.passedCount / Math.max(1, selectedReport.run.passedCount + selectedReport.run.failedCount)}%` }} /></div></div>
          <div className="report-meta"><span>项目：{selectedReport.projectName || `#${selectedReport.run.projectId}`}</span><span>用例：{selectedReport.caseTitle || `#${selectedReport.run.caseId}`}</span><span>页面：{selectedReport.pagePath || '—'}</span><span>开始：{when(selectedReport.run.startedAt)}</span><span>结束：{when(selectedReport.run.finishedAt)}</span><span>用例版本：{selectedReport.run.caseVersion}</span></div>
          <div className="step-results">{selectedReport.steps.map(step => <div className="result-entry" key={step.stepIndex}><div className="result-row"><span className="mono">{String(step.stepIndex).padStart(2, '0')}</span><Status value={step.status} /><strong>{actionLabels[step.action] || step.action}</strong><span>{step.message}</span><span className="mono">{step.durationMs} ms</span>{step.screenshotUrl && <a href={step.screenshotUrl} target="_blank" rel="noreferrer">失败截图</a>}</div>{step.status === 'FAILED' && <div className="result-evidence"><span>页面：{step.pageUrl || '未记录'}</span><span>预期：{step.expectedSummary || '未记录'}</span><span>实际：{step.actualSummary || '未记录'}</span><span>阶段：{step.failureStage || '未记录'}</span><span>严重程度：待人工评估</span></div>}</div>)}</div>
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
          <section className="settings-panel"><h2>MCP Agent 通道</h2><p className="settings-help">使用当前工作空间的 MCP 令牌连接 Agent。Agent 可以读取页面快照和报告，并导入测试用例草稿。</p>
            <ol className="setup-steps"><li>生成当前空间令牌。在 Agent 客户端配置 Streamable HTTP 地址 <code>{mcpUrl}</code> 和 <code>Authorization: Bearer &lt;令牌&gt;</code>。</li><li>扫描目标页面，然后复制下方指令到 Agent 对话，让它读取 DOM、设计用例并导入。</li><li>回到测试用例列表刷新，打开来源为 MCP 的草稿，查看步骤并审核运行。</li></ol>
            <Space wrap><Button loading={busy === 'mcp'} onClick={rotateMcpToken}>生成或轮换令牌</Button><Popconfirm title="撤销当前工作空间令牌？" onConfirm={revokeMcpToken}><Button danger>撤销令牌</Button></Popconfirm></Space>
            {mcpToken && <div className="token-once"><strong>请立即复制，离开页面后无法再次查看</strong><Space.Compact className="setting-input-row"><Input.Password readOnly value={mcpToken} /><Button onClick={() => void navigator.clipboard.writeText(mcpToken).then(() => messageApi.success('已复制令牌'))}>复制</Button></Space.Compact></div>}
            <div className="mcp-prompt">
              <label htmlFor="mcp-agent-prompt">Agent 连接与导入指令</label>
              <Input.TextArea id="mcp-agent-prompt" readOnly value={mcpPrompt} rows={5} />
              <Button loading={busy === 'copy-mcp'} onClick={copyMcpPrompt}>复制 Agent 指令</Button>
            </div>
          </section>
        </div> : <Empty description="设置尚未加载，请确认后端服务已启动" />}
      </>}
      {view === 'members' && isAdmin && <>
        <div className="page-heading"><div><h1>成员管理</h1><p>{session.workspaces.find(item => item.id === String(session.user?.workspaceId))?.name} / {users.length} 位成员</p></div></div>
        <section className="member-create" aria-label="发放工作台账号">
          <Input aria-label="用户名" value={newUsername} onChange={event => setNewUsername(event.target.value)} placeholder="用户名" />
          <Input.Password aria-label="初始密码" value={newPassword} onChange={event => setNewPassword(event.target.value)} placeholder="初始密码，至少 10 位" autoComplete="new-password" />
          <Select aria-label="初始权限" value={newRole} onChange={setNewRole} options={[{ value: 'USER', label: '普通用户' }, { value: 'ADMIN', label: '管理员' }]} />
          <Button type="primary" loading={busy === 'user'} disabled={!newUsername.trim() || newPassword.length < 10} onClick={createUser}>创建账号</Button>
        </section>
        <Table<UserInfo> className="data-table" rowKey="id" dataSource={users} pagination={{ pageSize: 15 }} scroll={{ x: 620 }} columns={[
          { title: '账号', render: (_, item) => <>{item.username}{item.id === String(session.user?.userId) && <small>（当前账号）</small>}</> },
          { title: '状态', dataIndex: 'status', render: value => value === 'ACTIVE' ? '可用' : '停用' },
          { title: '空间权限', render: (_, item) => <Select aria-label={`${item.username} 的权限`} value={item.role} disabled={item.id === String(session.user?.userId) || busy === 'member-role'} onChange={role => changeMemberRole(item.id, role)} options={[{ value: 'USER', label: '普通用户' }, { value: 'ADMIN', label: '管理员' }]} /> },
          { title: '操作', render: (_, item) => <Button disabled={item.id === String(session.user?.userId)} onClick={() => { setResetValue(''); setResetMember(item); }}>重置密码</Button> },
        ]} />
      </>}
    </div></main></div>
    <Modal title={`重置 ${resetMember?.username ?? ''} 的密码`} open={!!resetMember} onCancel={() => { setResetMember(null); setResetValue(''); }} onOk={resetMemberPassword} okText="重置密码" confirmLoading={busy === 'member-password'} okButtonProps={{ disabled: resetValue.length < 10 }}>
      <p>重置后，此账号需用新密码登录，旧 MCP 令牌会失效。</p>
      <Input.Password aria-label="新密码" value={resetValue} onChange={event => setResetValue(event.target.value)} placeholder="新密码，至少 10 位" autoComplete="new-password" />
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
      onOk={() => runSetup && act('run', () => submitRun(runSetup.item, runSetup.approve,
        Object.fromEntries(Object.entries(runInputs).filter(([, value]) => value.length > 0)), visibleBrowser))}
      okText={runSetup?.approve ? '审核并启动' : '启动测试'} cancelText="取消"
      confirmLoading={busy === 'run'} cancelButtonProps={{ disabled: busy === 'run' }} okButtonProps={{ disabled: runSetup?.fields.some(field =>
        field.name.startsWith('RUN_INPUT_') && !runInputs[field.name]?.trim()) }}>
      <Form layout="vertical">
        <Form.Item label="浏览器模式">
          <Radio.Group value={visibleBrowser} onChange={event => setVisibleBrowser(event.target.value)}
            options={[{ label: '后台运行', value: false }, { label: '可见运行', value: true }]} />
          <p className="assistant-context">{visibleBrowser ? 'Chromium 将在运行 WebTest 后端的电脑上弹出。' : '浏览器在后台执行，工作台仍会显示进度。'}</p>
        </Form.Item>
        {!!runSetup?.fields.length && <p className="assistant-context">填写本次运行数据。输入值不会随用例保存。</p>}
        {runSetup?.fields.map(field => <Form.Item key={field.name} label={field.label}
          required={field.name.startsWith('RUN_INPUT_')}>
          <Input.Password aria-label={field.label} autoComplete="off" maxLength={500}
            placeholder={field.name.startsWith('RUN_INPUT_') ? '输入本次测试数据' : '可输入本次数据，留空使用旧配置'}
            value={runInputs[field.name] ?? ''} onChange={event =>
              setRunInputs(current => ({ ...current, [field.name]: event.target.value }))} />
        </Form.Item>)}
      </Form>
    </Modal>
    <Modal title="新建工作空间" open={workspaceOpen} onCancel={() => { setWorkspaceOpen(false); setWorkspaceName(''); }}
      onOk={createWorkspace} okText="创建工作空间" cancelText="取消" confirmLoading={busy === 'workspace'}
      okButtonProps={{ disabled: !workspaceName.trim() }}>
      <Input aria-label="工作空间名称" value={workspaceName} onChange={event => setWorkspaceName(event.target.value)} maxLength={100} placeholder="工作空间名称" />
    </Modal>
    <Modal title={editingProject ? '管理测试项目' : '新建测试项目'} open={projectOpen} onCancel={() => setProjectOpen(false)} onOk={saveProject} okText={editingProject ? '保存修改' : '创建项目'} confirmLoading={busy === 'project'}
      footer={(_, { OkBtn, CancelBtn }) => <div className="project-modal-footer">{editingProject?.status === 'ACTIVE' && <Popconfirm title="归档此项目？" description="历史用例与报告会保留。" onConfirm={() => archiveProject(editingProject)}><Button danger>归档项目</Button></Popconfirm>}<Space><CancelBtn /><OkBtn /></Space></div>}>
      <Form layout="vertical"><Form.Item label="项目名称" required><Input value={newProjectName} onChange={event => setNewProjectName(event.target.value)} maxLength={100} placeholder="例如：The Internet 本地练习站" /></Form.Item>
        <Form.Item label="目标站点根地址" required><Input value={newProjectUrl} onChange={event => setNewProjectUrl(event.target.value)} placeholder="http://localhost:5000" /></Form.Item>
        <Form.Item label="说明"><Input.TextArea value={newProjectDescription} onChange={event => setNewProjectDescription(event.target.value)} rows={2} /></Form.Item></Form>
    </Modal>
    <Modal title={selectedCase ? `用例 #${selectedCase.id}` : '编写测试用例'} open={editorOpen} onCancel={() => setEditorOpen(false)} footer={null} width={980} className="case-modal">
      {!editorSnapshot ? <Empty description="请先扫描页面" /> : <div className="case-editor">
        <div className="editor-context"><span className="mono">{editorSnapshot.flowPages?.length ? editorSnapshot.flowPages.join(' → ') : editorSnapshot.pagePath}</span>{selectedCase && <Status value={selectedCase.status} />}<span>起始快照扫描于 {when(editorSnapshot.scannedAt)}</span></div>
        <Form layout="vertical"><Form.Item label="用例标题" required><Input value={draftTitle} onChange={event => setDraftTitle(event.target.value)} maxLength={150} placeholder="例如：登录失败时显示错误提示" /></Form.Item>
          <Form.Item label="测试需求" required><Input.TextArea value={requirement} onChange={event => setRequirement(event.target.value)} rows={2} maxLength={2000} placeholder="描述要验证的用户行为" /></Form.Item></Form>
        <StepEditor rows={draftSteps} snapshot={editorSnapshot} onChange={setDraftSteps} />
        <div className="editor-actions"><span>步骤会在服务端再次校验；密码仅接受环境变量引用。</span><Space>
          <Button onClick={() => setEditorOpen(false)}>关闭</Button>
          {selectedCase?.status === 'DRAFT' && <Button onClick={() => approve(selectedCase)} loading={busy === 'approve'}>审核用例</Button>}
          {selectedCase?.status === 'DRAFT' && selectedCase.source !== 'MANUAL' && <Button
            disabled={hasUnsavedCaseChanges || busy === 'approve'} onClick={() => startRun(selectedCase, true)}
            loading={busy === 'run'}>审核并运行</Button>}
          {selectedCase?.status === 'READY' && <Button onClick={() => startRun(selectedCase)} loading={busy === 'run'}>执行用例</Button>}
          {selectedCase && selectedCase.status !== 'ARCHIVED' && <Popconfirm title="归档此用例？" description="历史执行结果会保留。" onConfirm={() => archiveCase(selectedCase)}><Button danger>归档</Button></Popconfirm>}
          {selectedCase?.status !== 'ARCHIVED' && <Button type="primary" onClick={saveCase} loading={busy === 'save'}>保存草稿</Button>}
        </Space></div>
      </div>}
    </Modal>
  </ConfigProvider>;
}
