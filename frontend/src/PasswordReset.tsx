import { useEffect, useState } from 'react';
import { Alert, Button, Input, Modal, Space } from 'antd';
import { post } from './api';

type Props = { open: boolean; onClose: () => void };

export default function PasswordReset({ open, onClose }: Props) {
  const [step, setStep] = useState<'email' | 'code' | 'done'>('email');
  const [email, setEmail] = useState('');
  const [code, setCode] = useState('');
  const [password, setPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const [cooldown, setCooldown] = useState(0);

  useEffect(() => {
    if (!open) return;
    setStep('email'); setEmail(''); setCode(''); setPassword(''); setConfirmation('');
    setError(''); setNotice(''); setBusy(false); setCooldown(0);
  }, [open]);

  useEffect(() => {
    if (cooldown <= 0) return;
    const timer = window.setTimeout(() => setCooldown(value => value - 1), 1000);
    return () => window.clearTimeout(timer);
  }, [cooldown]);

  const emailValid = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());

  async function requestCode() {
    setBusy(true); setError('');
    try {
      await post('/auth/password-reset/request', { email: email.trim() });
      setStep('code');
      setNotice('如果该邮箱已绑定账号，验证码已发送，10 分钟内有效。请检查收件箱与垃圾邮件。');
      setCooldown(60);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '验证码发送失败，请稍后重试');
    } finally { setBusy(false); }
  }

  async function confirmReset() {
    setError('');
    if (!/^\d{6}$/.test(code.trim())) { setError('请输入 6 位数字验证码'); return; }
    if (password.length < 10) { setError('新密码至少 10 位'); return; }
    if (password !== confirmation) { setError('两次输入的新密码不一致'); return; }
    setBusy(true);
    try {
      await post('/auth/password-reset/confirm', {
        email: email.trim(), code: code.trim(), newPassword: password,
      });
      setStep('done'); setNotice('');
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '密码重置失败，请稍后重试');
    } finally { setBusy(false); }
  }

  return (
    <Modal
      title="找回密码"
      open={open}
      onCancel={busy ? undefined : onClose}
      footer={null}
      destroyOnHidden
    >
      {error && <Alert type="error" showIcon message={error} className="auth-error" />}
      {notice && <Alert type="info" showIcon message={notice} style={{ marginBottom: 16 }} />}

      {step === 'email' && <>
        <p className="auth-help">填写账号已绑定的邮箱，我们会发送 6 位验证码。邮箱不能公开验证，请确认输入正确。</p>
        <label className="auth-field">
          <span>邮箱</span>
          <Input
            aria-label="找回密码邮箱"
            value={email}
            onChange={event => setEmail(event.target.value)}
            placeholder="name@example.com"
            autoComplete="email"
            onPressEnter={() => emailValid && !busy && void requestCode()}
          />
        </label>
        <Button type="primary" block loading={busy} disabled={!emailValid} onClick={() => void requestCode()}>
          发送验证码
        </Button>
        <Button type="link" block onClick={onClose}>返回登录</Button>
      </>}

      {step === 'code' && <>
        <p className="auth-help">验证码已发送到 <strong>{email.trim()}</strong>。密码重置成功后，原有登录会话和 MCP 令牌会全部失效。</p>
        <label className="auth-field">
          <span>验证码</span>
          <Input
            aria-label="邮箱验证码"
            value={code}
            onChange={event => setCode(event.target.value.replace(/\D/g, '').slice(0, 6))}
            placeholder="6 位数字"
            inputMode="numeric"
            maxLength={6}
          />
        </label>
        <label className="auth-field">
          <span>新密码</span>
          <Input.Password
            aria-label="新密码"
            value={password}
            onChange={event => setPassword(event.target.value)}
            placeholder="至少 10 位"
            autoComplete="new-password"
          />
        </label>
        <label className="auth-field">
          <span>确认新密码</span>
          <Input.Password
            aria-label="确认新密码"
            value={confirmation}
            onChange={event => setConfirmation(event.target.value)}
            placeholder="再次输入新密码"
            autoComplete="new-password"
          />
        </label>
        <Space direction="vertical" style={{ width: '100%' }}>
          <Button type="primary" block loading={busy} onClick={() => void confirmReset()}>重置密码</Button>
          <Space style={{ width: '100%', justifyContent: 'space-between' }}>
            <Button type="link" style={{ padding: 0 }} disabled={cooldown > 0 || busy}
              onClick={() => void requestCode()}>
              {cooldown > 0 ? `${cooldown} 秒后可重新发送` : '重新发送验证码'}
            </Button>
            <Button type="link" style={{ padding: 0 }} onClick={() => { setStep('email'); setError(''); setNotice(''); }}>
              更换邮箱
            </Button>
          </Space>
        </Space>
      </>}

      {step === 'done' && <>
        <Alert type="success" showIcon message="密码已重置" style={{ marginBottom: 16 }}
          description="请使用新密码登录。如果这不是你本人的操作，请立即联系管理员。" />
        <Button type="primary" block onClick={onClose}>返回登录</Button>
      </>}
    </Modal>
  );
}
