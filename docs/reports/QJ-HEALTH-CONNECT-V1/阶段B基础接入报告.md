# 阶段B 基础接入报告

- 工具链：AGP 8.7.3→8.9.1，Gradle 8.9→8.11.1，compileSdk/targetSdk 35→36，minSdk 26 不变。
- 依赖：`androidx.health.connect:connect-client:1.1.0`、`androidx.work:work-runtime-ktx:2.10.0`。
- Manifest：按实际使用类型声明 READ/WRITE 权限，声明 `com.google.android.apps.healthdata` 查询可见性与后台/历史读取权限。
- 新增 `healthconnect/` 基础类：Manager、Availability、PermissionManager、DataTypes、Error、Repository。
- 权限策略：不一次性申请全部权限；按数据类型分别申请；拒绝授权不会阻止其他功能。
