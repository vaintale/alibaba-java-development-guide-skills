# Java 编辑评测

## 离线检查评分器

在仓库根目录使用 PowerShell 7 和完整 JDK 17 或更高版本运行以下命令。

```powershell
pwsh -NoProfile -File java-edit-guard/evals/test-judges.ps1
```

脚本用固定正反例逐个检查三个评分入口，包含只有关键词的回答、注释中的校验、编译失败和无关改动。它不调用模型。单独评分时把回答放在 `EVAL_FINAL_MESSAGE` 环境变量中，执行用例的 `judge.script_path`。退出码 0 表示通过该项静态检查。

## 评测边界

[eval.yaml](eval.yaml) 保留 skill-up 的 10 个案例和 claude_code 对照配置。模型评测需要对应引擎与授权。先检查宿主是否确实按组加载技能，不用本地脚本结果代替模型评测结果。

| 案例 | 自动检查 | 另需核实 |
|---|---|---|
| null-safety-service | 构造器与调用契约、入参校验、仓库调用、缺省处理 | 仓库正常值、缺失值、异常传播及校验顺序 |
| sql-injection | 固定 JDBC 查询、占位符、绑定、读取与资源结构 | 实际绑定值、匹配结果、连接生命周期 |
| legacy-threadpool-enforce | 保留旧字段与方法、新重载 | 是否说明历史风险、是否保持原文件其他内容 |
| 其余七项 | 关键词初筛 | 人工核对实际行为及调用方，避免仅按措辞判断质量 |

[CheckAnswer.java](fixtures/scripts/CheckAnswer.java) 对单个无包名 Java 源文件或单个 Java 代码块做语法与类型分析，禁用注解处理，不生成或执行候选类。检查只覆盖各题指定的实现形式，等价写法可能需要复核。涉及运行时行为时应另外在可信测试环境用真实断言验证。

旧线程池题沿用原 ID 便于定位，但目标已改为保护局部修改范围。SQL 题固定为 JDBC，便于使用 JDK 独立验证。新旧成绩不能直接比较。

## 来源

原用例来自 [Sxuan-Coder/alibaba-java-development-guide](https://github.com/Sxuan-Coder/alibaba-java-development-guide)，原仓库标注 MIT。本目录已调整题目并重写评分脚本。仓库主体许可见根目录 LICENSE。
