import { Button, Input, Select } from 'antd';
import type { Snapshot, Step } from './api';

export type StepDraft = { action: string; targetElementId: string; parameter: string; expectedKind: string; expectedValue: string; match: string };
export const actionLabels: Record<string, string> = { goto: '访问页面', click: '点击', fill: '填写', clear: '清空', selectOption: '选择选项', check: '勾选', uncheck: '取消勾选', assertText: '验证文本', assertVisible: '验证可见', assertUrlContains: '验证 URL', waitForVisible: '等待可见' };
const expectedLabels: Record<string, string> = { none: '仅执行操作', urlContains: 'URL 包含文本', textVisible: '页面显示文本', elementVisible: '元素可见', fieldValue: '输入值一致', checked: '已勾选', unchecked: '未勾选' };
const expectedOptions: Record<string, string[]> = {
  goto: ['urlContains', 'none'], click: ['none', 'textVisible', 'urlContains', 'elementVisible'],
  fill: ['fieldValue', 'none'], clear: ['fieldValue', 'none'], selectOption: ['fieldValue', 'none'],
  check: ['checked'], uncheck: ['unchecked'], assertText: ['textVisible'], assertVisible: ['elementVisible'],
  assertUrlContains: ['urlContains'], waitForVisible: ['elementVisible'],
};
const isReference = (value: string) => /^(TEST_SECRET_|RUN_INPUT_)/.test(value);
export function freshStep(action = 'click'): StepDraft {
  return { action, targetElementId: '', parameter: '', expectedKind: expectedOptions[action][0], expectedValue: '', match: 'contains' };
}
export function toStep(row: StepDraft): Step {
  let params: Record<string, string | number> = {};
  if (row.action === 'goto') params = { path: row.parameter };
  if (row.action === 'fill') params = isReference(row.parameter) ? { secretRef: row.parameter } : { value: row.parameter };
  if (row.action === 'selectOption' || row.action === 'assertUrlContains') params = { value: row.parameter };
  if (row.action === 'assertText') params = { value: row.parameter, match: row.match };
  if (row.action === 'waitForVisible' && row.parameter) params = { timeoutMs: Number(row.parameter) };
  const expected: Record<string, string> = { kind: row.expectedKind };
  if (row.expectedKind === 'elementVisible') expected.elementId = row.expectedValue || row.targetElementId;
  if (row.expectedKind === 'textVisible') expected.value = row.action === 'assertText' ? row.parameter : row.expectedValue;
  if (row.expectedKind === 'urlContains') expected.value = ['assertUrlContains', 'goto'].includes(row.action) && !row.expectedValue ? row.parameter : row.expectedValue;
  if (row.expectedKind === 'fieldValue') {
    const value = row.expectedValue || (row.action === 'clear' ? '' : row.parameter);
    if (isReference(value)) expected.secretRef = value; else expected.value = value;
  }
  return { action: row.action, targetElementId: row.targetElementId || null, params, expected };
}
export function fromStep(step: Step): StepDraft {
  const params = step.params;
  return { action: step.action, targetElementId: step.targetElementId ?? '',
    parameter: String(params.path ?? params.secretRef ?? params.value ?? params.timeoutMs ?? ''),
    expectedKind: step.expected.kind, expectedValue: step.expected.elementId ?? step.expected.secretRef ?? step.expected.value ?? '',
    match: String(params.match ?? 'contains') };
}

export function StepEditor({ rows, snapshot, onChange }: { rows: StepDraft[]; snapshot: Snapshot; onChange: (rows: StepDraft[]) => void }) {
  const elements = snapshot.elements.filter(item => item.locatorCandidates.some(candidate => candidate.verifiedUnique));
  const elementOptions = elements.map(item => ({
    value: item.elementId,
    label: `${item.elementId} · ${item.label || item.text || item.name || item.tagName}${item.pagePath ? ` · ${item.pagePath}` : ''}`,
  }));
  const update = (index: number, patch: Partial<StepDraft>) => onChange(rows.map((row, at) => at === index ? { ...row, ...patch } : row));
  return <>
    <div className="editor-steps-heading"><h3>执行步骤</h3><Button onClick={() => onChange([...rows, freshStep()])}>添加步骤</Button></div>
    {rows.map((row, index) => <div className="step-editor" key={index}>
      <div className="step-number">{String(index + 1).padStart(2, '0')}</div><div className="step-fields">
        <div className="field-grid"><label>动作<Select value={row.action} options={Object.entries(actionLabels).map(([value, label]) => ({ value, label }))} onChange={action => update(index, { action, expectedKind: expectedOptions[action][0], parameter: '', targetElementId: '', expectedValue: '' })} /></label>
          <label>目标元素<Select value={row.targetElementId || undefined} placeholder="页面级动作无需选择" allowClear onChange={value => update(index, { targetElementId: value || '' })} disabled={['goto', 'assertUrlContains'].includes(row.action)} options={elementOptions} showSearch optionFilterProp="label" /></label></div>
        {['goto', 'fill', 'selectOption', 'assertText', 'assertUrlContains', 'waitForVisible'].includes(row.action) && <label>{({ goto: '页面路径', fill: '输入值或运行时数据引用', selectOption: '选项值', assertText: '待验证文本', assertUrlContains: 'URL 片段', waitForVisible: '超时毫秒（可选）' } as Record<string, string>)[row.action]}{row.action === 'selectOption'
          ? <Select value={row.parameter || undefined} placeholder="先选择目标下拉框" onChange={value => update(index, { parameter: value })} options={elements.find(item => item.elementId === row.targetElementId)?.options.filter(option => option.value != null).map(option => ({ value: option.value, label: `${option.label} (${option.value})` })) ?? []} />
          : <Input value={row.parameter} onChange={event => update(index, { parameter: event.target.value })} placeholder={row.action === 'goto' ? '/login' : undefined} />}</label>}
        <div className="field-grid"><label>预期结果<Select value={row.expectedKind} onChange={expectedKind => update(index, { expectedKind, expectedValue: '' })} options={expectedOptions[row.action].map(value => ({ value, label: expectedLabels[value] }))} /></label>
          {['urlContains', 'textVisible', 'fieldValue', 'elementVisible'].includes(row.expectedKind) && <label>预期值{row.expectedKind === 'elementVisible' ? <Select value={row.expectedValue || undefined} placeholder="默认目标元素" allowClear onChange={value => update(index, { expectedValue: value || '' })} options={elementOptions} /> : <Input value={row.expectedValue} onChange={event => update(index, { expectedValue: event.target.value })} placeholder="与操作参数相同时可留空" />}</label>}</div>
        {row.action === 'assertText' && <label>匹配方式<Select value={row.match} onChange={match => update(index, { match })} options={[{ value: 'contains', label: '包含' }, { value: 'exact', label: '完全一致' }]} /></label>}
      </div><Button type="text" danger disabled={rows.length === 1} onClick={() => onChange(rows.filter((_, at) => at !== index))}>移除</Button>
    </div>)}
  </>;
}
