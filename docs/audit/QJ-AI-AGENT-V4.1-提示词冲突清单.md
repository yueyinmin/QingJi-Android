# 提示词冲突清单

- 历史：SYSTEM_PROMPT 文字识别要求独立菜逐条输出；VISION_PROMPT 要求默认整体记录。当前基线已在 V3.2.2 统一，保留证据。
- ContextBuilder 硬规则已改为「不直接写库；准备业务候选由用户确认后执行」。
- QingJiAgent 工具失败兜底已改为「只读工具 + 业务写入由候选卡确认后执行」。
- 待做：按 V4.1 阶段 C 拆分 Core / Intent / Domain / Output Schema；本轮先实现路由与按需上下文，不大改提示词结构。
