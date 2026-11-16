import { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, ConfigProvider, Empty, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Typography, message, theme as antdTheme } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { api, post, put, type ApiError, type CaseSummary, type DomElement, type Page, type Project, type Report, type Run, type Snapshot, type TestCase } from './api';
import { actionLabels, freshStep, fromStep, StepEditor, toStep, type StepDraft } from './StepEditor';

type View = 'projects' | 'page' | 'cases' | 'runs';
const pages = ['/login', '/checkboxes', '/dropdown', '/add_remove_elements/', '/dynamic_controls', '/tables'];
const stateText: Record<string, string> = { ACTIVE: '使用中', ARCHIVED: '已归档', DRAFT: '待审核', READY: '可执行', QUEUED: '排队中', RUNNING: '执行中', PASSED: '通过', FAILED: '失败' };
const stateColor: Record<string, string> = { ACTIVE: 'blue', ARCHIVED: 'default', DRAFT: 'gold', READY: 'cyan', QUEUED: 'default', RUNNING: 'processing', PASSED: 'success', FAILED: 'error' };
function when(value?: string | null) { return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'; }
function errorText(error: unknown) { return (error as ApiError)?.message || '请求未完成，请检查后端服务'; }
function Status({ value }: { value: string }) { return <Tag color={stateColor[value] ?? 'default'}>{stateText[value] ?? value}</Tag>; }

export default function App() {
  const [colorMode, setColorMode] = useState<'dark' | 'light'>(() => {
    const requested = new URLSearchParams(window.location.search).get('theme');
    return (window.localStorage.getItem('test-workbench-theme') ?? requested) === 'light' ? 'light' : 'dark';
  });
  const [view, setView] = useState<View>(() => {
    const value = new URLSearchParams(window.location.search).get('view');
    return value === 'page' || value === 'cases' || value === 'runs' ? value : 'projects';
  });
  const [projects, setProjects] = useState<Project[]>([]);
  const [projectId, setProjectId] = useState('');
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null);
  const [pagePath, setPagePath] = useState('/login');
  const [cases, setCases] = useState<CaseSummary[]>([]);
  const [runs, setRuns] = useState<Run[]>([]);
  const [selectedCase, setSelectedCase] = useState<TestCase | null>(null);
  const [selectedReport, setSelectedReport] = useState<Report | null>(null);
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
  const [messageApi, contextHolder] = message.useMessage();

  useEffect(() => {
    document.documentElement.dataset.theme = colorMode;
    window.localStorage.setItem('test-workbench-theme', colorMode);
  }, [colorMode]);

  const project = projects.find(item => item.id === projectId);
  const readyElements = useMemo(() => snapshot?.elements.filter(item => item.locatorCandidates.some(candidate => candidate.verifiedUnique)) ?? [], [snapshot]);
  const loadProjects = useCallback(async () => {
    const data = await api<Page<Project>>('/projects?size=100');
    setProjects(data.items);
    setProjectId(current => current || data.items.find(item => item.status === 'ACTIVE')?.id || data.items[0]?.id || '');
  }, []);
  const loadProjectData = useCallback(async (id: string) => {
    const results = await Promise.allSettled([
      api<Snapshot>(`/projects/${id}/dom-snapshot`),
      api<Page<CaseSummary>>(`/projects/${id}/cases?size=100`),
      api<Page<Run>>(`/projects/${id}/runs?size=100`),
    ]);
    setSnapshot(results[0].status === 'fulfilled' ? results[0].value : null);
    if (results[0].status === 'fulfilled') setPagePath(results[0].value.pagePath);
    setCases(results[1].status === 'fulfilled' ? results[1].value.items : []);
    setRuns(results[2].status === 'fulfilled' ? results[2].value.items : []);
  }, []);
  useEffect(() => { loadProjects().catch(error => setNotice(errorText(error))); }, [loadProjects]);
  useEffect(() => { if (projectId) loadProjectData(projectId).catch(error => setNotice(errorText(error))); }, [projectId, loadProjectData]);
  useEffect(() => {
    if (!projectId || !runs.some(run => run.status === 'QUEUED' || run.status === 'RUNNING')) return;
    const timer = window.setInterval(() => {
      api<Page<Run>>(`/projects/${projectId}/runs?size=100`).then(data => setRuns(data.items)).catch(() => undefined);
    }, 2500);
    return () => window.clearInterval(timer);
  }, [projectId, runs]);

  const act = async (name: string, task: () => Promise<void>) => {
    setBusy(name); setNotice('');
    try { await task(); } catch (error) { setNotice(errorText(error)); }
    finally { setBusy(''); }
  };
  const scan = () => act('scan', async () => {
    const data = await post<Snapshot>(`/projects/${projectId}/dom-scans`, { pagePath });
    setSnapshot(data); await loadProjects(); messageApi.success(`已读取 ${data.elements.length} 个页面元素`);
  });
  const saveProject = () => act('project', async () => {
    const body = { name: newProjectName, description: newProjectDescription, baseUrl: newProjectUrl };
    const saved = editingProject ? await put<Project>(`/projects/${editingProject.id}`, body) : await post<Project>('/projects', body);
    await loadProjects(); setProjectId(saved.id); await loadProjectData(saved.id); setProjectOpen(false);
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
  const refreshCases = async () => setCases((await api<Page<CaseSummary>>(`/projects/${projectId}/cases?size=100`)).items);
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
  const startRun = (item: CaseSummary | TestCase) => act('run', async () => {
    const run = await post<Run>(`/cases/${item.id}/runs`);
    setRuns((await api<Page<Run>>(`/projects/${projectId}/runs?size=100`)).items);
    setSelectedReport(null); setEditorOpen(false); setView('runs'); messageApi.success(`任务 #${run.id} 已提交`);
  });
  const archiveCase = (item: TestCase) => act('archiveCase', async () => {
    const archived = await api<TestCase>(`/cases/${item.id}`, { method: 'DELETE' });
    setSelectedCase(archived); await refreshCases(); messageApi.success('用例已归档');
  });
  const showReport = (run: Run) => act('report', async () => { setSelectedReport(await api<Report>(`/runs/${run.id}/report`)); });

  const elementColumns: ColumnsType<DomElement> = [
    { title: '元素', dataIndex: 'elementId', width: 90, render: value => <span className="mono strong">{value}</span> },
    { title: '类型', width: 135, render: (_, item) => <span className="mono">{item.tagName}{item.type ? `[${item.type}]` : ''}</span> },
    { title: '名称 / 文本', render: (_, item) => item.label || item.ariaLabel || item.placeholder || item.text || item.name || '—' },
    { title: '定位', width: 175, render: (_, item) => { const c = item.locatorCandidates.find(value => value.verifiedUnique); return c ? <span className="mono">{c.strategy}: {c.value}</span> : <Tag>待确认</Tag>; } },
  ];
  const caseColumns: ColumnsType<CaseSummary> = [
    { title: '用例', dataIndex: 'title', render: (_, item) => <button className="text-link" onClick={() => openEditor(item)}>{item.title}</button> },
    { title: '页面', dataIndex: 'pagePath', width: 185, render: value => <span className="mono">{value}</span> },
    { title: '来源', dataIndex: 'source', width: 85, render: value => value === 'MANUAL' ? '手工' : '模型' },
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
    { title: '操作', width: 100, render: (_, item) => <Button size="small" disabled={!item.finishedAt} onClick={() => showReport(item)}>查看报告</Button> },
  ];
  const editorSnapshot = selectedCase?.elementMap ?? snapshot;

  return <ConfigProvider theme={{ algorithm: colorMode === 'dark' ? antdTheme.darkAlgorithm : antdTheme.defaultAlgorithm, token: { colorPrimary: colorMode === 'dark' ? '#a995eb' : '#6853b4', colorInfo: colorMode === 'dark' ? '#a995eb' : '#6853b4', colorSuccess: colorMode === 'dark' ? '#5fc4a7' : '#168766', colorWarning: '#c99554', colorError: '#d56d75', colorBgBase: colorMode === 'dark' ? '#18191d' : '#ffffff', borderRadius: 6, fontFamily: '"Inter", "Noto Sans SC", "Microsoft YaHei", sans-serif' }, components: { Button: { primaryShadow: 'none' }, Table: { headerBg: colorMode === 'dark' ? '#24262b' : '#f6f7f9' } } }}>
    {contextHolder}<div className="app-shell"><aside className="sidebar">
      <div className="brand"><span className="brand-mark">W<span className="brand-mark-dot">.</span></span><span>WebTest<br /><small>自动化测试工作台</small></span></div>
      <div className="side-caption">工作空间</div><nav aria-label="主导航">
        {([['projects', '项目'], ['page', '页面结构'], ['cases', '测试用例'], ['runs', '执行记录']] as const).map(([key, text]) =>
          <button key={key} data-short={text.slice(0, 1)} className={`nav-item ${view === key ? 'active' : ''}`} onClick={() => setView(key)}><span className={`nav-glyph nav-glyph-${key}`} aria-hidden="true" />{text}</button>)}
      </nav><div className="side-foot"><span className="live-dot" /> 本地开发环境<br /><small>Chromium 浏览器执行</small></div>
    </aside><main className="workspace"><header className="topbar">
      <div className="breadcrumbs">工作空间 <span>/</span> {project?.name || '选择项目'} <span>/</span> <strong>{({ projects: '项目', page: '页面结构', cases: '测试用例', runs: '执行记录' })[view]}</strong></div>
      <div className="topbar-actions"><Select className="project-picker" value={projectId || undefined} placeholder="选择项目" onChange={setProjectId} options={projects.map(item => ({ value: item.id, label: item.name }))} /><button className="theme-toggle" type="button" aria-label={`切换到${colorMode === 'dark' ? '浅色' : '深色'}界面`} aria-pressed={colorMode === 'dark'} onClick={() => setColorMode(current => current === 'dark' ? 'light' : 'dark')}><span className="theme-toggle-glyph" aria-hidden="true" />{colorMode === 'dark' ? '深色' : '浅色'}</button></div>
    </header><div className="content">
      {notice && <Alert className="notice" type="error" showIcon message={notice} closable onClose={() => setNotice('')} />}
      {view === 'projects' && <><div className="page-heading"><div><h1>测试项目</h1><p>管理目标站点，并从一个页面开始扫描。</p></div><Button type="primary" onClick={() => openProjectEditor()}>新建项目</Button></div>
        <div className="project-grid">{projects.map(item => <button key={item.id} className={`project-tile ${item.id === projectId ? 'selected' : ''}`} onClick={() => { setProjectId(item.id); setView('page'); }}>
          <span className="tile-top"><span className="tile-icon">{item.name.slice(0, 1)}</span><Status value={item.status} /></span>
          <strong>{item.name}</strong><span className="mono tile-url">{item.baseUrl}</span><span className="tile-description">{item.description || '暂无项目说明'}</span>
          <span className="tile-bottom"><span>最近扫描：{item.domPagePath || '尚未扫描'}</span><span>打开项目</span></span>
        </button>)}</div>{!projects.length && <Empty description="尚无项目。创建项目后即可扫描页面。" />}</>}
      {view === 'page' && <><div className="page-heading"><div><h1>页面结构</h1><p>浏览器读取交互元素，并验证可用的定位方式。</p></div><Space><span className="context-url mono">{project?.baseUrl || '未选择项目'}</span>{project && <Button onClick={() => openProjectEditor(project)}>管理项目</Button>}</Space></div>
        <section className="scan-bar"><div><label>页面路径</label><Select value={pagePath} onChange={setPagePath} options={pages.map(value => ({ value, label: value }))} showSearch /></div>
          <Button type="primary" loading={busy === 'scan'} disabled={!projectId || project?.status !== 'ACTIVE'} onClick={scan}>扫描页面</Button></section>
        {snapshot ? <><div className="section-heading"><div><h2>元素清单</h2><p><span className="mono">{snapshot.pagePath}</span> · 扫描于 {when(snapshot.scannedAt)}</p></div><div className="scan-count"><strong>{readyElements.length}</strong><span>个可定位元素</span></div></div>
          {snapshot.truncated && <Alert type="warning" showIcon message="元素列表已截断，请缩小页面范围" />}
          <Table className="data-table" rowKey="elementId" columns={elementColumns} dataSource={snapshot.elements} pagination={{ pageSize: 15 }} scroll={{ x: 760 }} size="middle" />
          <div className="table-foot">页面共有 {snapshot.totalElements} 个交互元素；拦截了 {snapshot.blockedRequests} 个非授权请求。</div>
          <Button className="next-action" onClick={() => { setView('cases'); openEditor(); }}>基于此页面编写用例</Button>
        </> : <div className="quiet-empty"><Empty description="先选择页面路径并执行扫描，元素会显示在这里。" /></div>}</>}
      {view === 'cases' && <><div className="page-heading"><div><h1>测试用例</h1><p>依据页面元素编写步骤，审核后即可交给浏览器执行。</p></div><Button type="primary" disabled={!snapshot} onClick={() => openEditor()}>编写用例</Button></div>
        <div className="info-strip"><span className="info-accent" />模型接口尚未配置；手工用例可完整执行。当前快照：<span className="mono">{snapshot?.pagePath || '无'}</span></div>
        <Table className="data-table" rowKey="id" columns={caseColumns} dataSource={cases} pagination={{ pageSize: 15 }} scroll={{ x: 850 }} locale={{ emptyText: '暂无用例。先扫描页面，再编写测试步骤。' }} /></>}
      {view === 'runs' && <><div className="page-heading"><div><h1>执行记录</h1><p>结果来自独立 Chromium 任务；失败时保留步骤与截图。</p></div><Button onClick={() => projectId && loadProjectData(projectId)}>刷新记录</Button></div>
        <Table className="data-table" rowKey="id" columns={runColumns} dataSource={runs} pagination={{ pageSize: 15 }} scroll={{ x: 700 }} locale={{ emptyText: '尚无执行记录。审核用例后启动测试。' }} />
        {selectedReport && <section className="report-panel"><div className="section-heading"><div><h2>任务 #{selectedReport.run.id} 报告</h2><p>{selectedReport.summary}</p></div><Status value={selectedReport.run.status} /></div>
          <div className="report-overview"><div><strong>{selectedReport.run.passedCount}</strong><span>通过步骤</span></div><div><strong>{selectedReport.run.failedCount}</strong><span>失败步骤</span></div><div className="result-meter"><span style={{ width: `${100 * selectedReport.run.passedCount / Math.max(1, selectedReport.run.passedCount + selectedReport.run.failedCount)}%` }} /></div></div>
          <div className="report-meta"><span>开始：{when(selectedReport.run.startedAt)}</span><span>结束：{when(selectedReport.run.finishedAt)}</span><span>用例版本：{selectedReport.run.caseVersion}</span></div>
          <div className="step-results">{selectedReport.steps.map(step => <div className="result-row" key={step.stepIndex}><span className="mono">{String(step.stepIndex).padStart(2, '0')}</span><Status value={step.status} /><strong>{actionLabels[step.action] || step.action}</strong><span>{step.message}</span><span className="mono">{step.durationMs} ms</span>{step.screenshotUrl && <a href={step.screenshotUrl} target="_blank" rel="noreferrer">失败截图</a>}</div>)}</div></section>}</>}
    </div></main></div>
    <Modal title={editingProject ? '管理测试项目' : '新建测试项目'} open={projectOpen} onCancel={() => setProjectOpen(false)} onOk={saveProject} okText={editingProject ? '保存修改' : '创建项目'} confirmLoading={busy === 'project'}
      footer={(_, { OkBtn, CancelBtn }) => <div className="project-modal-footer">{editingProject?.status === 'ACTIVE' && <Popconfirm title="归档此项目？" description="历史用例与报告会保留。" onConfirm={() => archiveProject(editingProject)}><Button danger>归档项目</Button></Popconfirm>}<Space><CancelBtn /><OkBtn /></Space></div>}>
      <Form layout="vertical"><Form.Item label="项目名称" required><Input value={newProjectName} onChange={event => setNewProjectName(event.target.value)} maxLength={100} placeholder="例如：The Internet 本地练习站" /></Form.Item>
        <Form.Item label="目标站点根地址" required><Input value={newProjectUrl} onChange={event => setNewProjectUrl(event.target.value)} placeholder="http://localhost:5000" /></Form.Item>
        <Form.Item label="说明"><Input.TextArea value={newProjectDescription} onChange={event => setNewProjectDescription(event.target.value)} rows={2} /></Form.Item></Form>
      <Typography.Text type="secondary">第一版仅允许后端白名单内的本地或已授权站点。</Typography.Text>
    </Modal>
    <Modal title={selectedCase ? `用例 #${selectedCase.id}` : '编写测试用例'} open={editorOpen} onCancel={() => setEditorOpen(false)} footer={null} width={980} className="case-modal">
      {!editorSnapshot ? <Empty description="请先扫描页面" /> : <div className="case-editor">
        <div className="editor-context"><span className="mono">{editorSnapshot.pagePath}</span>{selectedCase && <Status value={selectedCase.status} />}<span>元素映射来自 {when(editorSnapshot.scannedAt)}</span></div>
        <Form layout="vertical"><Form.Item label="用例标题" required><Input value={draftTitle} onChange={event => setDraftTitle(event.target.value)} maxLength={150} placeholder="例如：登录失败时显示错误提示" /></Form.Item>
          <Form.Item label="测试需求" required><Input.TextArea value={requirement} onChange={event => setRequirement(event.target.value)} rows={2} maxLength={2000} placeholder="描述要验证的用户行为" /></Form.Item></Form>
        <StepEditor rows={draftSteps} snapshot={editorSnapshot} onChange={setDraftSteps} />
        <div className="editor-actions"><span>步骤会在服务端再次校验；密码仅接受环境变量引用。</span><Space>
          <Button onClick={() => setEditorOpen(false)}>关闭</Button>
          {selectedCase?.status === 'DRAFT' && <Button onClick={() => approve(selectedCase)} loading={busy === 'approve'}>审核用例</Button>}
          {selectedCase?.status === 'READY' && <Button onClick={() => startRun(selectedCase)} loading={busy === 'run'}>执行用例</Button>}
          {selectedCase && selectedCase.status !== 'ARCHIVED' && <Popconfirm title="归档此用例？" description="历史执行结果会保留。" onConfirm={() => archiveCase(selectedCase)}><Button danger>归档</Button></Popconfirm>}
          {selectedCase?.status !== 'ARCHIVED' && <Button type="primary" onClick={saveCase} loading={busy === 'save'}>保存草稿</Button>}
        </Space></div>
      </div>}
    </Modal>
  </ConfigProvider>;
}
