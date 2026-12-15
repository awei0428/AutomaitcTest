import { useEffect, useState } from 'react';
import { Alert, Button, Form, Input, InputNumber, Select, Space, Switch, message } from 'antd';
import { api, post, put, type MailNotification, type SmtpSettings } from './api';

export default function MailSettings({ isAdmin }: { isAdmin: boolean }) {
  const [messageApi, contextHolder] = message.useMessage();
  const [notification, setNotification] = useState<MailNotification | null>(null);
  const [notifyEmail, setNotifyEmail] = useState('');
  const [autoSend, setAutoSend] = useState(false);
  const [ccAdmin, setCcAdmin] = useState(false);
  const [smtp, setSmtp] = useState<SmtpSettings | null>(null);
  const [smtpForm, setSmtpForm] = useState<SmtpSettings | null>(null);
  const [password, setPassword] = useState('');
  const [testEmail, setTestEmail] = useState('');
  const [busy, setBusy] = useState('');
  const [notice, setNotice] = useState('');

  useEffect(() => {
    api<MailNotification>('/mail-settings').then(data => {
      setNotification(data); setNotifyEmail(data.notifyEmail);
      setAutoSend(data.autoSend); setCcAdmin(data.ccAdmin);
      setTestEmail(data.notifyEmail || data.adminEmail);
    }).catch(cause => setNotice(cause instanceof Error ? cause.message : '邮件设置加载失败'));
    if (isAdmin) {
      api<SmtpSettings>('/mail-settings/smtp').then(data => {
        setSmtp(data); setSmtpForm(data);
      }).catch(() => undefined);
    }
  }, [isAdmin]);

  const saveNotification = async () => {
    setBusy('notification'); setNotice('');
    try {
      const saved = await put<MailNotification>('/mail-settings/notification',
        { notifyEmail, autoSend, ccAdmin });
      setNotification(saved); setNotifyEmail(saved.notifyEmail);
      setAutoSend(saved.autoSend); setCcAdmin(saved.ccAdmin);
      messageApi.success('个人邮件通知已保存');
    } catch (cause) {
      setNotice(cause instanceof Error ? cause.message : '保存失败');
    } finally { setBusy(''); }
  };

  const saveSmtp = async () => {
    if (!smtpForm) return;
    setBusy('smtp'); setNotice('');
    try {
      const saved = await put<SmtpSettings>('/mail-settings/smtp', { ...smtpForm, password });
      setSmtp(saved); setSmtpForm(saved); setPassword('');
      const refreshed = await api<MailNotification>('/mail-settings');
      setNotification(refreshed);
      messageApi.success('SMTP 配置已保存');
    } catch (cause) {
      setNotice(cause instanceof Error ? cause.message : '保存失败');
    } finally { setBusy(''); }
  };

  const sendTest = async () => {
    setBusy('test'); setNotice('');
    try {
      await post('/mail-settings/test', { email: testEmail });
      messageApi.success('测试邮件已提交发送，请检查收件箱');
    } catch (cause) {
      setNotice(cause instanceof Error ? cause.message : '测试邮件发送失败');
    } finally { setBusy(''); }
  };

  return <>
    {contextHolder}    <section className="settings-panel">
      <h2>测试报告邮件</h2>
      <p className="settings-help">测试完成后，可按个人设置把 HTML 测试报告发送到你的邮箱。普通测试人员还可以一键抄送工作空间管理员。</p>
      {notice && <Alert type="error" showIcon message={notice} closable onClose={() => setNotice('')} />}
      <Form layout="vertical">
        <Form.Item label="接收邮箱">
          <Input value={notifyEmail} onChange={event => setNotifyEmail(event.target.value)}
            placeholder="tester@example.com" maxLength={255} autoComplete="email" />
        </Form.Item>
      </Form>
      <div className="setting-row"><div><strong>自动发送测试报告</strong>
        <p>每次测试完成后自动发送；邮件失败不会改变测试结论。</p></div>
        <Switch checked={autoSend} onChange={setAutoSend} /></div>
      <div className="setting-row"><div><strong>抄送管理员</strong>
        <p>管理员接收邮箱：{notification?.adminEmail || '尚未设置'}。发送时自动抄送给管理员。</p></div>
        <Switch checked={ccAdmin} onChange={setCcAdmin} /></div>
      <Space wrap>
        <Button type="primary" loading={busy === 'notification'} onClick={saveNotification}>保存邮件通知</Button>
        <span className={notification?.smtpConfigured ? 'mail-state ready' : 'mail-state'}>
          {notification?.smtpConfigured ? '工作空间 SMTP 已配置' : '管理员尚未完成 SMTP 配置'}
        </span>
      </Space>
    </section>
    {isAdmin && smtpForm && <section className="settings-panel">
      <h2>SMTP 服务（管理员）</h2>
      <p className="settings-help">用于发送测试报告邮件。密码在本机加密保存，不会回显；本地演示环境可把加密方式设为“不加密”。</p>
      <div className="setting-row"><div><strong>启用邮件通知</strong><p>关闭后所有成员都不会收到自动报告。</p></div>
        <Switch checked={smtpForm.enabled} onChange={enabled => setSmtpForm({ ...smtpForm, enabled })} /></div>
      <div className="field-grid">
        <label>SMTP 主机<Input value={smtpForm.host} placeholder="smtp.example.com"
          onChange={event => setSmtpForm({ ...smtpForm, host: event.target.value })} maxLength={255} /></label>
        <label>端口<InputNumber value={smtpForm.port} min={1} max={65535} style={{ width: '100%' }}
          onChange={value => setSmtpForm({ ...smtpForm, port: Number(value) || 587 })} /></label>
        <label>加密方式<Select value={smtpForm.encryption}
          onChange={encryption => setSmtpForm({ ...smtpForm, encryption })}
          options={[{ value: 'STARTTLS', label: 'STARTTLS' }, { value: 'SSL', label: 'SSL' }, { value: 'NONE', label: '不加密（仅本机测试）' }]} /></label>
      </div>
      <div className="field-grid">
        <label>SMTP 用户名<Input value={smtpForm.username} placeholder="留空表示不认证"
          onChange={event => setSmtpForm({ ...smtpForm, username: event.target.value })} maxLength={255} /></label>
        <label>SMTP 密码<Input.Password value={password} autoComplete="new-password"
          placeholder={smtpForm.passwordConfigured ? '已配置，留空则保留' : '未配置'}
          onChange={event => setPassword(event.target.value)} /></label>
        <label>发件人邮箱<Input value={smtpForm.from} placeholder="noreply@example.com"
          onChange={event => setSmtpForm({ ...smtpForm, from: event.target.value })} maxLength={255} /></label>
      </div>
      <Form layout="vertical"><Form.Item label="管理员接收邮箱（用于普通成员一键抄送）">
        <Input value={smtpForm.adminEmail} placeholder="admin@example.com" maxLength={255}
          onChange={event => setSmtpForm({ ...smtpForm, adminEmail: event.target.value })} />
      </Form.Item></Form>
      <Space wrap>
        <Button type="primary" loading={busy === 'smtp'} onClick={saveSmtp}>保存 SMTP 配置</Button>
        <Space.Compact className="setting-input-row">
          <Input value={testEmail} placeholder="测试收件邮箱"
            onChange={event => setTestEmail(event.target.value)} />
          <Button loading={busy === 'test'} disabled={!testEmail.trim()} onClick={sendTest}>发送测试邮件</Button>
        </Space.Compact>
      </Space>
      <p className="settings-help">当前状态：{smtp?.enabled ? '已启用' : '未启用'} · {smtp?.passwordConfigured ? '密码已保存' : '未保存密码'}</p>
    </section>}
  </>;
}
