import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Drawer, Input, Space } from 'antd';
import { post, type CaseSummary, type Snapshot } from './api';

type Turn = { role: 'user' | 'assistant'; content: string };
type Reply = { reply: string; suggestions: string[] };
type Props = {
  open: boolean;
  projectId: string;
  snapshot: Snapshot | null;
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
  const [pending, setPending] = useState<'chat' | 'generate' | null>(null);
  const [error, setError] = useState('');
  const end = useRef<HTMLDivElement>(null);
  const inFlight = useRef(false);
  const abort = useRef<AbortController | null>(null);
  const snapshot = props.snapshot;
  const available = !!(props.configured && snapshot && props.projectId);
  const hasPassword = snapshot?.elements.some(element => element.type === 'password');
  const hasUserTurn = turns.some(turn => turn.role === 'user');

  useEffect(() => {
    end.current?.scrollIntoView({ block: 'nearest' });
  }, [turns, drafts, pending, props.open]);
  useEffect(() => () => abort.current?.abort(), []);

  async function submit(kind: 'chat' | 'generate', text: string) {
    const content = text.trim();
    if (!available || !snapshot || !content || inFlight.current) return;
    const controller = new AbortController();
    abort.current = controller;
    inFlight.current = true;
    setPending(kind);
    setError('');
    const history = turns.slice(-12);
    const user: Turn = { role: 'user', content };
    const route = `/projects/${props.projectId}/cases`;
    try {
      if (kind === 'chat') {
        const result = await post<Reply>(`${route}/assistant`, { message: content, pagePath: snapshot.pagePath, history }, controller.signal);
        setTurns([...turns, user, { role: 'assistant', content: result.reply }]);
        setSuggestions(result.suggestions);
      } else {
        const result = await post<{ cases: CaseSummary[] }>(`${route}/generate`, {
          requirementText: content, pagePath: snapshot.pagePath, history,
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
      <Input.TextArea aria-label="测试需求或追问" value={input} onChange={event => setInput(event.target.value)}
        placeholder="描述测试目标、补充条件或选择一条建议" maxLength={2000} autoSize={{ minRows: 2, maxRows: 6 }} />
      <Space wrap>
        <Button disabled={!available || !input.trim() || !!pending} loading={pending === 'chat'}
          onClick={() => void submit('chat', input)}>发送</Button>
        <Button type="primary" disabled={!available || !(input.trim() || hasUserTurn) || !!pending}
          loading={pending === 'generate'}
          onClick={() => void submit('generate', input.trim() || '根据上面的对话和最新测试需求生成用例')}>生成用例并保存</Button>
      </Space>
    </div>}>
    <div className="assistant-thread">
      <div className="assistant-context">{snapshot ? <>页面 <code>{snapshot.pagePath}</code> · {snapshot.elements.length} 个元素</> :
        <>未选择页面快照 <Button type="link" onClick={props.onScan}>前往扫描</Button></>}</div>
      {!props.configured && <Alert type="info" message="请先保存模型配置"
        action={<Button type="link" onClick={props.onSettings}>打开设置</Button>} />}
      {hasPassword && <div className="assistant-context">此页包含密码框。可提供测试用户名、<code>TEST_SECRET_</code> 变量名和预期结果。请在本机配置实际密码。</div>}
      {!turns.length && <Button disabled={!available || !!pending} loading={pending === 'chat'}
        onClick={() => void submit('chat', '根据当前页面推荐可验证的功能测试用例')}>根据页面推荐用例</Button>}
      <div aria-live="polite" className="assistant-turns">
        {turns.map((turn, index) => <article key={index}>
          <strong>{turn.role === 'user' ? '你' : '测试助手'}</strong>
          <p>{turn.content}</p>
        </article>)}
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
        {pending && <div className="assistant-context" role="status">{pending === 'chat' ? '正在分析页面…' : '正在生成并校验测试步骤…'}</div>}
        <div ref={end} />
      </div>
    </div>
  </Drawer>;
}
