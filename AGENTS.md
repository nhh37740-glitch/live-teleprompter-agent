# AGENTS.md

只记录自动化工具（ArchUnit / Spotless / SpotBugs）无法判定的团队约定：

## 业务演进规矩
- 新增任何业务包必须同步在 `ArchitectureBoundaryTest` 中补齐依赖边界规则。
- 禁止保留无调用的死代码，禁止两套编排逻辑并存。

## 验收与安全铁律
- 严禁通过删改、注释或放宽 E2E 验收断言来让 CI 变绿。
- 尽量少写零散单元测试，新核心行为优先沉淀到端到端验收测试（`LiveTeleprompterAcceptanceTest`）与 `ArchitectureBoundaryTest`。
- 严禁将 `OPENROUTER_API_KEY`、数据库密码、真实 `.env` 等任何敏感信息硬编码或提交进仓库。

## 云端闭环流程
- 改动涉及代码或配置时必须关联 Issue（PR 描述写 `Closes #<号>`；纯 `*.md` 文档改动自动放行）。
- 推分支提 PR 后使用 `gh run watch` 盯 GitHub Actions 结果，失败时用 `gh run view --log-failed` 拉日志自修（单次 Goal 最多自动迭代 5 轮）。

## 命名品味
- 优先使用贴合直播提词业务的简单常用英文词，禁止创建泛化的 `shared`、`common`、`utils` 垃圾桶包。
