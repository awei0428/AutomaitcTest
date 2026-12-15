import { useEffect, useState } from 'react';
import { Alert, Button, Progress, Space, Tag } from 'antd';
import { api, post, type Run, type RunProgress } from './api';
import { actionLabels } from './StepEditor';

const labels: Record<string, string> = {
  QUEUED: '排队中', RUNNING: '执行中', PASSED: '通过', FAILED: '失败', CANCELLED: '已停止',
};

export default function RunMonitor({ runId, onReport, onClose }: {
  runId: string;
  onReport: (run: Run) => void;
  onClose: () => void;
}) {
  const [data, setData] = useState<RunProgress | null>(null);
  const [error, setError] = useState('');
  const [stopping, setStopping] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    let timer: number | undefined;
    async function refresh() {
      let finished = false;
      try {
        const result = await api<RunProgress>(`/runs/${runId}/progress`, { signal: controller.signal });
        if (controller.signal.aborted) return;
        setData(result);
        setError('');
        finished = !!result.run.finishedAt && !result.browserOpen;
      } catch (cause) {
        if (!controller.signal.aborted) setError(cause instanceof Error ? cause.message : '无法获取执行进度');
      }
      if (!finished && !controller.signal.aborted) timer = window.setTimeout(refresh, 600);
    }
    void refresh();
    return () => { controller.abort(); window.clearTimeout(timer); };
  }, [runId]);

  async function stop() {
    setStopping(true);
    try {
      const result = await post<RunProgress>(`/runs/${runId}/stop`);
      setData(result);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '停止请求失败');
    } finally {
      setStopping(false);
    }
  }

  const run = data?.run;
  const browserOpen = !!data?.browserOpen;
  const finished = !!run?.finishedAt && !browserOpen;
  const percent = run?.totalSteps ? Math.round(100 * (data?.steps.length ?? 0) / run.totalSteps) : 0;
  const current = data?.currentStep;
  const note = browserOpen ? '测试失败，浏览器窗口保留在失败现场，可查看页面后手动关闭。'
    : data?.stopping ? '等待当前浏览器操作结束后停止。'
    : current ? `第 ${current.number} 步 / 共 ${run?.totalSteps} 步 · ${actionLabels[current.action] || current.action}`
      : run?.status === 'RUNNING' ? '正在准备浏览器或更新执行结果。' : '';

  return <section className="run-monitor" aria-label="执行进度">
    <div className="section-heading">
      <div><h2>任务 #{runId}</h2><p>{run ? (run.visibleBrowser ? '可见浏览器' : '后台浏览器') : '正在读取任务'}</p></div>
      <Space wrap>
        {run && <Tag color={browserOpen ? 'warning' : undefined}>{browserOpen ? '失败现场保留中' : data?.stopping ? '正在停止' : labels[run.status]}</Tag>}
        {run && ((!finished && !browserOpen) || browserOpen) && <Button danger loading={stopping} disabled={data?.stopping} onClick={() => void stop()}>{browserOpen ? '关闭浏览器' : '停止任务'}</Button>}
        {run && finished && <Button onClick={() => onReport(run)}>打开报告</Button>}
        <Button type="text" onClick={onClose}>收起</Button>
      </Space>
    </div>
    <Progress percent={percent} status={run?.status === 'FAILED' ? 'exception' : 'normal'} showInfo={false} />
    <div className="run-monitor-current" aria-live="polite">{note || (run ? `${data?.steps.length ?? 0} / ${run.totalSteps} 步已记录` : '')}</div>
    {browserOpen && <Alert type="warning" showIcon message={`浏览器窗口保持失败页面，约 ${data?.keepOpenSecondsLeft ?? 0} 秒后自动关闭。`} />}
    {error && <Alert type="error" showIcon message={error} />}
    {run?.failureReason && <Alert type="error" message={run.failureReason} />}
    {!!data?.steps.length && <ol className="run-monitor-steps">
      {data.steps.map(step => <li key={step.stepIndex}>
        <span>{step.stepIndex}. {actionLabels[step.action] || step.action}</span>
        <span>{labels[step.status]} · {step.durationMs} ms</span>
      </li>)}
    </ol>}
  </section>;
}
