# 06 Ignored 测试处理报告

`HomeInteractionTest` 原有一个类级 `@Ignore`，导致三个方法全部跳过：

1. `clickAddButton_opensRecordSheet`
2. `clickSearchEntry_opensSearchPageWithFoods`
3. `recordFood_updatesHomeTotal`

原始原因：Robolectric 首次运行需下载 100MB+ android-all-instrumented，旧本机代理网络卡住。不是功能断言失败。

处理：已移除类级 `@Ignore`，由 GitHub Actions 执行。CI 运行证据见最终验收报告。

注意：`recordFood_updatesHomeTotal` 原本只断言保存按钮可点，未读取首页总量。治理中保留该类用于恢复 smoke 覆盖，但真业务总量断言仍由 `TodayRemainingRealDbProjectionTest`、`WidgetRealDbRefreshTest` 与 `FoodDayGroupingTest` 承担。
