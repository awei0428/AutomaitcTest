import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Drawer, Input, Select, Space, Spin } from 'antd';
import { post, type CaseSummary, type Snapshot, type SnapshotSummary } from './api';

type Turn = { role: 'user' | 'assistant'; content: string };
type Reply = { reply: string; suggestions: string[] };
type PendingRequest = { kind: 'chat' | 'generate'; content: string; startedAt: number };
type Props = {
  open: boolean;
  projectId: string;
  snapshot: Snapshot | null;
  pages: SnapshotSummary[];
  configured: boolean;
  onClose: () => void;
  onScan: () => void;
  onSettings: () => void;
  onSaved: () => Promise<void>;
  onReview: (item: CaseSummary) => void;
};

export default function CaseAssistant(props: Props) {
  const [turns, setTurns] = useState<Turn[]>([]);
  const [suggestions, setSuggestions] = useState<string[]>([]);
  const [drafts, setDrafts] = useState<CaseSummary[]>([]);
  const [input, setInput] = useState('');
  const [pending, setPending] = useState<PendingRequest | null>(null);
  const [elapsed, setElapsed] = useState(0);
  const [error, setError] = useState('');
  const [additionalPages, setAdditionalPages] = useState<string[]>([]);
  const end = useRef<HTMLDivElement>(null);
  const inFlight = useRef(false);
  const abort = useRef<AbortController | null>(null);
  const snapshot = props.snapshot;
  const available = !!(props.configured && snapshot && props.projectId);
  const hasVerification = snapshot?.elements.some(element =>
    /验证码|captcha|verif(?:y|ication).?code/i.test([element.label, element.placeholder, element.name, element.ariaLabel].join(' ')));
  const hasUserTurn = turns.some(turn => turn.role === 'user');
  const designState = drafts.length ? '用例已保存，等待审核'
    : turns.length ? '等待补充条件或确认生成' : '等待测试目标';
  const pageChoices = props.pages.filter(item => item.pagePath !== snapshot?.pagePath);

  useEffect(() => {
    end.current?.scrollIntoView({ block: 'nearest' });
  }, [turns, drafts, pending, error, props.open]);
  useEffect(() => {
    if (!pending) return;
    const timer = window.setInterval(() => setElapsed(Math.floor((Date.now() - pending.startedAt) / 1000)), 1000);
    return () => window.clearInterval(timer);
  }, [pending]);
  useEffect(() => () => abort.current?.abort(), []);

  async function submit(kind: 'chat' | 'generate', text: string) {
    const content = text.trim();
    if (!available || !snapshot || !content || inFlight.current) return;
    const controller = new AbortController();
    abort.current = controller;
    inFlight.current = true;
    setElapsed(0);
    setPending({ kind, content, startedAt: Date.now() });
    setError('');
    const history = turns.slice(-12);
    const user: Turn = { role: 'user', content };
    const route = `/projects/${props.projectId}/cases`;
    try {
      if (kind === 'chat') {
        const result = await post<Reply>(`${route}/assistant`, { message: content, pagePath: snapshot.pagePath, history, additionalPages }, controller.signal);
        setTurns([...turns, user, { role: 'assistant', content: result.reply }]);
        setSuggestions(result.suggestions);
      } else {
        const result = await post<{ cases: CaseSummary[] }>(`${route}/generate`, {
          requirementText: content, pagePath: snapshot.pagePath, history, additionalPages,
        }, controller.signal);
        setTurns([...turns, user, { role: 'assistant', content: `已保存 ${result.cases.length} 条用例草稿。查看步骤后可审核并运行。` }]);
        setDrafts(previous => [...result.cases, ...previous]);
        setSuggestions([]);
        if (!controller.signal.aborted) {
          await props.onSaved().catch(() => setError('用例已保存。列表刷新失败，可关闭助手后手动刷新。'));
        }
      }
      setInput('');
    } catch (cause) {
      if (!controller.signal.aborted) setError(cause instanceof Error ? cause.message : '请求失败，请重试');
    } finally {
      inFlight.current = false;
      setPending(null);
    }
  }

  return <Drawer title="测试助手" open={props.open} onClose={props.onClose} size={520} rootClassName="case-assistant-drawer"
    extra={<Button type="text" disabled={!!pending || !turns.length} onClick={() => {
      setTurns([]); setSuggestions([]); setDrafts([]); setInput(''); setError('');
    }}>新对话</Button>}
    footer={<div className="assistant-compose">
      <Input.TextArea aria-label="测试需求或追问" value={input} disabled={!!pending} onChange={event => setInput(event.target.value)}
        placeholder="描述测试目标、补充条件或选择一条建议" maxLength={2000} autoSize={{ minRows: 2, maxRows: 6 }} />
      <Space wrap>
        <Button disabled={!available || !input.trim() || !!pending} loading={pending?.kind === 'chat'}
          onClick={() => void submit('chat', input)}>发送</Button>
        <Button type="primary" disabled={!available || !(input.trim() || hasUserTurn) || !!pending}
          loading={pending?.kind === 'generate'}
          onClick={() => void submit('generate', input.trim() || '根据上面的对话和最新测试需求生成用例')}>生成用例并保存</Button>
      </Space>
    </div>}>
    <div className="assistant-thread">
      <div className="assistant-context">{snapshot ? <>页面 <code>{snapshot.pagePath}</code> · {snapshot.elements.length} 个元素</> :
        <>未选择页面快照 <Button type="link" onClick={props.onScan}>前往扫描</Button></>}</div>
      {available && !pending && <div className="assistant-design-state" role="status">{designState}</div>}
      {!props.configured && <Alert type="info" message="请先保存模型配置"
        action={<Button type="link" onClick={props.onSettings}>打开设置</Button>} />}
      {snapshot && <label className="assistant-field">后续页面
        <Select mode="multiple" aria-label="后续页面" value={additionalPages} maxCount={2} disabled={!!pending}
          placeholder="可选，同一项目下已扫描的页面" options={pageChoices.map(item => ({ value: item.pagePath }))}
          onChange={value => { setAdditionalPages(value); setTurns([]); setSuggestions([]); setInput(''); setError(''); }} />
      </label>}
      <div className="assistant-context">对话中说明要测的场景和预期结果。账号、密码等实际测试数据在启动任务时填写。</div>
      {hasVerification && <Alert type="warning" message="页面含验证码。完整成功路径需要可自动化的授权测试环境，或由测试人员完成验证码环节。" />}
      {!turns.length && !pending && <Button disabled={!available}
        onClick={() => void submit('chat', '根据当前页面推荐可验证的功能测试用例')}>根据页面推荐用例</Button>}
      <div aria-live="polite" className="assistant-turns">
        {turns.map((turn, index) => <article key={index}>
          <strong>{turn.role === 'user' ? '你' : '测试助手'}</strong>
          <p>{turn.content}</p>
        </article>)}
        {pending && <>
          <article><strong>你</strong><p>{pending.content}</p></article>
          <div className="assistant-activity">
            <Spin size="small" />
            <span role="status">{pending.kind === 'chat' ? '正在分析页面并整理建议' : '正在生成并校验用例'}
              {elapsed >= 15 && <small>仍在处理。初稿校验不通过时，系统会自动修正一次。</small>}
            </span>
            <time aria-label={`已等待 ${elapsed} 秒`}>{elapsed} 秒</time>
          </div>
        </>}
        {!!suggestions.length && <ul className="assistant-suggestions">
          {suggestions.map((item, index) => <li key={index}>
            <button type="button" disabled={!!pending} onClick={() => setInput(item)}>{item}</button>
          </li>)}
        </ul>}
        {error && <Alert type="error" showIcon message={error} />}
        {!!drafts.length && <div className="assistant-drafts">
          {drafts.map(item => <div key={item.id}>
            <span><strong>{item.title}</strong><small>#{item.id} · {item.pagePath}</small></span>
            <Button size="small" onClick={() => props.onReview(item)}>查看步骤</Button>
          </div>)}
        </div>}
        <div ref={end} />
      </div>
    </div>
  </Drawer>;
}
