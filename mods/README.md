# Java 源码与制作链 1.1.53

`src/` 按包路径提供作者快照，`resources/` 保留核心脚本和文本资源，`patches/` 记录历史 ASM 增量。

此前同步死亡修复的相关 Java 类与核心脚本，以及生命值和能量属性的性能方法。性能运行类通过两个方法的移植生成，制作步骤见 `patches/spark_performance_20261202/README.md`。

`source-manifest.json` 记录源码 SHA-256、来源位置和运行 class 校验。历史制作链依赖外部映射、库和成品基线，完整重建需要恢复这些输入与构建顺序。素材权利和署名见仓库许可文件。

兼容修复的 Java 类以 Java 17 字节码为目标，按 Forge 1.20.1 命名映射重映射，再与两个核心脚本一同覆盖到既有运行基线。`runtime-manifest.json` 记录同版本兼容附件及复核范围。
