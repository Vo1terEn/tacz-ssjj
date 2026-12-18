# 模组源码与制作链 1.1.57

- `src/` 按 Java 包路径保存源码。`resources/` 包含 Forge 元数据、加载服务、Mixin 声明和核心脚本。枪械数据、Lua 和着色器位于 [tacz](../tacz/)。
- `patches/` 存放 ASM 增量与方法移植工具。部分运行类经过多次修改，原始 Java 文件与最终字节码之间还隔着这些补丁。
- `tools/` 存放素材加工脚本和重映射工具。脚本按原制作阶段组织，依赖当时的目录层级、资源和工具。请在独立副本中使用。
- [源码清单](source-manifest.json) 列出文件来源、源码 SHA-256 和对应顶层运行类的 SHA-256。来源中的阶段目录是制作记录。

## 本次构建

使用 JDK 17 编译 [清单](../runtime-manifest.json) 中的九个 Java 增量类并重映射。随后在固定基线上分别应用 [配件补丁](patches/shield_accessory_energy/PatchShieldEnergy.java) 和 [裁决之炎渲染补丁](patches/judgment_fx/PatchJudgmentFx.java)。后者将原有渲染事件交给 [JudgmentWorldBeam](src/cn/judgfire/JudgmentWorldBeam.java) 处理。

打包时同步覆盖 [盾枪碰撞脚本](resources/coremods/shield_muzzle_launch.js) 和 [ShieldMuzzle](src/cn/ssjjshield/ShieldMuzzle.java) 编译结果。替换基线的 `assets/` 和 `data/`，加入此次编译及移植的类，统一清单、Forge 和枪包版本。发布 JAR 与通过客户端验证的交付文件 SHA-256 相同。构建输入见 [运行包清单](../runtime-manifest.json)。

完整重建需要历史基线、Minecraft 和 Forge 映射、TaCZ、Oculus、ASM 与素材输入。当前仓库提供可浏览的制作源码和补丁，尚不能独立一键重建成品。
