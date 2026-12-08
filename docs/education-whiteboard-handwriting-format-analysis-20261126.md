# 教学白板手写识别与数据格式实测

## 五科笔迹的识别结果

在 Chrome 中加载工作区的白板编辑器，用画笔分别写下规整和潦草两版。潦草版用了较紧的字距、倾斜的笔画、偏移的基线，英文加了连笔。每页在框外另写一笔，再用鼠标拖框、点击对应学科按钮。十份截图均通过选中笔画数校验，框外笔画均被排除。图片来自实际画布，笔迹由测试脚本绘制。白板元数据、Java 网关和保存使用本地测试数据，OCR 调用真实飞桨托管服务。[浏览器框选记录](../outputs/whiteboard-subject-handwriting-20261125/browser-selections.json)

| 学科与按钮 | 原文 | 规整版 | 潦草版 |
| --- | --- | --- | --- |
| 数学 · 生成函数图 | y=x²+1 | 读对 | 读对。Java 规范化得到 `x^(2)+1`，前端画出 1 条曲线。 |
| 物理 · 公式分析 | U=IR | 读对 | 读对。飞桨返回 `## U=IR`，块标签为 `paragraph_title`。 |
| 化学 · 方程式分析 | 2H₂+O₂→2H₂O | OCR 读对，Agent 解析 LaTeX 箭头失败 | 返回 `2+k+0.2 → 2+60`，元素符号和下标已丢失，配平校验拒绝。 |
| 英语 · 英汉翻译 | water | 队列满，未取得文字 | 返回 `Noter`。飞桨行分数约 0.714。 |
| 语文 · 课文讲解 | 山高水长 | 队列满，未取得文字 | 返回“山高水”，漏“长”。飞桨行分数约 0.995。 |

正常白板调用设有 35 秒总时限，本轮也遇到了连接中断、超时和供应商队列满。表中记录取得的文本，含部分样本按相同模型与选项进行的独立复测。加长诊断等待只用于取回结果。请求失败和字词识别错误分别统计。每科一条内容、两种写法，只用于定位故障。[正常调用记录](../outputs/whiteboard-subject-handwriting-20261125/ocr-results.json)、[供应商原始字段摘录](../outputs/whiteboard-subject-handwriting-20261125/format-evidence.json)、[规整文字对照](../outputs/whiteboard-subject-handwriting-20261125/regular-text-raw.json)

## 飞桨官网与白板实际读取的格式

飞桨官方将文档解析描述为结构化 JSON 和 Markdown 输出。通用 OCR 保留逐行文字及识别分数。文档解析还能给出标题、段落、公式等版面块。官网预览中排成上下标的公式，在本项目实际下载的数据里可以是一段带数学定界符的 LaTeX 字符串。官方 CLI 还提供整理后的 `markdownText` 等字段，项目直接使用托管 HTTP 结果。[百度飞桨产品页](https://ai.baidu.com/tech/paddleocr)、[通用 OCR 字段](https://www.paddleocr.ai/main/version3.x/pipeline_usage/OCR.html)、[PaddleOCR-VL 字段](https://www.paddleocr.ai/latest/version3.x/pipeline_usage/PaddleOCR-VL.html)、[官方 CLI 输出](https://www.paddleocr.ai/main/version3.x/inference_deployment/serving/paddleocr_official_api/cli.html)

| 边界 | 实际传输与字段 | 本次看到的内容 |
| --- | --- | --- |
| 白板 → Java 附件服务 | 浏览器把选区导出为白底 PNG，以 multipart 表单字段 `file` 上传，取得附件 ID。 | 数学潦草版是 698 × 376 像素，含 11 笔。 |
| 白板 → Python Agent | 向 `/api/v2/education-agent/whiteboard/recognize-selection` 发 JSON，含 `whiteboardId`、`pageNo`、`elementIds`、`imageAttachmentId`、`targetAction`。Agent 向 Java 核验选区和权限，再取附件字节。 | 数学传 `MATH_FUNCTION_GRAPH`，化学传 `CHEMISTRY_EQUATION_ANALYZE`。 |
| Agent → 飞桨 | 项目用 `multipart/form-data` 提交文件、`model`、序列化的 `optionalPayload`。数学作图、物理公式、化学方程式默认走 PaddleOCR-VL-1.6 版面解析。本次英语和语文走 PP-OCRv6。 | 提交返回 `data.jobId`。项目轮询任务，完成后从 `data.resultUrl.jsonUrl` 下载 JSONL，按行解析 JSON 对象。 |
| 飞桨 → Agent，通用文字 | `result.ocrResults[].prunedResult` 下有 `rec_texts`、`rec_scores`、`rec_boxes` 等。 | 中文回包的 `rec_texts` 为 `["山高水"]`，`rec_scores` 为 `[0.9951204657554626]`。高行分数与原文漏字可以同时出现。 |
| 飞桨 → Agent，文档解析 | `result.layoutParsingResults[].markdown.text` 是 Markdown。该页的 `prunedResult.parsing_res_list[]` 含 `block_label`、`block_content`、`block_bbox`、`block_order`。 | 数学返回 `##  $ y=x^{2}+1 $`。类别为 `paragraph_title`，块框为截图像素坐标 `[31,39,663,338]`。 |
| Agent 适配与输出 | 内部用 `OCRResult.text` 和 `pages`。对外使用 `recognizedText`，并在 `generatedSpec` 里放 `elementType: "ocr-result"`、`ocrPages`、模型名和来源。页内统一为 `pageNo`、`markdown`、`blocks`。 | 版面块转为 `label/content/bbox/order`。通用 OCR 使用 `rec_texts` 合成文本块，当前适配没有把逐行分数和框带入这些块。OCR 回写 `confidence: null`、`confidenceAvailable: false`。 |

每张选区图中的 `ocrPages[].pageNo` 是识别文件内部页号。外层请求的 `pageNo` 是白板页号。图示分析的 `annotations[].x/y` 又是相对选区的 0～1 坐标，显示时才映射回画布。三个位置字段各有坐标或页号基准。[飞桨 HTTP 适配](../agent-v2/src/education_agent_v2/paddle_api.py)、[OCR 页和块转换](../agent-v2/src/education_agent_v2/ocr.py)、[Agent 识别与视觉动作](../agent-v2/src/education_agent_v2/whiteboard.py)

## Java 接收什么以及什么时候真正作图

| Java 入口 | 接收的 JSON | 职责 |
| --- | --- | --- |
| `POST /education/whiteboard/intelligence/prepare` | `whiteboardId`、`pageNo`、`elementIds`、`action`，按动作可带 `targetAction` 或 `confirmedText`。元素列表需有 1～100 项。 | 从已保存的页内容核对选区、权限和学科，为 Agent 提供可信上下文。 |
| `POST /education/whiteboard/intelligence/complete` | 选区身份、`action`、`capability`、`recognizedText`、`generatedSpec`，以及知识点 ID、引用 ID 和可空的 `confidence`。其中 `generatedSpec` 是 JSON 对象。 | 接收并记录 OCR 或学科生成的结构化结果。OCR 完成并不表示函数已经可绘制。 |
| `POST /education/whiteboard/intelligence/execute` | 当前用于数学作图。选区身份之外，关键字段是 `action: "MATH_FUNCTION_GRAPH"` 和字符串 `confirmedText`。 | Java 对有限的数学语法做规范化，返回含 `elementType: "function-graph"`、`expression`、`domain`、`range` 等字段的 `generatedSpec`。浏览器据此计算点列和曲线。 |
| `PUT /education/whiteboard/content` | `whiteboardId`、当前页和 `pages[]`。其中 `pages[].contentJson` 是序列化后的元素数组字符串。 | 浏览器先把生成组件加入当前页，再通过内容保存接口持久化。源笔迹和生成组件各有自己的 ID。 |

前端挑选下游输入时，若 OCR 原文未经修改且存在 `formulaBlocks`，便把公式块拼成 `confirmedText`。否则沿用识别原文或教师校正文。Agent 只把 `formula`、`display_formula` 两类标签收入 `formulaBlocks`。本次被标成标题的数学式经原文回退仍能作图。混合内容则可能只传公式块，漏掉文字条件。Java 接口用 `CommonResult.data` 封装结果，Agent 网关取出 `data` 后使用。[Java 控制器](../yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/controller/admin/EduWhiteboardController.java)、[Java 作图与处理结果](../yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduWhiteboardIntelligenceService.java)、[编辑器选择输入与保存](../yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/views/edu/teaching/whiteboard/editor.vue)

数学、化学、英语、语文各保存了一条字段对照，依次给出浏览器请求、Agent 的 Java 预检请求、飞桨回包摘录、Agent 回写 Java 的 JSON 和编辑器后续提交的 `confirmedText`。回写数据由当前 Agent 方法重放真实 OCR 结果得到，Java 网关使用测试替身。[四条完整对照](../outputs/whiteboard-subject-handwriting-20261125/field-flow-examples.json)

学科讲解还有一次模型调用。文本动作从 Java 的预检结果取原文，与学科、年级、学期和检索证据一起交给模型，解析返回 JSON 中的 `title`、`content`、`keyPoints` 及学科字段。化学的守恒和系数由确定性程序核验，物理可保留原式。视觉动作把 `attachmentIds` 传给支持视觉的模型，要求返回文字说明与可定位的 `annotations`。最终用 `generatedSpec.elementType` 指定卡片类型，例如 `parallel-text`、`physics-circuit-card`。这些字段用于显示卡片，还不构成可运行的电路模型。[文本与视觉结果规范](../agent-v2/src/education_agent_v2/whiteboard.py)

## 三个可以复现的格式断点

1. **数学式读对，作图格式仍可能失败。** 本次 `##  $ y=x^{2}+1 $` 经 Java 规范化为 `x^(2)+1`，前端采样成功。前一次飞桨对同一类式子输出了 `\boldsymbol{y}=\boldsymbol{x}^{2}+\boldsymbol{1}`，Java 拒绝。仅去掉加粗指令即可绘制。格式适配应保留原始识别文本，另生成供作图使用的表达式。[本次逐层验证](../outputs/whiteboard-subject-handwriting-20261125/math-java-format.json)、[加粗指令对照](../outputs/whiteboard-recognition-20261125/graph-results.json)
2. **化学式读对，箭头后紧跟数字会被误拒。** 规整版回包解码后为 `2H_{2}+O_{2}\rightarrow2H_{2}O`。在现有 Agent 化学校验中，原串触发“请提供且仅提供一个反应箭头”。只在 `\rightarrow` 后补一个空格，或把它换成 `→`，同一输入立即通过。潦草版在原始字段里已经把元素读成数字，调整箭头后仍无法配平。这两条需要分别处理。[同一输入的三组对照](../outputs/whiteboard-subject-handwriting-20261125/chemistry-format-probe.json)、[化学解析器](../agent-v2/src/education_agent_v2/chemistry.py)
3. **行分数和整题正确率含义不同。** “山高水长”漏掉最后一个字时，已识别文字行仍得到约 0.995 的分数。可在选区核对界面保留原图、行框和原始行分数，帮助教师定位。整题是否完整需要独立验证。函数服务返回的 92 或 100 也由其自身逻辑产生，不能据此推断手写识别准确率。[原始回包与 Agent 字段](../outputs/whiteboard-subject-handwriting-20261125/format-evidence.json)

JSON 查看器里的 `\\rightarrow` 表示字符串中一个实际的反斜杠。上述箭头对照用的是 JSON 解码后的字符串。

## 图像由谁生成以及怎样动态变化

- **函数图。** 手写输入通过 Agent 的 OCR 流程，函数规范由 Java 计算，曲线由前端绘制。浏览器中打开一个已有的 `y=a*x` 组件，把 `a` 从 1 调到 2，曲线改变且保存后刷新仍一致。随后删除来源笔迹，曲线仍保持原样。对照 Java 的新建入口，`y=2*x+1` 通过，`y=a*x` 和 `y=a*x+b` 均因未赋值参数被拒绝。要让教师从新手写公式直接生成可调曲线，需要把参数名称、默认值和范围纳入前后端共同支持的格式。[浏览器验证](../outputs/whiteboard-subject-handwriting-20261125/dynamic-editor.json)、[Java 参数校验](../outputs/whiteboard-subject-handwriting-20261125/java-parameters.json)、[实际调参动画](../outputs/whiteboard-subject-handwriting-20261125/parameter-demo.gif)
- **图示和讲解卡。** 另画一张电池和电阻的串联图，拖框后点击“识别电路图”，确认进入视觉分析入口并传入附件 ID。按源码，Agent 读图、生成结构化说明和标注，命中授权资料时可再校准，前端将卡片和标注绘制在白板上。本次验证到请求入口。电路解释质量与物理仿真精度没有实测。若要让电路随电阻变化而演示电流，需要增加元件、连接关系和参数计算。[电路框选记录](../outputs/whiteboard-subject-handwriting-20261125/circuit-sketch.json)、[视觉工作流](../agent-v2/src/education_agent_v2/whiteboard.py)
- **笔迹动态。** 编辑器在书写中按坐标点实时绘线。授课端在抬笔时发送 `STROKE`，回放按时间加入整笔。附带动画按真实画布书写过程截帧，用于展示逐笔出现的效果。要按原速还原每一笔内部的快慢，需要记录点的相对时间。[书写示例动画](../outputs/whiteboard-subject-handwriting-20261125/handwriting-demo.gif)、[授课端](../yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/views/edu/teaching/whiteboard/present.vue)、[回放端](../yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/views/edu/teaching/whiteboard/replay.vue)
