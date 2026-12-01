# Sync Schedule（同步计划）实现计划

> **面向 AI 代理的工作者：** 必需子技能：平台支持子代理且计划较大/可安全分 wave 时使用 superpowers:parallel-executing-plans；计划较小、任务强耦合或平台不支持子代理时使用 superpowers:serial-executing-plans。步骤使用复选框（`- [ ]`）语法来跟踪进度。

**目标：** 新增 Sync Schedule：在预定义时间点自动触发同步的规则集，与现有 Interval Sync 并存（ADR 0006）。

**架构：** 纯逻辑核心（cron 解析/next-fire 计算/规则编解码）放 `util/` + JVM 测试；Android 薄壳 `SyncSchedule`（SharedPreferences JSON 存储 + AlarmManager 一次性闹钟链）挂在 `SyncService` 的新 action 分支上；UI 为独立 `SyncScheduleActivity`（RecyclerView 列表 + 编辑对话框），入口在 preferences.xml。

**技术栈：** Java（minSdk 17 / targetSdk 34）、android.preference（旧式 PreferenceActivity）、Material Components 1.11、org.json、JUnit 4。

---

## 关键约束与坑（执行前必读）

1. **PendingIntent `filterEquals` 不比较 extras**。计划闹钟的 Intent 必须 `setAction(SyncService.ACTION_SYNC_SCHEDULE)`——否则与周期同步闹钟（`new Intent(ctx, SyncService.class)` 无 action）`filterEquals` 相同 + requestCode 相同 → 共享同一个 PendingIntent，`cancel` 互相误杀。周期同步走 extras（`getStringExtra("action")`），计划同步走真 action（`intent.getAction()`），二者并存互不干扰。
2. **`SyncService` 并发跳过已有现成机制**（`SyncService.java:101-109` `syncRunning` 标志）——计划触发落入同步分支即自动获得"进行中则跳过"语义，不要另写并发保护。
3. **`ReminderScheduler.applyStrategy/canExactAlarms` 目前是 private**（`ReminderScheduler.java:87-106`），本计划将其改 public 供 `SyncSchedule` 复用；`chooseAlarmStrategy` 已是 public。`canExactAlarms` 内部已用 `SDK_INT < 31` 短路，避免 `canScheduleExactAlarms()` 的 `NoSuchMethodError`——调用方不得绕过它直接调 `AlarmManager.canScheduleExactAlarms()`。
4. **本地可跑 JVM 测试与编译检查**（已验证）：`./gradlew :MobileOrg:testDebugUnitTest`。不本地 `assembleDebug`；最终验证 = push 触发 CI + `./ci-watch.sh`。**绝不连真机跑 androidTest**（会清空数据表）。
5. **工作区有未提交的 `SyncConfigHelper.java`（主题 key）与 `CustomThemeTest.java` 改动**。任务 6 修改 `SyncConfigHelper.java`，`git add` 该文件会把主题改动一并带入。**执行到任务 6 时若这些改动仍未提交，必须先询问用户处置方式（单独提交/合并提交），不得静默混合提交。**
6. cron 方言锁定：标准 5 字段 `分 时 日 月 周`，dow 0-7（7=0=周日），支持 `*` `?`（仅 dom/dow） `*/n` `a` `a-b` `a-b/n` 逗号列表；dom 与 dow 同时受限时按 vixie-cron **OR** 匹配；拒绝 `@` 简写、秒字段、月份/星期英文名；5 年内无匹配 → `nextFire` 返回 null（如 `0 0 30 2 *`）。
7. UI 风格跟随现有代码：Activity 走 `OrgUtils.setTheme(this)` + `OrgUtils.applyCustomThemeWindow(this)`（见 `SettingsActivity.java:60-64`）；对话框用 framework `AlertDialog.Builder`（见 `SettingsActivity.java:385`）；布局命名仿 `activity_theme_editor.xml`。

## 文件结构

| 文件 | 职责 |
|---|---|
| `MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java`（新） | 纯逻辑：5 字段 cron 解析 + next-fire 计算 |
| `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleRule.java`（新） | 纯逻辑：单条规则模型，结构化↔cron 归一，单规则 next-fire |
| `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleCodec.java`（新） | 纯逻辑：规则列表 ↔ JSON 字符串 |
| `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java`（新） | Android 壳：prefs 读写 + 闹钟链 + 补跑判断 |
| `MobileOrg/src/main/java/com/matburt/mobileorg/Gui/Settings/SyncScheduleActivity.java`（新） | 规则列表页 |
| `MobileOrg/src/main/java/com/matburt/mobileorg/Gui/Settings/SyncScheduleAdapter.java`（新） | 列表 adapter |
| `MobileOrg/src/main/java/com/matburt/mobileorg/Services/SyncService.java`（改） | RTC→RTC_WAKEUP 修复 + SYNC_SCHEDULE action 分支 |
| `MobileOrg/src/main/java/com/matburt/mobileorg/util/ReminderScheduler.java`（改） | 两个方法改 public |
| `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncConfigHelper.java`（改） | 新 key 纳入导出/导入 |
| `MobileOrg/src/main/java/com/matburt/mobileorg/Settings/SettingsActivity.java`（改） | 偏好监听重排 + 精确闹钟授权引导 + summary |
| `MobileOrg/src/main/java/com/matburt/mobileorg/OrgData/MobileOrgApplication.java`（改） | 启动挂载 scheduleNext + catchUpIfMissed |
| `MobileOrg/src/main/java/com/matburt/mobileorg/Services/MobileOrgStartupIntentReceiver.java`（改） | BOOT 挂载同上 |
| `MobileOrg/src/main/AndroidManifest.xml`（改） | 注册 Activity |
| `MobileOrg/src/main/res/xml/preferences.xml`（改） | 同步区块加 4 项 |
| `MobileOrg/src/main/res/values/arrays.xml`（改） | 补跑窗口数组 |
| `MobileOrg/src/main/res/values/strings.xml`、`values-zh/strings.xml`（改） | 新字符串（key_ 前缀惯例见 `strings.xml:269`） |
| `MobileOrg/src/main/res/layout/activity_sync_schedule.xml`、`item_sync_schedule.xml`、`dialog_sync_schedule_edit.xml`（新） | UI 布局 |
| `MobileOrg/build.gradle`（改） | `testImplementation 'org.json:json:20231013'`（JVM 测试用非 stub org.json） |
| `MobileOrg/src/test/java/com/matburt/mobileorg/util/`（新测试） | `CronExpressionTest`、`ScheduleRuleTest`、`ScheduleCodecTest` |

---

### 任务 1：CronExpression 解析器与 next-fire 算法

**依赖：** 无
**文件集：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java`, `MobileOrg/src/test/java/com/matburt/mobileorg/util/CronExpressionTest.java`
**导出/变更接口：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java::CronExpression`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java::parse`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java::nextFire`
**消费接口：** 无
**复杂度：** deep

**文件：**
- 创建：`MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java`
- 测试：`MobileOrg/src/test/java/com/matburt/mobileorg/util/CronExpressionTest.java`

API 形状：
```java
public class CronExpression {
    /** 解析 5 字段标准 cron（约束见"关键约束与坑"第 6 条）。非法抛 IllegalArgumentException。 */
    public static CronExpression parse(String expr)
    /** after 之后（不含 after 所在分钟）的下一个匹配点毫秒值；5 年内无匹配返回 null。 */
    public Long nextFire(Calendar after)
}
```

- [ ] **步骤 1：编写失败的测试**

测试类用 JUnit 4（仿 `src/test/java/com/matburt/mobileorg/Services/PomodoroTimerTest.java` 风格）。所有 Calendar 显式 UTC，避免环境时区差异：

```java
private static Calendar utc(int year, int month, int day, int hour, int minute) {
    Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
    c.clear();
    c.set(year, month - 1, day, hour, minute, 0);
    return c;
}
```

必须覆盖的用例（每个一条 @Test，方法名表意）：
- 解析合法：`*/5 * * * *`、`30 17 * * 1-5`、`0 9 ? * 0`、`0 12 13 * 5`、`5,35 1-7/2 * * 1,3`
- 解析非法（断言 `IllegalArgumentException`）：字段数 4（`30 17 * *`）与 6（`0 30 17 * * *`）、`@daily`、`60 * * * *`、`* 24 * * *`、`0 9 * * 8`、`a * * * *`、`1-5/0 * * * *`、`mon * * * *`（拒绝英文名）、`0 0 * * 7`（合法——7 归一为周日，此条属合法用例）
- nextFire（期望值用 `utc(...)` 构造，断言 `assertEquals(expected, actual)`）：
  - `30 17 * * *`，after=2026-12-01 10:00 → 当天 17:30
  - `30 17 * * *`，after=2026-12-01 17:30 → 次日 17:30（严格 after 之后）
  - `* * * * *`，after=2026-12-01 12:00 → 12:01
  - `*/15 * * * *`，after=2026-12-01 12:07 → 12:15
  - `0 9 * * 1-5`，after=2026-12-04（周五）10:00 → 2026-12-07（周一）09:00
  - `0 0 29 2 *`，after=2026-01-01 → 2028-02-29 00:00
  - `0 0 30 2 *` → null（永不匹配）
  - `0 12 13 * 5`（dom/dow OR），after=2026-12-01 → 2026-12-04 12:00（周五先于 13 号）；after=2026-12-04 13:00 → 2026-12-11 12:00（下一周五，12-13 是周日且 dom 不匹配 dow=5）

- [ ] **步骤 2：运行测试验证失败**

运行：`./gradlew :MobileOrg:testDebugUnitTest --tests "com.matburt.mobileorg.util.CronExpressionTest"`
预期：编译失败（类不存在）

- [ ] **步骤 3：实现 CronExpression**

解析：按空白 split 成 5 段，每段解析为 `TreeSet<Integer>`。字段解析器 `parseField(String field, int min, int max, boolean allowQuestionMark)`：`?` → 全域；`*`/`a-b` 后可跟 `/n`（步进）；逗号分隔递归。dow=7 → 0。存五个字段集 + `boolean domRestricted, dowRestricted`（是否非 `*`/`?`）。

next-fire 逐级跳算法（`Calendar` 默认时区，调用方传入的 Calendar 保留其时区）：
```java
public Long nextFire(Calendar after) {
    Calendar cal = (Calendar) after.clone();
    cal.add(Calendar.MINUTE, 1);
    cal.set(Calendar.SECOND, 0);
    cal.set(Calendar.MILLISECOND, 0);
    int limitYear = cal.get(Calendar.YEAR) + 5;
    while (cal.get(Calendar.YEAR) <= limitYear) {
        if (!months.contains(cal.get(Calendar.MONTH) + 1)) {
            cal.add(Calendar.MONTH, 1); cal.set(Calendar.DAY_OF_MONTH, 1);
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); continue;
        }
        if (!dayMatches(cal)) {
            cal.add(Calendar.DAY_OF_MONTH, 1);
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); continue;
        }
        if (!hours.contains(cal.get(Calendar.HOUR_OF_DAY))) {
            cal.set(Calendar.MINUTE, 0); cal.add(Calendar.HOUR_OF_DAY, 1); continue;
        }
        if (!minutes.contains(cal.get(Calendar.MINUTE))) { cal.add(Calendar.MINUTE, 1); continue; }
        return cal.getTimeInMillis();
    }
    return null;
}
/** vixie-cron 语义：dom 与 dow 均受限时 OR，否则 AND（未受限字段视为恒真）。 */
private boolean dayMatches(Calendar cal)
```
注意：`DAY_OF_MONTH` 进位由 `Calendar` 自动归一（如 1/31 → 2/1），无需手动处理；`DAY_OF_WEEK` 值 1-7（周日=1）映射 `dow` 集（0-6）用 `cal.get(Calendar.DAY_OF_WEEK) - 1`。

- [ ] **步骤 4：运行测试验证通过**

运行：`./gradlew :MobileOrg:testDebugUnitTest --tests "com.matburt.mobileorg.util.CronExpressionTest"`
预期：全部 PASS

- [ ] **步骤 5：Commit**

```bash
git add MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java MobileOrg/src/test/java/com/matburt/mobileorg/util/CronExpressionTest.java
git commit -m "feat(schedule): 5 字段 cron 解析器与 next-fire 纯逻辑"
```

---

### 任务 2：ScheduleRule 模型与 ScheduleCodec

**依赖：** 任务 1
**文件集：** `MobileOrg/build.gradle`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleRule.java`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleCodec.java`, `MobileOrg/src/test/java/com/matburt/mobileorg/util/ScheduleRuleTest.java`, `MobileOrg/src/test/java/com/matburt/mobileorg/util/ScheduleCodecTest.java`
**导出/变更接口：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleRule.java::ScheduleRule`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleRule.java::structured`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleRule.java::expression`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleRule.java::nextFire`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleCodec.java::toJson`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleCodec.java::fromJson`
**消费接口：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java::parse`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java::nextFire`
**复杂度：** standard

**文件：**
- 修改：`MobileOrg/build.gradle`（dependencies 块，junit 行附近）
- 创建：`ScheduleRule.java`、`ScheduleCodec.java` 及两个测试

- [ ] **步骤 1：build.gradle 加 JVM 测试用 org.json**

```groovy
testImplementation 'org.json:json:20231013'
```

- [ ] **步骤 2：编写失败的测试**

`ScheduleRuleTest`（纯 JDK）：
- `structured("id1", true, 17, 30, weekdays)` 生成等价 cron `30 17 * * 1,2,3,4,5`（通过 nextFire 行为断言：`weekdays` 索引 0=周日）
- 结构化 nextFire：`structured(id, true, 9, 0, 周一二三四五)` after=utc(2026,12,4,10,0)（周五）→ utc(2026,12,7,9,0)
- 表达式 nextFire 委托：`expression(id, true, "30 17 * * *")` after=utc(2026,12,1,10,0) → utc(2026,12,1,17,30)
- 全不勾选星期 → nextFire 返回 null
- 非法表达式 → nextFire 返回 null（不抛出——规则级防御）
- enabled=false → nextFire 返回 null

`ScheduleCodecTest`（org.json 可用后）：
- toJson→fromJson 往返：结构化 + 表达式两条混合，字段一致
- fromJson 非法 JSON `"not json"` → 空表
- fromJson 空串 → 空表
- fromJson 单条缺字段（无 id）→ 该条跳过，其余保留
- fromJson 单条 cron 非法 → 该条跳过

- [ ] **步骤 3：运行测试验证失败**

运行：`./gradlew :MobileOrg:testDebugUnitTest --tests "com.matburt.mobileorg.util.ScheduleRuleTest" --tests "com.matburt.mobileorg.util.ScheduleCodecTest"`
预期：编译失败

- [ ] **步骤 4：实现 ScheduleRule 与 ScheduleCodec**

```java
public class ScheduleRule {
    public final String id;
    public final boolean enabled;
    public final boolean expression; // true=cron 表达式轨道；false=结构化
    public final int hour;           // 结构化：0-23
    public final int minute;         // 结构化：0-59
    public final boolean[] weekdays; // 结构化：length 7，[0]=周日
    public final String cronExpr;    // 表达式轨道原文

    public static ScheduleRule structured(String id, boolean enabled, int hour, int minute, boolean[] weekdays)
    public static ScheduleRule expression(String id, boolean enabled, String cronExpr)
    /** 单规则下一个触发点；无效（未启用/星期全空/表达式非法）返回 null。 */
    public Long nextFire(Calendar after) {
        if (!enabled) return null;
        CronExpression cron = toCron();          // 缓存字段
        return cron == null ? null : cron.nextFire(after);
    }
    private CronExpression toCron() {
        try {
            if (expression) return CronExpression.parse(cronExpr);
            // 结构化 → 等价 5 字段 cron（weekday 索引 0=周日 直接对应 cron dow 0-6）
            StringBuilder dow = ...;              // "1,2,3,4,5" 形式；全选省略为 "*"
            return CronExpression.parse(minute + " " + hour + " * * " + dow);
        } catch (IllegalArgumentException e) { return null; }
    }
}
```

`ScheduleCodec`：JSON 字段 `id`(string)、`enabled`(boolean)、`expression`(boolean)、`hour`/`minute`(int)、`weekdays`(CSV "1,2,3,4,5"，仅结构化)、`cron`(string)。`fromJson` 整体 try-catch 返回空表；逐条 try-catch 跳过坏条目；`cron` 轨道条目构造时校验 `CronExpression.parse`，非法跳过。

- [ ] **步骤 5：运行测试验证通过**

运行：`./gradlew :MobileOrg:testDebugUnitTest --tests "com.matburt.mobileorg.util.ScheduleRuleTest" --tests "com.matburt.mobileorg.util.ScheduleCodecTest"`
预期：全部 PASS

- [ ] **步骤 6：Commit**

```bash
git add MobileOrg/build.gradle MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleRule.java MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleCodec.java MobileOrg/src/test/java/com/matburt/mobileorg/util/ScheduleRuleTest.java MobileOrg/src/test/java/com/matburt/mobileorg/util/ScheduleCodecTest.java
git commit -m "feat(schedule): 规则模型与 JSON 编解码，结构化规则归一为 cron"
```

---

### 任务 3：SyncSchedule 调度壳与 SyncService 集成（含 RTC 修复）

**依赖：** 任务 2
**文件集：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java`, `MobileOrg/src/main/java/com/matburt/mobileorg/Services/SyncService.java`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ReminderScheduler.java`
**导出/变更接口：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::scheduleNext`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::cancel`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::loadRules`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::saveRules`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::nextFireMillis`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::catchUpIfMissed`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::ACTION_SYNC_SCHEDULE`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::KEY_ENABLED`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::KEY_EXACT`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::KEY_CATCHUP_WINDOW`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::KEY_RULES`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ReminderScheduler.java::applyStrategy`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ReminderScheduler.java::canExactAlarms`
**消费接口：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleRule.java::nextFire`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleCodec.java::fromJson`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleCodec.java::toJson`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ReminderScheduler.java::chooseAlarmStrategy`
**复杂度：** deep

**文件：**
- 创建：`SyncSchedule.java`
- 修改：`SyncService.java`（`SyncService.java:87` 附近加 action 分支；`SyncService.java:207` RTC→RTC_WAKEUP）
- 修改：`ReminderScheduler.java:87` `canExactAlarms` 与 `ReminderScheduler.java:93` `applyStrategy` 的 `private` → `public`（仅改修饰符）

**prefs key（本任务定义单一来源，后续任务引用）：**
`syncScheduleEnabled`(boolean,false)、`syncScheduleExact`(boolean,false)、`syncScheduleCatchUpWindow`(String 毫秒,"7200000"，"0"=禁用补跑)、`syncScheduleRules`(String JSON)

- [ ] **步骤 1：实现 SyncSchedule**

```java
public class SyncSchedule {
    public static final String ACTION_SYNC_SCHEDULE = "com.matburt.mobileorg.action.SYNC_SCHEDULE";
    public static final String KEY_ENABLED = "syncScheduleEnabled";
    public static final String KEY_EXACT = "syncScheduleExact";
    public static final String KEY_CATCHUP_WINDOW = "syncScheduleCatchUpWindow";
    public static final String KEY_RULES = "syncScheduleRules";

    public static List<ScheduleRule> loadRules(Context ctx) {
        String json = prefs(ctx).getString(KEY_RULES, "[]");
        return ScheduleCodec.fromJson(json);
    }
    /** 写 prefs 并立即重排闹钟（UI 保存、导入后都走这里）。 */
    public static void saveRules(Context ctx, List<ScheduleRule> rules) {
        prefs(ctx).edit().putString(KEY_RULES, ScheduleCodec.toJson(rules)).apply();
        scheduleNext(ctx);
    }

    /** 取消旧闹钟；总开关开启且有规则时，设"所有启用规则的最近匹配点"一个闹钟。 */
    public static void scheduleNext(Context ctx) {
        cancel(ctx);
        if (!prefs(ctx).getBoolean(KEY_ENABLED, false)) return;
        Long next = nextFireMillis(ctx);
        if (next == null) return;
        AlarmManager am = ...;
        if (prefs(ctx).getBoolean(KEY_EXACT, false)) {
            // 精确档：复用 ReminderScheduler 三档降级（API31+ 无权限自动落 setWindow）
            ReminderScheduler.applyStrategy(am,
                ReminderScheduler.chooseAlarmStrategy(Build.VERSION.SDK_INT,
                    ReminderScheduler.canExactAlarms(am)),
                AlarmManager.RTC_WAKEUP, next, alarmPendingIntent(ctx));
        } else {
            // 非精确默认档：RTC_WAKEUP + setAndAllowWhileIdle（<23 用 set）
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarmPendingIntent(ctx));
            else am.set(AlarmManager.RTC_WAKEUP, next, alarmPendingIntent(ctx));
        }
    }
    public static void cancel(Context ctx) {
        ((AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE)).cancel(alarmPendingIntent(ctx));
    }
    /** UI 显示"下次触发"。总开关关/无规则/无匹配 → null。 */
    public static Long nextFireMillis(Context ctx)

    /** 启动/开机时的补跑：任一启用规则在 [now-window, now] 内有错过点 → 触发一次同步，返回 true。 */
    public static boolean catchUpIfMissed(Context ctx) {
        if (!prefs(ctx).getBoolean(KEY_ENABLED, false)) return false;
        long window;
        try { window = Long.parseLong(prefs(ctx).getString(KEY_CATCHUP_WINDOW, "7200000")); }
        catch (NumberFormatException e) { window = 7200000L; }
        if (window <= 0) return false;
        long now = System.currentTimeMillis();
        for (ScheduleRule r : loadRules(ctx)) {
            Long missed = r.nextFire(calendarAt(now - window - 60000)); // 起点提前 1 分钟避开含端语义
            if (missed != null && missed <= now) {
                Compat.startService(ctx, new Intent(ctx, SyncService.class)); // 无 action/extra → 同步分支
                return true;
            }
        }
        return false;
    }

    private static PendingIntent alarmPendingIntent(Context ctx) {
        Intent intent = new Intent(ctx, SyncService.class);
        intent.setAction(ACTION_SYNC_SCHEDULE); // 坑 #1：必须 setAction，否则与周期闹钟共享 PendingIntent
        return Compat.getServicePendingIntent(ctx, 0, intent, Compat.FLAG_IMMUTABLE);
    }
}
```

- [ ] **步骤 2：SyncService 加 SYNC_SCHEDULE 分支 + RTC 修复**

`SyncService.java` 不定义新常量——`ACTION_SYNC_SCHEDULE` 的唯一来源是 `SyncSchedule`（坑 #1 要求真 action 与 extras 通道分离，常量放功能域主类）。`SyncService.java:87` 的 `String action = intent.getStringExtra(ACTION);` 之后、L89 前插：

```java
if (SyncSchedule.ACTION_SYNC_SCHEDULE.equals(intent.getAction())) {
    // 一次性闹钟链：先重排下一个点，再落入同步分支（syncRunning 已有跳过保护）
    SyncSchedule.scheduleNext(this);
}
```
（落入下方原有 if/else 即可——分支判断基于 `action` extra，计划触发 extra 为 null → 走同步分支。）

`SyncService.java:207`：`alarmManager.setRepeating(AlarmManager.RTC, ...)` → `AlarmManager.RTC_WAKEUP`，行尾加注释 `// WAKEUP：熄屏休眠也触发（原 RTC 熄屏静默失效）`。

- [ ] **步骤 3：编译 + 全量 JVM 测试**

运行：`./gradlew :MobileOrg:compileDebugJavaWithJavac :MobileOrg:testDebugUnitTest -q`
预期：编译通过、全部 PASS（纯逻辑已被任务 1/2 覆盖，本任务是 Android 壳，无新增 JVM 测试）

- [ ] **步骤 4：Commit**

```bash
git add MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java MobileOrg/src/main/java/com/matburt/mobileorg/Services/SyncService.java MobileOrg/src/main/java/com/matburt/mobileorg/util/ReminderScheduler.java
git commit -m "feat(schedule): 一次性闹钟链调度器接入 SyncService，顺手修周期同步 RTC→RTC_WAKEUP"
```

---

### 任务 4：资源——strings / arrays / preferences.xml

**依赖：** 无
**文件集：** `MobileOrg/src/main/res/values/strings.xml`, `MobileOrg/src/main/res/values-zh/strings.xml`, `MobileOrg/src/main/res/values/arrays.xml`, `MobileOrg/src/main/res/xml/preferences.xml`
**导出/变更接口：** 无
**消费接口：** 无
**复杂度：** quick

**文件：**
- 修改：4 个资源文件（位置见下）

- [ ] **步骤 1：strings.xml（英文，`preference_autosync` 条目附近 + `key_autoSyncInterval` 的 key_ 区块附近）**

```xml
<string name="preference_syncSchedule">Scheduled sync</string>
<string name="preference_syncSchedule_summary">Sync automatically at predefined time points</string>
<string name="preference_syncSchedule_exact">Exact timing</string>
<string name="preference_syncSchedule_exact_summary">Wake the device precisely at scheduled times (needs exact-alarm permission)</string>
<string name="preference_syncSchedule_catchup">Catch-up window</string>
<string name="preference_syncSchedule_catchup_summary">Run a sync on wake-up if a scheduled point was missed within this window</string>
<string name="preference_syncSchedule_rules">Sync schedule rules</string>
<string name="preference_syncSchedule_rules_summary">Manage time-point rules</string>
<string name="sync_schedule_title">Sync schedule</string>
<string name="sync_schedule_empty">No rules yet. Tap + to add one.</string>
<string name="sync_schedule_add">Add rule</string>
<string name="sync_schedule_delete">Delete</string>
<string name="sync_schedule_save">Save</string>
<string name="sync_schedule_cancel">Cancel</string>
<string name="sync_schedule_mode_time">Time points</string>
<string name="sync_schedule_mode_cron">Cron expression</string>
<string name="sync_schedule_cron_hint">minute hour day month weekday — e.g. 30 17 * * 1-5</string>
<string name="sync_schedule_invalid_cron">Invalid cron expression: %s</string>
<string name="sync_schedule_next_fire">Next: %s</string>
<string name="sync_schedule_never">No upcoming trigger</string>
<string name="sync_schedule_every_day">Every day</string>
<string name="key_syncScheduleEnabled">syncScheduleEnabled</string>
<string name="key_syncScheduleExact">syncScheduleExact</string>
<string name="key_syncScheduleCatchUpWindow">syncScheduleCatchUpWindow</string>
<string name="key_syncScheduleRules">syncScheduleRules</string>
```

- [ ] **步骤 2：values-zh/strings.xml 对应中文（`preference_autosync` 区块 L109-112 附近）**

```xml
<string name="preference_syncSchedule">定时同步</string>
<string name="preference_syncSchedule_summary">在预定义时间点自动同步</string>
<string name="preference_syncSchedule_exact">精确触发</string>
<string name="preference_syncSchedule_exact_summary">到点精确唤醒设备同步（需精确闹钟权限）</string>
<string name="preference_syncSchedule_catchup">补跑窗口</string>
<string name="preference_syncSchedule_catchup_summary">错过的触发点在此窗口内，唤醒后补同步一次</string>
<string name="preference_syncSchedule_rules">同步计划规则</string>
<string name="preference_syncSchedule_rules_summary">管理时间点规则</string>
<string name="sync_schedule_title">同步计划</string>
<string name="sync_schedule_empty">还没有规则，点 + 添加。</string>
<string name="sync_schedule_add">添加规则</string>
<string name="sync_schedule_delete">删除</string>
<string name="sync_schedule_save">保存</string>
<string name="sync_schedule_cancel">取消</string>
<string name="sync_schedule_mode_time">时间点</string>
<string name="sync_schedule_mode_cron">Cron 表达式</string>
<string name="sync_schedule_cron_hint">分 时 日 月 周 — 例：30 17 * * 1-5</string>
<string name="sync_schedule_invalid_cron">Cron 表达式无效：%s</string>
<string name="sync_schedule_next_fire">下次：%s</string>
<string name="sync_schedule_never">无即将到来的触发</string>
<string name="sync_schedule_every_day">每天</string>
```
（4 个 key_ 与英文侧相同，中文文件若无 key_ 区块则只加 UI 字符串——先读该文件确认惯例。）

- [ ] **步骤 3：arrays.xml（`syncIntervalsVals` 之后）**

```xml
<string-array name="syncScheduleCatchUpWindows">
    <item>Off</item>
    <item>30 min</item>
    <item>1 hour</item>
    <item>2 hours</item>
    <item>4 hours</item>
</string-array>
<string-array name="syncScheduleCatchUpWindowsVals">
    <item>0</item>
    <item>1800000</item>
    <item>3600000</item>
    <item>7200000</item>
    <item>14400000</item>
</string-array>
```
（数组条目目前是英文原文——`syncIntervals` 也是英文 `"5 min"`，跟随惯例不在 arrays 做本地化。）

- [ ] **步骤 4：preferences.xml 同步区块（`syncWifiOnly` 之后、`</PreferenceCategory>` 前，照 `preferences.xml:68-74` 的 intent 先例）**

```xml
<CheckBoxPreference
    android:defaultValue="false"
    android:key="@string/key_syncScheduleEnabled"
    android:summary="@string/preference_syncSchedule_summary"
    android:title="@string/preference_syncSchedule" />

<CheckBoxPreference
    android:defaultValue="false"
    android:dependency="@string/key_syncScheduleEnabled"
    android:key="@string/key_syncScheduleExact"
    android:summary="@string/preference_syncSchedule_exact_summary"
    android:title="@string/preference_syncSchedule_exact" />

<ListPreference
    android:defaultValue="7200000"
    android:dependency="@string/key_syncScheduleEnabled"
    android:entries="@array/syncScheduleCatchUpWindows"
    android:entryValues="@array/syncScheduleCatchUpWindowsVals"
    android:key="@string/key_syncScheduleCatchUpWindow"
    android:summary="@string/preference_syncSchedule_catchup_summary"
    android:title="@string/preference_syncSchedule_catchup" />

<Preference
    android:dependency="@string/key_syncScheduleEnabled"
    android:summary="@string/preference_syncSchedule_rules_summary"
    android:title="@string/preference_syncSchedule_rules" >
    <intent
        android:targetPackage="com.matburt.mobileorg"
        android:targetClass="com.matburt.mobileorg.Gui.Settings.SyncScheduleActivity" />
</Preference>
```

- [ ] **步骤 5：资源编译验证 + Commit**

运行：`./gradlew :MobileOrg:processDebugResources -q`
预期：BUILD SUCCESSFUL（引用的 key/array 全部存在）

```bash
git add MobileOrg/src/main/res/values/strings.xml MobileOrg/src/main/res/values-zh/strings.xml MobileOrg/src/main/res/values/arrays.xml MobileOrg/src/main/res/xml/preferences.xml
git commit -m "feat(schedule): 定时同步设置项资源（总开关/精确/补跑窗口/规则入口）"
```

---

### 任务 5：SyncScheduleActivity 规则列表与编辑对话框

**依赖：** 任务 2, 任务 3, 任务 4
**文件集：** `MobileOrg/src/main/java/com/matburt/mobileorg/Gui/Settings/SyncScheduleActivity.java`, `MobileOrg/src/main/java/com/matburt/mobileorg/Gui/Settings/SyncScheduleAdapter.java`, `MobileOrg/src/main/res/layout/activity_sync_schedule.xml`, `MobileOrg/src/main/res/layout/item_sync_schedule.xml`, `MobileOrg/src/main/res/layout/dialog_sync_schedule_edit.xml`, `MobileOrg/src/main/AndroidManifest.xml`
**导出/变更接口：** `MobileOrg/src/main/java/com/matburt/mobileorg/Gui/Settings/SyncScheduleActivity.java::SyncScheduleActivity`, `MobileOrg/src/main/java/com/matburt/mobileorg/Gui/Settings/SyncScheduleAdapter.java::SyncScheduleAdapter`
**消费接口：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::loadRules`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::saveRules`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::nextFireMillis`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/ScheduleRule.java::nextFire`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/CronExpression.java::parse`
**复杂度：** standard

**文件：**
- 创建：2 个 Java 类 + 3 个布局
- 修改：`AndroidManifest.xml`（`ThemeEditorActivity` 声明附近，先读 L246 附近模仿属性风格）

- [ ] **步骤 1：布局文件**

`activity_sync_schedule.xml`：先读 `res/layout/activity_theme_editor.xml` 模仿其结构（toolbar/标题 + 内容区），内容区 = `RecyclerView`（id `sync_schedule_list`）+ 空态 `TextView`（id `sync_schedule_empty`，text=`@string/sync_schedule_empty`）+ `FloatingActionButton`（id `sync_schedule_add`，contentDescription=`@string/sync_schedule_add`）。

`item_sync_schedule.xml`：横向 `SwitchCompat`（id `item_enabled`）+ 竖排两行文本：`item_title`（主描述）、`item_subtitle`（下次触发，textColor 用 `?android:attr/textColorSecondary`）。

`dialog_sync_schedule_edit.xml`：
- `RadioGroup`（id `mode_group`）两个 `RadioButton`：`mode_time`（`@string/sync_schedule_mode_time`）、`mode_cron`（`@string/sync_schedule_mode_cron`）
- 时间区（id `time_section`，LinearLayout）：`TimePicker`（id `time_picker`，`timePickerMode="spinner"` 适配对话框尺寸）、`ChipGroup`（id `weekday_group`，`app:chipSpacingHorizontal="0dp"`，7 个可勾选 `Chip`（`checkable="true"`，id `wd_0`..`wd_6`，标题在 Java 里用 `DateFormatSymbols` 短星期填——避免硬编码英文）
- 表达式区（id `cron_section`，不可见）：`TextInputLayout` + `TextInputEditText`（id `cron_input`，hint=`@string/sync_schedule_cron_hint`）+ 预览 `TextView`（id `cron_preview`）

- [ ] **步骤 2：SyncScheduleAdapter**

`RecyclerView.Adapter<VH>`：VH 持 SwitchCompat + 两个 TextView。`bind` 时：主文本 = 规则描述（结构化 → `HH:mm · 周短名列表`（全选 → `@string/sync_schedule_every_day`；`SimpleDateFormat("HH:mm")` 格式化时间；`DateFormatSymbols.getInstance().getShortWeekdays()` 取本地化短名，按勾选的 weekdays 索引 0=周日 拼接）；表达式 → 原文）。副文本 = `rule.nextFire(now)` 非空 → `getString(R.string.sync_schedule_next_fire, SimpleDateFormat("MM-dd HH:mm").format(...))`，null → `@string/sync_schedule_never`。Switch 监听 → 回调接口 `OnRuleChanged`（Activity 实现：重建该规则 enabled 字段 → `SyncSchedule.saveRules` → 刷新）。

- [ ] **步骤 3：SyncScheduleActivity**

骨架（跟随 `SettingsActivity.java:60-64` 的主题模式）：
```java
public class SyncScheduleActivity extends AppCompatActivity {
    private List<ScheduleRule> rules;
    private SyncScheduleAdapter adapter;

    protected void onCreate(Bundle savedInstanceState) {
        OrgUtils.setTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sync_schedule);
        OrgUtils.applyCustomThemeWindow(this);
        setTitle(R.string.sync_schedule_title);
        rules = SyncSchedule.loadRules(this);
        adapter = new SyncScheduleAdapter(rules, this::onRuleChanged, this::showEditDialog);
        // RecyclerView 绑定 + FAB 点击 → showEditDialog(null)
        // 空态切换：rules.isEmpty() ? VISIBLE : GONE（updateEmptyState() 在每次刷新后调）
    }
    private void onRuleChanged(ScheduleRule updated) {
        // 按 id 替换 rules 中对应条目 → SyncSchedule.saveRules(this, rules) → adapter.notifyDataSetChanged() + updateEmptyState()
    }
}
```

编辑对话框 `showEditDialog(ScheduleRule existing)`：inflate `dialog_sync_schedule_edit.xml` → `AlertDialog.Builder(this).setTitle(existing == null ? R.string.sync_schedule_add : R.string.sync_schedule_edit).setView(view)`。行为：
- 模式 RadioGroup 切换：`time_section`/`cron_section` 可见性互换；切到 cron 且已有结构化值 → 用结构化生成的等价表达式预填输入框
- cron 输入 `TextWatcher`：每次变更 `CronExpression.parse`——成功 → 预览显示 `sync_schedule_next_fire + 计算出的时间`；失败 → 预览显示 `sync_schedule_invalid_cron + e.getMessage()`（保存按钮置灰）
- 保存：结构化模式 → 校验 weekdays 有勾选（无勾选 Toast 提示不保存）；`ScheduleRule.structured(UUID.randomUUID().toString(), true, hour, minute, weekdays)`（existing != null 时沿用其 id 与 enabled）；表达式模式 → `ScheduleRule.expression(...)`。existing != null 时对话框附加中性按钮"删除"（`sync_schedule_delete`）→ 从 rules 移除 → `saveRules`
- 保存/删除后 `SyncSchedule.saveRules`（内部已重排闹钟）→ 刷新列表

- [ ] **步骤 4：Manifest 注册**

`AndroidManifest.xml`：在 `ThemeEditorActivity`（约 L246）旁注册：
```xml
<activity
    android:name=".Gui.Settings.SyncScheduleActivity"
    android:label="@string/sync_schedule_title" />
```
（先读该段确认是否需要 `exported`/`parentActivityName` 等属性——模仿 ThemeEditorActivity 的写法。）

- [ ] **步骤 5：编译 + 全量 JVM 测试 + Commit**

运行：`./gradlew :MobileOrg:compileDebugJavaWithJavac :MobileOrg:testDebugUnitTest -q`
预期：编译通过、全部 PASS

```bash
git add MobileOrg/src/main/java/com/matburt/mobileorg/Gui/Settings/SyncScheduleActivity.java MobileOrg/src/main/java/com/matburt/mobileorg/Gui/Settings/SyncScheduleAdapter.java MobileOrg/src/main/res/layout/activity_sync_schedule.xml MobileOrg/src/main/res/layout/item_sync_schedule.xml MobileOrg/src/main/res/layout/dialog_sync_schedule_edit.xml MobileOrg/src/main/AndroidManifest.xml
git commit -m "feat(schedule): 规则列表页与双轨编辑对话框（时间点/cron 实时校验）"
```

---

### 任务 6：导出/导入、偏好接线、启动挂载

**依赖：** 任务 3, 任务 4
**文件集：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncConfigHelper.java`, `MobileOrg/src/main/java/com/matburt/mobileorg/Settings/SettingsActivity.java`, `MobileOrg/src/main/java/com/matburt/mobileorg/OrgData/MobileOrgApplication.java`, `MobileOrg/src/main/java/com/matburt/mobileorg/Services/MobileOrgStartupIntentReceiver.java`
**导出/变更接口：** 无
**消费接口：** `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::scheduleNext`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::catchUpIfMissed`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::KEY_ENABLED`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::KEY_EXACT`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::KEY_CATCHUP_WINDOW`, `MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncSchedule.java::KEY_RULES`
**复杂度：** standard

**⚠️ 开始前：** 检查 `git status`——若 `SyncConfigHelper.java`（主题 key static 块）与 `CustomThemeTest.java` 仍未提交，**先询问用户**如何处置（单独先提交/与本任务合并），不得静默混合提交。

**文件：**
- 修改 4 个 Java 文件（位置均已勘察）

- [ ] **步骤 1：SyncConfigHelper 纳入新 key**

`SyncConfigHelper.java:28-31` `BOOLEAN_KEYS` 加 `"syncScheduleEnabled"`, `"syncScheduleExact"`；`SyncConfigHelper.java:33-49` `SYNC_KEYS` 加 `"syncScheduleEnabled"`, `"syncScheduleExact"`, `"syncScheduleCatchUpWindow"`, `"syncScheduleRules"`。导出/导入逻辑无需改动（非布尔 key 走 putString/getString 通路，rules 的 JSON 字符串自动随之；导入端 `version != FORMAT_VERSION` 仍拒版本 1——格式未变，不升版本）。

- [ ] **步骤 2：SettingsActivity 偏好监听与授权引导**

`SettingsActivity.java` 构造器初始化区（`init()` 内，仿 `KEY_AUTO_SYNC_INTERVAL` 的 `getString(R.string.key_...)` 模式）加 4 个**本类私有字段** `KEY_SCHEDULE_ENABLED`/`KEY_SCHEDULE_EXACT`/`KEY_SCHEDULE_CATCHUP`/`KEY_SCHEDULE_RULES`（值分别取 `R.string.key_syncScheduleEnabled` 等——与本类现有字段命名惯例一致，不必与 `SyncSchedule.KEY_*` 常量同名，prefs key 字符串值相同即可）。`onSharedPreferenceChanged`（L106-113）现有结构是"语言分支 return → 统一 `updatePreferenceSummary(key)`"，在 `updatePreferenceSummary(key);` **之后**追加（无需 return）：

```java
if (key.equals(KEY_SCHEDULE_ENABLED) || key.equals(KEY_SCHEDULE_EXACT)
        || key.equals(KEY_SCHEDULE_CATCHUP) || key.equals(KEY_SCHEDULE_RULES)) {
    com.matburt.mobileorg.util.SyncSchedule.scheduleNext(this);
    if (key.equals(KEY_SCHEDULE_EXACT) && appSettings.getBoolean(KEY_SCHEDULE_EXACT, false)
            && Build.VERSION.SDK_INT >= 31) {
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am != null && !am.canScheduleExactAlarms()) {
            Toast.makeText(this, R.string.preference_syncSchedule_exact_summary, Toast.LENGTH_LONG).show();
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + getPackageName())));
        }
    }
}
```
（`updatePreferenceSummary` L163-204 加 `KEY_SCHEDULE_CATCHUP` 分支：`lookUpValueFromArray(this, R.array.syncScheduleCatchUpWindows, R.array.syncScheduleCatchUpWindowsVals, value)`——其余 3 个 key 无 summary 需求。注意精确权限检查包 `SDK_INT >= 31` 守卫（`canScheduleExactAlarms()` 在低版本抛 `NoSuchMethodError`，坑 #3——此处直接调用，守卫必须在本行之前）。`onActivityResult` 导入成功分支（L284-297）的 `initSettings()` 后补 `SyncSchedule.scheduleNext(this)` 作为导入兜底。）

- [ ] **步骤 3：启动/开机挂载**

`MobileOrgApplication.java:45-46`（`SyncService.startAlarm` 之后）加：
```java
com.matburt.mobileorg.util.SyncSchedule.scheduleNext(getApplicationContext());
com.matburt.mobileorg.util.SyncSchedule.catchUpIfMissed(getApplicationContext());
```
`MobileOrgStartupIntentReceiver.java:26-27`（`SyncService.startAlarm(context)` 的 if 块之后，无条件执行——补跑判断自身检查 KEY_ENABLED）加同样两行。均在现有 try-catch 或独立 try-catch 内（跟随各文件现有错误处理风格）。

- [ ] **步骤 4：编译 + 全量 JVM 测试**

运行：`./gradlew :MobileOrg:compileDebugJavaWithJavac :MobileOrg:testDebugUnitTest -q`
预期：编译通过、全部 PASS

- [ ] **步骤 5：Commit**

```bash
git add MobileOrg/src/main/java/com/matburt/mobileorg/util/SyncConfigHelper.java MobileOrg/src/main/java/com/matburt/mobileorg/Settings/SettingsActivity.java MobileOrg/src/main/java/com/matburt/mobileorg/OrgData/MobileOrgApplication.java MobileOrg/src/main/java/com/matburt/mobileorg/Services/MobileOrgStartupIntentReceiver.java
git commit -m "feat(schedule): 配置导出/导入新 key、偏好重排接线、启动与开机补跑挂载"
```
（若步骤 0 用户选择合并提交主题改动，追加 `MobileOrg/src/androidTest/java/com/matburt/mobileorg/test/Gui/Theme/CustomThemeTest.java` 并在 commit message 中注明。）

---

### 任务 7：端到端验证与 CI

**依赖：** 任务 5, 任务 6
**文件集：** 无
**导出/变更接口：** 无
**消费接口：** 无
**复杂度：** quick

- [ ] **步骤 1：全量 JVM 测试 + 资源检查**

运行：`./gradlew :MobileOrg:testDebugUnitTest :MobileOrg:compileDebugJavaWithJavac -q`
预期：全部 PASS、BUILD SUCCESSFUL

- [ ] **步骤 2：推送触发 CI 并跟踪结论**

```bash
git push origin main && ./ci-watch.sh
```
预期：Build APK 成功（不编译 test 源集）；Instrumentation Tests 通过（94 个存量测试 + 本计划未新增 androidTest）

- [ ] **步骤 3：真机手测清单（需用户配合，`./deploy.sh` 安装后逐项过）**

1. 设置 → 同步 → 开"定时同步" → 进"同步计划规则" → 添加"每天 当前时间+2 分钟" → 回桌面等待 → 到点前台服务通知出现、状态栏同步跑完
2. 规则列表副文本显示正确的"下次"时间
3. 添加 cron 表达式 `30 17 * * 1-5` → 预览显示正确下次触发（工作日 17:30）
4. 输入非法表达式（如 `@daily`）→ 实时报错、保存禁用
5. 开"精确触发" → 跳系统设置授权页（API 31+）
6. 补跑：添加"每天 当前时间-1 分钟"（窗口默认 2h）→ 杀掉 app → 重新打开 → 自动补同步一次
7. 导出同步配置 → JSON 含 `syncScheduleRules` → 清数据重装（**用 deploy.sh 安装覆盖，绝不 adb uninstall**）→ 导入 → 规则恢复
8. 关闭总开关 → 闹钟取消（下次触发不发生）

- [ ] **步骤 4：收尾**

按 `docs/review-checklist.md` 四步验收；bug 落 `docs/pitfalls.md`；更新博文（清单内有路径）。

---

## 并行执行图

> 仅 `parallel-executing-plans` 使用；`serial-executing-plans` 忽略本节。

**Critical Path:** 任务 1 → 任务 2 → 任务 3 → 任务 5

- Wave 1（无依赖）：任务 1, 任务 4
- Wave 2（依赖 Wave 1）：任务 2（依赖 1）
- Wave 3（依赖 Wave 2）：任务 3（依赖 2）
- Wave 4（依赖 Wave 3）：任务 5（依赖 2, 3, 4）, 任务 6（依赖 3, 4）
- Wave FINAL（所有任务完成后）：F1 规格合规、F2 代码质量、F3 真实手测、F4 范围保真
