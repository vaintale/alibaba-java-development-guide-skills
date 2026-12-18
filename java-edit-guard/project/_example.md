# 项目约定示例

以下项目和证据均为虚构，仅演示私有副本的写法。

| 项目 | 内容 | 来源及核对日期 |
|---|---|---|
| 模块 | order-center 的 order-service 模块 | 根 pom，2026-12-18 |
| 目标 JDK | 17 | 编译插件 release，2026-12-18 |
| 验证 | `./mvnw -pl order-service -am test`，需要本地测试配置 | CI 测试步骤，2026-12-18 |
| 业务异常 | 由统一处理器把 BizException 映射到错误码，避免逐层重复记录 | OrderAdvice，2026-12-18 |
