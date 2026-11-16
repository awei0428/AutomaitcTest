import { useEffect, useState } from 'react';
import { Alert, Card, Layout, Space, Spin, Typography } from 'antd';

type Health = { status: string };

export default function App() {
  const [health, setHealth] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    fetch('/api/v1/health', { signal: controller.signal })
      .then(async (response) => {
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        return (await response.json()) as Health;
      })
      .then((data) => setHealth(data.status))
      .catch((reason: unknown) => {
        if (!controller.signal.aborted) setError(String(reason));
      });
    return () => controller.abort();
  }, []);

  return (
    <Layout className="app-layout">
      <Layout.Header className="app-header">Web 智能自动化测试平台</Layout.Header>
      <Layout.Content className="app-content">
        <Card title="基础工程状态">
          <Space direction="vertical" size="middle">
            <Typography.Text>阶段二：前后端工程与联通检查</Typography.Text>
            {error ? (
              <Alert type="error" message="后端连接失败" description={error} showIcon />
            ) : health ? (
              <Alert type="success" message={`后端状态：${health}`} showIcon />
            ) : (
              <Spin tip="正在检查后端连接" />
            )}
          </Space>
        </Card>
      </Layout.Content>
    </Layout>
  );
}
