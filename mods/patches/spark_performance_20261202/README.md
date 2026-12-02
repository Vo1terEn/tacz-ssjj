# 性能增量制作步骤

在已构建的死亡修复基线上编译 `mods/src/cn/judgfire/BarrierHealth.java` 和 `EnergyAttributes.java`，目标字节码版本为 Java 17，使用 Minecraft 1.20.1 官方命名映射与 Forge/TaCZ 依赖。将编译结果重映射到运行命名后，执行 `ReplaceMethods baseline.jar compiled-runtime.jar output-directory`，把输出的两个 class 覆盖到基线归档。

移植器只采用 `BarrierHealth.readHealth` 与 `EnergyAttributes.value`，并校验其他方法体一致。当前主模组还依赖已发布基线中的历史 ASM 修改、资源和加载服务，恢复完整构建需要这些输入及顺序。测试夹具与本地日志保存在开发工作区。
