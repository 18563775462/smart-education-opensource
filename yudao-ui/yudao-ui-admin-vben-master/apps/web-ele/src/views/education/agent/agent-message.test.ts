import { expect, it } from 'vitest';

import { splitAgentMessage } from './agent-message';

it.each([
  '已生成 5 道应用题。如果需要，我可以补充完整解题过程。',
  '本次没有取到可用的业务数据。请稍后重试。',
  '已生成待确认的试卷草案，请确认后保存。',
  '整式加减 5 课时已安排。需要继续配当堂练习题吗？',
])('普通回复和草案确认不展示历史选项标记', (text) => {
  const marker =
    '<!--edu-agent-options:["查看班级列表","查看最近一次考试"]-->';
  expect(splitAgentMessage(`${text}\n\n${marker}`)).toEqual({
    charts: [],
    options: [],
    text,
  });
});

it('保留教学计划范围的真实选择', () => {
  const text = '为了给你准确结果，我还需要确认一下：请问要生成哪种范围的教学计划？';
  const marker = '<!--edu-agent-options:["七年级1班数学学期教学计划","七年级1班数学周教学计划"]-->';
  expect(splitAgentMessage(`${text}\n\n${marker}`).options).toEqual([
    '七年级1班数学学期教学计划',
    '七年级1班数学周教学计划',
  ]);
});

it.each([
  '未入库：请选择一个可写题库。',
  '这 5 道题要加入哪个题库？\n\n本次只列出了当前有权限的题库。',
  '请确认要使用哪个题库。',
])('正文要求选择时保留候选按钮', (text) => {
  const marker = '<!--edu-agent-options:["基础练习题库","期末复习题库"]-->';
  expect(splitAgentMessage(`${text}\n\n${marker}`).options).toEqual([
    '基础练习题库',
    '期末复习题库',
  ]);
});
