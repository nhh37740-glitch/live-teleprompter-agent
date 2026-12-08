# AGENTS.md

## 项目边界

- 技术栈：Java 21 + Spring Boot 3 + Spring AI + MySQL (MyBatis-Plus) + Redis + Kafka + SSE + Docker Compose。
- 核心数据流（**严禁跨层传参**）：
  `输入 → 互动理解 → 并行分叉（卖点拆解 ∥ 内容结构引擎）→ 决策中枢仲裁 → 提词生成(LLM) → 违禁词过滤替换 → 输出合规提词 JSON`

## Git 约定

- 从 `main` 切分支开发，走 PR + `verify` CI 检查，仅 Squash 合并。
- 禁止提交 `.env`、API Key、密码或任何真实凭据。
