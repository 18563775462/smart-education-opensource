# Flutter 三端开源项目评估

评估日期：2026-09-09。

## 结论

没有发现同时满足以下四项的现成开源教育 App：

1. 学生、家长、教师三类业务完整；
2. 作业、成绩、课表等功能可用；
3. 仓库真实包含 `android/`、`ios/`、`ohos/` 工程；
4. 许可证明确允许商业二次开发。

因此采用“双开源基线”：AshaDeep 提供可复用的教育移动 UI 与角色页面，CPF-Flutter
提供 Android、iOS、HarmonyOS NEXT 三端构建能力。

## 候选审计

| 项目 | 许可证 | 业务覆盖 | OHOS 工程 | 处理结论 |
| --- | --- | --- | --- | --- |
| Our-E-School | MIT | 学生、家长、教师 | 无 | Flutter 1.x、Firebase 旧依赖，淘汰 |
| school_management_system_flutter | MIT | 学生、家长、教师、作业 | 无 | 两套重复 App、缺少正式测试、插件迁移量大 |
| ARNHSS | 未找到可随源码保留的许可证文件 | 学生功能较多 | 无 | 不满足许可证门槛 |
| School-Management-System-Flutter-App | MIT | 基础学生/教师管理 | 无 | 功能过少且依赖 Firebase/Google 登录 |
| WildfireChat Flutter | 许可证边界复杂 | IM 完整、三端构建成熟 | 有 | 可参考依赖切换方式，不作为教育业务底座 |

审计的五个教育仓库均只有 Android/iOS 目录，没有 OHOS 目录。

## 采用的上游

### 业务 UI

- 仓库：https://github.com/btechwala03/school-management-system
- 上游提交：`c3661c7`
- 许可：MIT
- 纳入范围：仅 `frontend/`
- 可复用：家长首页、作业、成绩、课表；教师首页、成绩录入、课表；主题和基础模型。
- 必须替换：上游鉴权、API DTO、Firebase、Razorpay、管理员移动页面、前端角色选择。

### 三端运行时

- 仓库：https://gitcode.com/CPF-Flutter/flutter_flutter
- 固定版本：`3.41.10-ohos-1.0.1`
- 许可：BSD-3-Clause
- 目标工程命令：`flutter create --platforms ohos,android,ios`。

## 不可直接沿用的上游设计

- 登录页允许用户先选角色，不符合本项目“后端识别真实身份”的安全规则。
- 上游 Firebase Authentication 在鸿蒙端不可作为统一鉴权方案。
- 上游接口允许客户端携带学生编号；本项目必须从登录身份和家长绑定关系推导范围。
- 上游管理员移动页面不属于本 App 范围。
- 支付模块与当前目标无关，需移除。

## 鸿蒙插件迁移清单

| 能力 | 策略 |
| --- | --- |
| HTTP/REST | 优先使用纯 Dart 客户端 |
| Token 安全存储 | 使用 CPF-Flutter 已适配的安全存储实现 |
| SharedPreferences | 使用 CPF-Flutter 官方插件适配分支 |
| 文件选择 | 使用 `fluttertpc_file_picker` 适配分支 |
| 图片/视频 | 使用 CPF-Flutter 对应 image_picker、video_player 适配 |
| 推送 | 封装 APNs、Android 厂商通道、HarmonyOS Push Kit，不使用 Firebase 作为统一实现 |
| Agent V2 流式回复 | HTTP SSE/Chunk 客户端，自建断线续传，不接入大模型端侧 Key |

当前已将安全存储、偏好存储和文件选择插件按固定上游版本放入 `third_party/`，并保留各自
许可证；Firebase 和 Razorpay 已从工程依赖移除。图片、视频和推送插件将在对应业务进入
实现阶段时再按同样方式接入，避免先引入未使用的原生依赖。

## 完成门槛

只有以下证据全部具备后，才能声明三端兼容：

- 仓库生成并保留 `ohos/` 工程；
- Android APK/AAB 构建通过；
- iOS Archive 构建通过；
- HarmonyOS HAP 构建通过；
- 登录、私有附件、视频 Range、Agent V2 流式传输三端真机通过；
- 学生、家长、教师越权用例全部通过。
