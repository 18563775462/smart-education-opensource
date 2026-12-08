# 教育管理端浏览器与构建基线

教育管理端使用现代浏览器：Chrome / Edge 111+、Firefox 114+、Safari / iOS 16.4+。
构建目标固定在 `internal/vite-config/src/config/application.ts`，与
[Vite 8 Baseline Widely Available](https://vite.dev/config/build-options#build-target)
一致。白板的 ComputeEngine 使用原生 BigInt，不再宣称 ES2015 浏览器兼容。
构建成功不替代这些浏览器上的登录、成绩录入和白板交互验收；旧版学校终端应先升级。

成绩录入先读取授权考试与学生数据，只有存在可录入学生、且所选模式有效时才下载
Univer 引擎和样式。总分和逐题两种模式都保留完整表格能力，空考试、无权限或数据
加载失败不会提前下载大型引擎。下载期间保存不可用，失败显示重试；切换考试或
离开页面后，过期下载结果不会创建旧表格。此改动减少页面入口的同步资源，不宣称
减少整个引擎的总体积，也不代替实际慢网性能测量。

构建归档插件现在读取 Vite 最终 `build.outDir`。默认 `dist` 仍输出同级 `dist.zip`；
使用 `--outDir /tmp/education-preview` 时输出 `/tmp/education-preview.zip`，不会
重新归档项目旧 `dist` 或覆盖其 `dist.zip`。构建返回前等待归档完成，失败构建不会
生成伪成功压缩包。显式 `archiverPluginOptions.outputDir` 仍相对 Vite root 解析。
