# ADR 0006: Sync Schedule Dual-Track Coexistence with Interval Sync

## Status

Accepted

## Context

app 原有的自动同步只有 Interval Sync：`SyncService.setAlarm()` 用 `setRepeating` + `RTC`（非 WAKEUP）按固定间隔轮询。两个问题：(1) `RTC` 闹钟熄屏休眠时不触发——"每 30 分钟"在设备 inactive 时静默失效；(2) 间隔轮询无法表达"工作日 17:30 下班前准点同步一次"这类与作息绑定的需求，而把间隔调小换取准点会显著耗电。

用户诉求是在关键时间点（到岗/午休/下班）自动同步，操作形态要适合手机（参考 crontab 语义但非语法）。

核心权衡：是否把调度统一为单一 cron 式规则模型。

### Alternatives considered

1. **统一重构：调度模型统一为规则集，间隔只是其中一种规则形态** — 要迁移现有 `doAutoSync`/`autoSyncInterval` 设置、重写久未变动的调度路径，为一个增量功能承担整体重构风险；放弃。
2. **替换 Interval Sync，只留时间点规则** — 低频轮询（如 6h 保持新鲜度）仍有场景，删除是功能回退；放弃。
3. **单轨结构化（纯控件）** — 控件只表达"时刻 + 星期"，"每月 1 号同步"这类日/月约束被砍掉，cron 表达力超集被浪费；放弃。
4. **单轨 cron-first（表达式为一等公民，UI 是可视化编辑器）** — cron 方言差异（`@daily` 简写、6 字段含秒、周日 0 还是 7）、裸字符串解析容错、手机手写表达式门槛，成本大于收益；放弃。
5. **双轨并存 + 规则双轨形态 (chosen)** — Interval Sync 原样保留，Sync Schedule 作为独立机制新增；Schedule Rule 允许结构化与表达式两种形态。

## Decision

- **并存**：Interval Sync 与 Sync Schedule 各自独立总开关，可同时启用，互不迁移设置。Interval Sync 仅顺手修复 `RTC` → `RTC_WAKEUP`（一行行为修复）。
- **规则双轨**：每条 Schedule Rule 要么是结构化规则（一个时刻 + 生效星期，控件编辑），要么是表达式规则（标准 5 字段 cron `分 时 日 月 周`，文本编辑 + 下次触发预览）。拒绝 `@` 简写与秒字段；日/月约束只有表达式轨道能表达。规则单时间点，多条时间点 = 多条规则。
- **触发**：`RTC_WAKEUP` + 一次性闹钟链——每次触发后计算所有启用规则的最近匹配点，全局设一个闹钟；同时到期的规则合并为一次同步；同步进行中的重复触发跳过。精度复用 `ReminderScheduler.chooseAlarmStrategy` 三档降级（API 31+ 无 `SCHEDULE_EXACT_ALARM` → `setWindow`），设置提供"精确触发"开关，非精确为默认。
- **补跑**：错过的触发点在可配置的补跑窗口内（默认 2 小时）→ 设备恢复后补同步一次；网络失败不算错过，等下一个匹配点。
- **存储**：SharedPreferences JSON + `SyncConfigHelper` 导出/导入；规则个位数级别，不引入 SQLite 表。

## Consequences

- 两套调度机制长期并存——未来若统一为单一模型需迁移规则格式，届时以本 ADR 为起点。
- 全局单闹钟：规则数再多也只占一个 AlarmManager 槽位；next-fire 计算为 O(n)，n 为个位数，不构成成本。
- cron 方言锁定 5 字段标准语法（周日=0），不支持 `@` 简写与秒字段；解析失败的输入在编辑时即报错，不落库。
- 补跑窗口是设置项而非常量；窗口语义只覆盖"闹钟未响"（休眠/关机/没电），网络失败走"等下一班"路径，两者在代码上是不同分支。
