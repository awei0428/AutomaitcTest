import { useEffect, useState } from 'react';
import { Alert, Button, ConfigProvider, Form, Input, Spin, theme } from 'antd';
import { api, post, type AuthStatus } from './api';
import App from './App';
import PasswordReset from './PasswordReset';

export default function AuthGate() {
  const [session, setSession] = useState<AuthStatus | null>(null);
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [workspaceName, setWorkspaceName] = useState('我的工作空间');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [resetOpen, setResetOpen] = useState(false);
  const refresh = () => api<AuthStatus>('/auth/status').then(setSession).catch(() => setError('无法连接后端服务'));
  useEffect(() => {
    void refresh();
    const expired = () => { void refresh(); };
    window.addEventListener('webtest-auth-expired', expired);
    return () => window.removeEventListener('webtest-auth-expired', expired);
  }, []);
  const submit = async () => {
    setBusy(true); setError('');
    try {
      const result = await post<AuthStatus>(session?.setupRequired ? '/auth/bootstrap' : '/auth/login',
        { username, password, workspaceName });
      setSession(result); setPassword('');
    } catch (cause) { setError(cause instanceof Error ? cause.message : '登录失败'); }
    finally { setBusy(false); }
  };
  if (session?.user) return <App key={session.user.workspaceId} session={session} refreshSession={refresh} />;
  return <ConfigProvider theme={{ algorithm: theme.darkAlgorithm, token: {
    colorPrimary: '#a995eb', colorBgBase: '#18191d', borderRadius: 6,
    fontFamily: '"Inter", "Noto Sans SC", "Microsoft YaHei", sans-serif' } }}>
    <div className="auth-page"><div className="auth-brand"><span className="brand-mark">W<span className="brand-mark-dot">.</span></span><span>WebTest<small>自动化测试工作台</small></span></div>
      <div className="auth-card"><div className="auth-overline">WEB TEST WORKSPACE</div>
        <h1>{session?.setupRequired ? '建立工作空间' : '进入工作空间'}</h1>
        <p>{session?.setupRequired ? '首次使用时创建管理员。之后由管理员添加团队成员。' : '登录后继续管理项目、运行测试和查看报告。'}</p>
        {error && <Alert type="error" showIcon message={error} className="auth-error" />}
        {session === null ? <div className="auth-loading"><Spin /><span>正在连接工作台…</span></div> :
          <Form layout="vertical" onFinish={submit}>
            {session.setupRequired && <Form.Item label="工作空间名称" required><Input value={workspaceName} onChange={event => setWorkspaceName(event.target.value)} maxLength={100} /></Form.Item>}
            <Form.Item label="用户名" required><Input autoComplete="username" value={username} onChange={event => setUsername(event.target.value)} placeholder="3–80 位字母或数字" /></Form.Item>
            <Form.Item label="密码" required><Input.Password autoComplete={session.setupRequired ? 'new-password' : 'current-password'} value={password} onChange={event => setPassword(event.target.value)} placeholder={session.setupRequired ? '至少 10 位' : '输入密码'} /></Form.Item>
            <Button htmlType="submit" type="primary" block size="large" loading={busy}>{session.setupRequired ? '创建管理员并进入' : '登录'}</Button>
            {!session.setupRequired && <Button type="link" className="auth-forgot" onClick={() => setResetOpen(true)}>忘记密码？</Button>}
          </Form>}
        <div className="auth-foot">本地部署 · Chromium 执行 · 工作空间数据隔离</div>
      </div>
    </div>
    <PasswordReset open={resetOpen} onClose={() => setResetOpen(false)} />
  </ConfigProvider>;
}
