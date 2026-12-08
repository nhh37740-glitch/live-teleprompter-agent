# AGENTS.md

## 项目定位

`live-teleprompter-agent` 是「直播电商智能提词 Agent」后端项目（Java 21 + Spring Boot 3 + Spring AI + MySQL/MyBatis-Plus + Redis + Kafka + SSE + Docker Compose）。

## 核心架构硬约束

核心数据流必须严格按层流转，**严禁跨层传参**：

`输入 → 互动理解 → 并行分叉（卖点拆解 ∥ 内容结构引擎）→ 决策中枢仲裁 → 提词生成(LLM) → 违禁词过滤替换 → 输出合规提词 JSON`

## Git 与 PR 工作流

- 从最新 `main` 切分支（`feature/`、`fix/`、`docs/`、`chore/`），禁止直推 `main`、禁止强推或删主线。
- 仅使用 Squash 合并，合并后自动删除源分支。
- 所有改动必须通过 `verify` CI 检查。
- PR 创建后由 **Codex（`chatgpt-codex-connector`）** 进行代码审查（自动触发或评论 `@codex review` 触发）；处理完高优先级意见且 `verify` 通过后再合并。

## Review guidelines

请 Codex 在审查 PR 时重点检查：
1. **架构边界**：是否破坏「严格按层流转、严禁跨层传参」的数据流约定。
2. **并发与一致性**：防抖、并行分叉汇总、超时/降级、Redis/Kafka/SSE 资源释放与并发安全。
3. **合规与安全**：违禁词过滤兜底是否可被绕过；是否泄露真实 `.env`、API Key、密码或敏感配置。
4. **可维护性**：是否引入过度抽象或未使用的依赖；测试和验证命令是否与改动范围匹配。
