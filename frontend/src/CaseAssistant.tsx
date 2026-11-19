import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Checkbox, Drawer, Input, Select, Space } from 'antd';
import { post, type CaseSummary, type Snapshot, type SnapshotSummary } from './api';

type Turn = { role: 'user' | 'assistant'; content: string };
type Reply = { reply: string; suggestions: string[] };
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
  const [pending, setPending] = useState<'chat' | 'generate' | null>(null);
  const [error, setError] = useState('');
  const [additionalPages, setAdditionalPages] = useState<string[]>([]);
  const [prepareLogin, setPrepareLogin] = useState(false);
  const [loginData, setLoginData] = useState({ channel: '', account: '', password: '', registration: '', signedIn: '' });
  const [verificationReady, setVerificationReady] = useState(false);
  const end = useRef<HTMLDivElement>(null);
  const inFlight = useRef(false);
  const abort = useRef<AbortController | null>(null);
  const snapshot = props.snapshot;
  const available = !!(props.configured && snapshot && props.projectId);
  const hasPassword = snapshot?.elements.some(element => element.type === 'password');
  const hasVerification = snapshot?.elements.some(element =>
    /验证码|captcha|verif(?:y|ication).?code/i.test([element.label, element.placeholder, element.name, element.ariaLabel].join(' ')));
  const hasUserTurn = turns.some(turn => turn.role === 'user');
  const pageChoices = props.pages.filter(item => item.pagePath !== snapshot?.pagePath);
  const refPattern = /^TEST_SECRET_[A-Z0-9_]{1,48}$/;
  const loginReady = verificationReady && additionalPages.length > 0 && loginData.channel &&
    refPattern.test(loginData.account.trim()) && refPattern.test(loginData.password.trim()) &&
    loginData.account.trim() !== loginData.password.trim() &&
    loginData.registration.trim() && loginData.signedIn.trim();

  function applyLoginConditions() {
    if (!loginReady) return;
    setInput(`从当前页面通过${loginData.channel}注册新测试账号，然后前往已选登录页并使用同一组凭证登录。\n` +
      `账号填写使用 ${loginData.account.trim()}，设置密码、确认密码和登录密码均使用 ${loginData.password.trim()}。\n` +
      `注册成功断言：${loginData.registration.trim()}。登录成功断言：${loginData.signedIn.trim()}。\n` +
      '本次在已准备好的测试环境中运行，不涉及验证码操作。');
  }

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
      {snapshot && <label className="assistant-field">后续页面
        <Select mode="multiple" aria-label="后续页面" value={additionalPages} maxCount={2} disabled={!!pending}
          placeholder="可选，同一项目下已扫描的页面" options={pageChoices.map(item => ({ value: item.pagePath }))}
          onChange={value => { setAdditionalPages(value); setTurns([]); setSuggestions([]); setInput(''); setError(''); }} />
      </label>}
      {hasPassword && <div className="assistant-context">要测试登录成功吗？请告诉我可用测试账号的变量名、密码的 <code>TEST_SECRET_</code> 变量名，以及登录后可见的标志。实际密码留在本机。</div>}
      {hasVerification && <Alert type="warning" message="页面含验证码。完整成功路径需要可自动化的授权测试环境，或由测试人员完成验证码环节。" />}
      {snapshot && <Button onClick={() => setPrepareLogin(value => !value)}>{prepareLogin ? '收起注册登录条件' : '准备注册后登录'}</Button>}
      {prepareLogin && <section className="assistant-login-prep" aria-label="注册后登录的前置条件">
        <p>先选择注册页为起始快照，把登录页加入后续页面。该账号必须可用于本次新注册。</p>
        <label className="assistant-field">注册渠道<Select aria-label="注册渠道" value={loginData.channel || undefined} placeholder="选择注册渠道"
          options={['手机号', '邮箱', '用户名'].map(value => ({ value }))}
          onChange={channel => setLoginData(data => ({ ...data, channel }))} /></label>
        <label className="assistant-field">账号变量名<Input value={loginData.account} placeholder="TEST_SECRET 注册账号变量名"
          maxLength={62} onChange={event => setLoginData({ ...loginData, account: event.target.value })} /></label>
        <label className="assistant-field">密码变量名<Input value={loginData.password} placeholder="TEST_SECRET 注册密码变量名"
          maxLength={62} onChange={event => setLoginData({ ...loginData, password: event.target.value })} /></label>
        <label className="assistant-field">注册成功标志<Input value={loginData.registration} placeholder="例如，出现注册成功提示或跳转到登录页"
          maxLength={160} onChange={event => setLoginData({ ...loginData, registration: event.target.value })} /></label>
        <label className="assistant-field">登录成功标志<Input value={loginData.signedIn} placeholder="例如，出现账户中心或退出登录"
          maxLength={160} onChange={event => setLoginData({ ...loginData, signedIn: event.target.value })} /></label>
        <Checkbox checked={verificationReady} onChange={event => setVerificationReady(event.target.checked)}>本次授权测试环境无需操作验证码</Checkbox>
        <Button disabled={!loginReady || !!pending} onClick={applyLoginConditions}>填入流程需求</Button>
      </section>}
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
