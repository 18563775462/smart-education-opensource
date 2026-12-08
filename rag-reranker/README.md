# 本机授权候选重排服务

本服务只对Java完成鉴权后的候选文本进行cross-encoder打分，不负责知识库检索、用户鉴权或对话生成。对话模型继续使用DeepSeek。模型为 `BAAI/bge-reranker-v2-m3`，不是BGE-M3 embedding模型。

固定revision为 `953dc6f6f85a1b2dbfca4c34a2796e7dde08d41e`，权重约2.27GB。`model-manifest.json` 记录官方快照的大小与哈希；真实模型加载前逐文件校验，不接受任意目录中同名但不同内容的权重。下载完成不等于模型已启用，必须另外完成真实推理与Java端严格重排验收。

## 启动

使用独立Python 3.13虚拟环境，分别安装 `requirements-runtime.txt`、`requirements-model.txt`。测试另装 `requirements-test.txt`。运行期不下载模型：先由受控部署步骤取得固定revision的safetensors快照，再设置绝对本地目录。

本机已验证依赖解析，完整锁为 `requirements-macos-py313.lock`（48包）；不代表Linux或其他平台已经构建通过。安装后运行 `python -m pip check`。下载步骤示例（仓库根目录，使用已有HF CLI，不安装额外插件）：

```sh
agent-v2/.venv/bin/hf download BAAI/bge-reranker-v2-m3 \
  config.json model.safetensors sentencepiece.bpe.model special_tokens_map.json tokenizer.json tokenizer_config.json \
  --revision 953dc6f6f85a1b2dbfca4c34a2796e7dde08d41e \
  --local-dir rag-reranker/models/bge-reranker-v2-m3
```

使用 `bash script/start-local-reranker.sh` 从仓库根目录启动，默认固定本机48091，仅一个worker。凭据用本机独立随机token文件，不复用用户Bearer token、不进入Git；Java和sidecar使用同一文件，轮换时需同步重启sidecar。不要复制单测里的固定测试字符串作为真实密钥。

必填环境变量：

- `RERANKER_MODEL_DIR`：本地模型快照目录；仅本地加载、禁用远程代码、只用safetensors。
- `RERANKER_TOKEN_FILE`：共享密钥文件，POSIX权限必须为600或更严格；32～512个可见ASCII字节，不能为空。不得提交Git或放入URL。

可选：`RERANKER_DEVICE=cpu`（或显式 `mps`）、`RERANKER_CPU_THREADS=2`、`RERANKER_BATCH_SIZE=2`、`RERANKER_MAX_LENGTH=512`。

```sh
.venv/bin/uvicorn reranker_service.app:app --host 127.0.0.1 --port 48091 --no-access-log
```

只监听本机，不对公网暴露；使用 `--no-access-log`，避免访问日志记录潜在查询串。模型或密钥无效则启动失败，不退回伪打分。不应启用多个worker重复加载权重。

`GET /health` 可无密钥，仅返回状态、公开模型名和设备；`POST /v1/rerank` 以及其他路径均需 `X-Rerank-Token`。接口不接受租户、用户或外部模型地址参数。

请求结构：`{query, documents: [{id, text}], topN}`；返回 `{results: [{id, score}]}`。最多100候选、每段20000字符、总正文120000字符、查询2000字符、topN最多20且不得超过候选数、HTTP正文最多1000000字节。超限拒绝，不静默截断候选集合；模型输入按配置token窗口截断。分数为logit经过sigmoid的有限值，只返回输入ID，不返回模型生成的文本。

只有一个推理任务可以运行，忙时返回503，不无限排队。客户端断开/超时不提前释放模型锁；实际worker结束后才释放。参数错误和推理错误返回固定错误码，不回显正文、内部路径、密钥或供应商异常。

## 测试与验收边界

```sh
../agent-v2/.venv/bin/python -m pytest -q
../agent-v2/.venv/bin/ruff check reranker_service tests
```

单测使用替身打分器，不读取权重或访问网络，覆盖鉴权、输入限制、固定错误响应、重排、非有限分数、并发拒绝与启动配置。真实权重加载、CPU/MPS性能、端到端权限和重排质量由Java/真实模型联调另行验收。

## Java V2 接线

仅在服务真实就绪后为Java设置：

```sh
export EDUCATION_AGENT_V2_LOCAL_RERANK_ENABLED=true
export EDUCATION_AGENT_V2_LOCAL_RERANK_TOKEN_FILE='<同一token文件绝对路径>'
export EDUCATION_AGENT_V2_LOCAL_RERANK_TIMEOUT_SECONDS=30
```

地址默认 `http://127.0.0.1:48091/v1/rerank`，Java拒绝非本机主机、重定向、URL查询串或非固定路径，禁用代理。令牌文件须私有；不会把用户token转发给sidecar。请求/响应、数量、正文大小、超时、ID和分数均校验；日志不打印候选正文、密钥或异常响应。优先使用显式启用的本地服务，本地失败只回退RRF并报告FAILED，不自动把资料发给DashScope。

部署后用 `EDU_RAG_REQUIRE_RERANK=1` 运行 `script/education_rag_quality_eval.py`；任何未APPLIED的请求计为失败，不允许把降级排序当成重排验收。DeepSeek对话回归设置 `EDU_RAG_EXPECT_RERANK=1`。未完成真实权重验收前保持feature flag关闭，普通知识问答继续原有明确降级行为。

官方模型接口参考：[BAAI模型卡](https://huggingface.co/BAAI/bge-reranker-v2-m3)。

## 本机验证状态（2026-10-25）

固定权重已下载且通过manifest校验，真实CPU服务已启动；3候选语义对照约271ms，完整Java链路严格10题全部APPLIED、无降级。当前local profile默认启用本机服务；跨平台、并发容量及真实教材大语料尚未验收。详见根目录 `docs/education-rag-lexical-index.md` 和 `outputs/education-rag-20261025/real-rerank-quality.json`。DeepSeek仍是对话模型。
