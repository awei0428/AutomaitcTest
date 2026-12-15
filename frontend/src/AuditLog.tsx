import { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, Button, Empty, Input, Select, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { api, type AuditEntry, type Page, type UserInfo } from './api';

const actionLabels: Record<string, string> = {
  LOGIN: '登录', LOGOUT: '退出', ADMIN_BOOTSTRAP: '初始化管理员',
  WORKSPACE_CREATE: '创建工作空间', WORKSPACE_SWITCH: '切换工作空间',
  MEMBER_CREATE: '添加成员', MEMBER_ROLE_UPDATE: '调整成员权限', MEMBER_PASSWORD_RESET: '重置成员密码',
  MCP_TOKEN_ROTATE: '轮换 MCP 令牌', MCP_TOKEN_REVOKE: '撤销 MCP 令牌',
  PROJECT_CREATE: '新建项目', PROJECT_UPDATE: '修改项目', PROJECT_ARCHIVE: '归档项目',
  PAGE_SCAN: '扫描页面',
  CASE_CREATE: '新建用例', CASE_IMPORT: '导入用例', CASE_GENERATE: '生成用例',
  CASE_UPDATE: '修改用例', CASE_APPROVE: '审核用例', CASE_ARCHIVE: '归档用例',
  CASE_DELETE: '删除用例', CASE_DELETE_BATCH: '批量删除用例',
  RUN_START: '启动测试', RUN_FINISH: '完成测试', RUN_STOP: '停止测试', RUN_CANCELLED: '取消测试',
  RUN_REJECTED: '任务排队失败', RUN_BROWSER_KEEP: '保留失败现场', RUN_BROWSER_CLOSE: '关闭失败现场',
  SETTINGS_UPDATE: '更新模型设置', ALLOWLIST_ADD: '加入白名单', ALLOWLIST_REMOVE: '移出白名单',
  MAIL_SMTP_UPDATE: '更新 SMTP 配置', MAIL_SMTP_TEST: '发送 SMTP 测试邮件',
  MAIL_NOTIFICATION_UPDATE: '更新邮件通知', REPORT_MAIL_SENT: '测试报告邮件已发送',
  REPORT_MAIL_FAILED: '测试报告邮件失败',
};

function color(action: string) {
  if (action.includes('DELETE') || action.includes('FAILED') || action.includes('REJECTED')) return 'error';
  if (action.includes('CREATE') || action.includes('ADD')) return 'success';
  if (action.startsWith('RUN')) return 'processing';
  if (action.startsWith('MAIL')) return 'purple';
  return 'default';
}

function when(value: string) { return new Date(value).toLocaleString('zh-CN', { hour12: false }); }

export default function AuditLog({ isAdmin }: { isAdmin: boolean }) {
  const [items, setItems] = useState<AuditEntry[]>([]);
  const [page, setPage] = useState(1);
  const [total, setTotal] = useState(0);
  const [users, setUsers] = useState<UserInfo[]>([]);
  const [actions, setActions] = useState<string[]>([]);
  const [userId, setUserId] = useState<string | undefined>();
  const [action, setAction] = useState<string | undefined>();
  const [pendingKeyword, setPendingKeyword] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const filters = useRef({ userId: undefined as string | undefined, action: undefined as string | undefined, keyword: '' });
  filters.current = { userId, action, keyword: pendingKeyword };

  const load = useCallback(async (nextPage = 1, override?: {
    userId?: string; action?: string; keyword?: string;
  }) => {
    if (!isAdmin) return;
    setLoading(true); setError('');
    try {
      const active = override ?? filters.current;
      const query = new URLSearchParams({ page: String(nextPage), size: '20' });
      if (active.userId) query.set('userId', active.userId);
      if (active.action) query.set('action', active.action);
      if (active.keyword) query.set('keyword', active.keyword);
      const data = await api<Page<AuditEntry>>(`/audit-logs?${query.toString()}`);
      setItems(data.items); setPage(data.page); setTotal(data.total);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '操作日志加载失败');
    } finally {
      setLoading(false);
    }
  }, [isAdmin]);

  useEffect(() => {
    if (!isAdmin) return;
    void load(1);
    api<UserInfo[]>('/auth/users').then(setUsers).catch(() => undefined);
    api<string[]>('/audit-logs/actions')
      .then(value => setActions(value)).catch(() => undefined);
  }, [isAdmin, load]);

  const columns: ColumnsType<AuditEntry> = [
    { title: '时间', dataIndex: 'createdAt', width: 180, render: when },
    { title: '账号', dataIndex: 'username', width: 130 },
    { title: '操作', dataIndex: 'action', width: 150,
      render: value => <Tag color={color(String(value))}>{actionLabels[String(value)] ?? value}</Tag> },
    { title: '对象', width: 130, render: (_, item) => item.targetType
      ? <span className="mono">{item.targetType}{item.targetId ? ` #${item.targetId}` : ''}</span> : '—' },
    { title: '详情', dataIndex: 'summary' },
    { title: '来源 IP', dataIndex: 'ip', width: 140, render: value => <span className="mono">{value || '—'}</span> },
  ];

  if (!isAdmin) return <Empty description="仅工作空间管理员可以查看操作日志" />;

  return <>
    <div className="page-heading"><div><h1>操作日志</h1>
      <p>记录当前工作空间成员的项目、用例、执行、设置和邮件操作，共 {total} 条。</p></div>
      <Button onClick={() => void load(page)} loading={loading}>刷新</Button></div>
    {error && <Alert type="error" showIcon message={error} />}
    <section className="filter-bar">
      <Select allowClear placeholder="按成员筛选" style={{ width: 170 }} value={userId}
        onChange={value => { setUserId(value); void load(1, { userId: value, action, keyword: pendingKeyword }); }}
        options={users.map(item => ({ value: item.id, label: item.username }))} />
      <Select allowClear placeholder="按操作筛选" style={{ width: 190 }} value={action}
        onChange={value => { setAction(value); void load(1, { userId, action: value, keyword: pendingKeyword }); }}
        options={actions.map(value => ({ value, label: actionLabels[value] ?? value }))} />
      <Space.Compact style={{ flex: 1, minWidth: 240 }}>
        <Input value={pendingKeyword} placeholder="搜索账号、详情或对象编号" allowClear
          onChange={event => setPendingKeyword(event.target.value)}
          onPressEnter={() => void load(1)} />
        <Button onClick={() => void load(1)}>查询</Button>
      </Space.Compact>
    </section>
    <Table className="data-table" rowKey="id" columns={columns} dataSource={items} loading={loading}
      pagination={{ current: page, pageSize: 20, total, showSizeChanger: false,
        onChange: next => void load(next) }}
      scroll={{ x: 980 }} locale={{ emptyText: '尚无操作日志' }} />
  </>;
}
