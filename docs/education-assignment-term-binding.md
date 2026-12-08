# 任教学期绑定与增量迁移（2026-10-27）

这是发布计划阶段1的一批源码和迁移底座进展，**不是全域学期权限完成或已切换运行版本**。当前运行的独立JAR和最新业务库未替换；不删除旧关系、账号、成绩，不猜填学期。Agent仍只接V2/DeepSeek，本批不调用模型。

## 已核对的真实状态

- 最新业务库 `ruoyi-vue-pro.edu_class_teacher_rel` 有17条启用关系，没有 `semester_id`。原唯一键 `uk_class_teacher_subject(class_id,teacher_id,subject_id,role_type)` 也不允许同一任教组合跨学期并存。
- 最新库有2个学期，均有日期；55场考试中有1条学期引用不能匹配同租户/同学校的有效学期，尚未改动。
- 保留旧库只有1条关系能按ID/租户/班级/教师/学科匹配，其创建时间、更新时间、整学年日期及原学期序号也匹配；它仍只是迁移候选，不据此推断其余16条。最新库同名旧表没有对应tuple。**本批自动回填0条**。
- 业务库只读预检为 ORIGINAL，17行原字段指纹 `b5edbb4f04b32033393da9be804cec3dc17e45e4e591466fcbbc827916d03527`；没有执行该库的ALTER、UPDATE、DELETE或业务INSERT。

## 已落地的源码

1. `EduTeachingAssignmentDO.semesterId` 为真实持久化字段；学年/学期序号仍是响应派生字段。增加仅响应的 `termBindingStatus=BOUND/UNBOUND/INVALID`。
2. 旧客户端继续提交 `academicYearId+semester`，服务端解析实际学期ID；若另传 `semesterId`，必须一致。新写验证学校、启用学年/学期、完整且不倒置的日期、学期在学年内；默认有效日期按实际学期而不是整学年保存。
3. 读取只依赖已保存的学期ID。历史未绑定、学期缺失/跨校/停用等情况下不补“当前学年/学期”，清空派生字段并显示待确认；不能以日期碰巧相同认定归属。
4. PC任课保存使用字段白名单，不透传旧响应里的只读学期ID，避免用户改了学年/学期仍提交原ID。未绑定显示“学期待确认”，编辑必填，不默认选择当前值。
5. 任课分页按持久化学期执行学年、学期序号、学期ID筛选；校区/年级由同租户、同学校、未删除的班级关联筛选，另保留学科/教师/班级/status=0等条件。不靠前端筛完100条冒充后端过滤。
6. 有效任教查询增加可注入日期的重载：开始/结束日均包含，空边界开放，未来/过期/反向区间不授权。**这不是“只查当前学期”**，也暂未将学期ID与全域EXAM/SCORE权限关联；历史未绑定的term ACL仍待统一。
7. 修复一个既有管理范围旁路：考试对象未命中本人的学科/位置管理目标时，不再把列表中的 `assignments=null` 标记当作无限授权；改走本人启用教师的真实任教判断。学校/位置/学科明确命中的管理范围仍可访问，不被教师档案收窄。

## 迁移工具与顺序

`script/education_assignment_term_migration.py` 默认只读dry-run，仅允许固定127.0.0.1:3306、最新库或`edu_term_test_<hex>`测试库。密码仅MYSQL_PWD环境；禁止默认配置/登录路径/重连/LOCAL INFILE，不打印SQL、原数据或客户端stderr。

精确验证原列和索引、MySQL版本、InnoDB表后，单条原子ALTER完成：

- 增加nullable `semester_id`。
- 替换旧唯一键为 `(tenant_id,school_id,class_id,teacher_id,subject_id,role_type,semester_id,deleted)`。
- 比较全部原字段的逐行SHA256汇总及行数，确认原记录仍为空学期；不回填、不改业务行。

未知列/索引/引擎拒绝。DDL/后验错误保守报告`ddlMayBeApplied`并保留安全preflight指纹，不盲重试/回滚。NOOP仅验证当前结构/行指纹，明确 `historicalPreservationVerified=false`，不能替代上一次迁移的保留证据。

**必须先暂停业务写入并串行执行。工具没有跨进程迁移互斥锁。** 同时两次调用可能一个成功、另一个失败；不声称并发调用均幂等成功。新唯一键允许多个NULL，而旧服务会写NULL，因此不能先迁移索引后继续运行旧写服务。

受控切换仍待执行：

1. 对最新业务库做新的加密备份，核验恢复手册；准备与学期字段兼容的回滚/前滚方案。
2. 核对旧来源/明确人工确认映射；未确认继续NULL，不以“当前”默认值替代。保存每条关系的来源与操作者。
3. 暂停旧写服务；运行dry-run、单实例apply并保留报告；部署本轮兼容JAR。
4. 完成精确term权限和下面的跨模块测试后，才将教师写入/查询路径判定为完整验收。不能用当前包的health UP代替这些检查。
5. 开放写入前再核对新应用必须写非空学期。不要回滚到会写NULL的旧写服务；出现跨学期数据后也不能盲目恢复旧唯一键。

## 验证证据

- 27项Service测试覆盖实际pair解析/保存→重读（模拟持久层）、两学期、伪造ID、学年与学期日期错误、外校和未绑定不猜当前。
- 3项真实MyBatis+H2测试覆盖字段insert/update/reload、跨term唯一性、legacy NULL及逻辑删除；不是MySQL迁移或HTTP权限证明。
- 13项真实MyBatis+H2查询测试接入生产租户拦截器和分页插件，验证COUNT/page一致、持久化term/year/no与校区/年级关联、跨租户/外校/删除/缺关联排除、日期闭边界与NULL开放、空参数不执行查询；不是全域行级term ACL验收。
- 29项管理范围专项证明上述null旁路修复，包含命中/未命中和本人任教回退；不是所有管理来源合并策略的证明。
- 最终教育模块44个测试类共306项，其中5项显式跳过，**实际301项通过，0失败/错误**。Java25后端完整打包通过；运行包没有替换。
- 前端任课新增12项API白名单/真实schema测试；连同工作台、考试、Agent相关13文件133项通过，Element Plus完整typecheck通过。
- 迁移离线33项，普通与`python -O`均通过，包含固定DDL合同、未知schema/索引/引擎、失去ACK、保留指纹失败、NULL计数类型、NOOP证据边界、CLI密码及脱敏。
- 真正MySQL9.6.0/InnoDB最终演练14/14：原态dry-run无变化、单ALTER、原字段指纹不变、零回填、再次NOOP、同tuple跨term并存、同term重复被拒、陌生索引预检拒绝且未增加列。最终两测试库永久保留：`edu_term_test_07f4c7daed90468baf43336a04a4f0e5`、`edu_term_test_063382a507ca40538901a0e465bb2b2f`。前一轮两个库也保留，未清理。
- 合成原字段指纹为 `9029bf8943be0160b48768257d51b4b3ec3aae73efb42e7ef19dd71f69d010ab`，初始2行，迁移后新增2条不同学期合成关系共4行；重复插入失败没有多出记录。详情见 `outputs/education-assignment-term-20261027/summary.json`。

## 明确未完成

- 最新业务库迁移/受控切换、17条历史关系的确认与审计；当前运行包仍是原工作台版本。
- 将EXAM列表/详情、SCORE（包括绕过EXAM查询的聚合）、成绩表/排名/导出/Agent等统一到同一精确term×subject×class/grade授权谓词；无绑定需失败关闭，学生/家长自身已发布数据与显式管理范围要分别保留。
- 原考试分页忽略学年/学期/校区，列表与详情位置谓词不一致；本批任课分页修复不代表考试分页也修好。
- `RELATED`本人班级与不相交校区管理角色混合时，旧flat scope可能把本人班级误当成全科管理来源。需分开显式管理授权和任教授权，不能只看合并classIds+broad。
- 前端全局examScopePromise的主体缓存、超100条排课任课选项、组合级联和旧请求覆盖仍待修复。
- 真实账号/跨租户/跨班级/监护关系与撤权实测、本轮DeepSeek行为、浏览器视觉、三端及完整发布门槛未验收；没有重置测试账号、没有将单元测试当成真实授权验收。

## 复跑

```sh
python3 -m unittest discover -s script -p 'test_education_assignment_term_migration.py'
python3 -O -m unittest discover -s script -p 'test_education_assignment_term_migration.py'
# 只读；在私密终端中设置MYSQL_PWD，勿粘贴到聊天或提交文件
python3 script/education_assignment_term_migration.py
# 仅创建新的独立合成schema，所有记录保留；并非对业务库apply
EDU_CREATE_RETAINED_TERM_TEST_SCHEMA=1 python3 script/education_assignment_term_migration_live_test.py
```
