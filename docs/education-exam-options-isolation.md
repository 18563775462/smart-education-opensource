# PC 考试下拉范围：身份隔离与完整分页

日期：2026-10-28。状态：源码修复及定向测试；不是线上权限或浏览器验收。

## 修复内容

- 删除模块级、永久缓存的 `examScopePromise`。仅合并同一身份下正在进行的范围请求，成功或失败都会释放；下次打开/加载重新向后端取得当前任教范围。
- 使用 Pinia 应用生命周期的同步监听，按账号、登录租户、访问租户、角色和功能权限隔离。A→B→A 也递增代次，不能复活 A 的旧响应。
- 令牌刷新不改变主体，不中断同主体请求；重新登录则从 `loginLoading` 开始隔离，避免新 token 和旧用户信息混用。
- 退出动作开始即设置 `logoutInProgress`；退出 HTTP 未完成时新建 store 也无法读取。结束前清除 token、refresh token 和 userInfo，即使其他 store 重置异常也不能保留旧主体。
- 同时校验范围响应和选项响应的所属代次；旧成功/失败、已先返回范围但晚到的选项均拒绝。失败的范围请求不毒化重试，旧请求释放不会删除新主体的 pending。
- 五类考试选项（学年、校区、年级、班级、学科）完整分页，不再只读首 100 条。总数变化、重复/无效 ID、无进展页及超出总数均明确失败，不返回看似完整的部分数据。身份变化或同次范围请求失败后不继续翻页。
- 所有业务缓存仅在内存中，`persist: false`；不把 bearer/refresh token 字节用作缓存键。
- 配套修复学年 Mapper 排序为 `start_date DESC,id DESC`，避免同日记录跨页时顺序不确定；不改变原学校、租户、状态过滤。

实现：

- `yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/store/education-exam-options-session.ts`
- `yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/store/education-exam-options.ts`
- `yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/store/auth.ts`
- `yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/api/education/index.ts`

## 权限边界

这是前端请求结果隔离，不是新增授权规则。后端仍须逐次鉴权；客户端隐藏、范围筛选、分页加载都不是成绩读写权限依据。

现有 `teaching-scope.allSchool=true` 也可能表示局部管理身份无需本人任课过滤，不代表真正的全校管理员。学科、学年等接口可能提供当前学校公共字典，不能宣称每个下拉项都对应可访问的考试；考试/成绩授权仍由精确任课与管理范围判断。

本修复不提供以下保证：

- 远端任教关系被修改时，已显示的所有页面自动实时清除。下一次范围加载会重新请求，但完整页面及通用 ApiSelect 已有值的生命周期需另验收。
- 多页 HTTP 之间的数据库快照一致性。稳定排序、总数与重复检查不能检测所有相同数量的并发替换。
- 通用请求客户端的旧 401 响应、所有非考试选项及所有业务模块的请求隔离。
- 本批源码已经进入旧 Docker 制品或正在运行的后端包。

## 验证

两个新增测试文件覆盖纯请求会话与真实 Pinia/auth 动作、真实 API 函数接线（HTTP 使用替身）：

- `src/store/education-exam-options-session.test.ts`
- `src/api/education/exam-options.test.ts`

专项 49 项已通过；合并工作台、考试和 Agent 回归最终为 14 文件 176 项通过，完整 Element Plus 类型检查通过。已有组件测试仍输出分页 small 弃用和测试容器属性警告，不视为测试失败，也未以此次修复宣称消除所有前端警告。

后端新增 `EduAcademicYearPaginationTest` 5 项，使用真实 H2/MyBatis 租户和分页插件验证 101 条同日记录跨 100 边界、日期优先、学校/状态/关键字/租户/逻辑删除与 count、空页。随后教育/AI 定向回归：教育 53 类发现 551 项，5 跳过、546 通过；AI 教育相关 25 类 177 通过，共 **723 项实际执行通过，另 5 跳过**，0 失败/错误。未执行真实业务 MySQL或浏览器验收，没有重打服务端包或更新部署镜像。

机器可读证据见 `outputs/education-exam-options-20261028/summary.json` 与 `vitest.json`，包含关键源码 SHA-256。各层验证不相互替代。

本次浏览器工具返回 `Local browser use is disabled in Work settings`，未改设置或绕过限制，真实点击/视觉验收未完成。没有调用 DeepSeek、重置账号、修改业务成绩或执行业务库迁移。

## 后续

继续实现部分任课教师/管理者的授权逐题错题只读视图，之后结合真实任教学期迁移进行真实账号回归。设计见 `education-wrong-question-scoped-view.md`。发布计划阶段 0～7 仍未完成。
