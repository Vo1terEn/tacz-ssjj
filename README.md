# [SSJJRPG] 生死狙击冒险枪包 1.1.56

[下载 v1.1.56 正式版](https://github.com/Vo1terEn/tacz-ssjj/releases/tag/v1.1.56) · [SHA-256](SHA256SUMS) · [运行包清单](runtime-manifest.json)

适用于 Minecraft 1.20.1 Forge，需要 TaCZ。

## 本版变化

- 修复裁决之炎第一人称快速转向时激光拖向旧落点的问题。光束每帧从当前枪口连向准星，第三人称和其他玩家视角仍使用世界坐标。保留原有枪身特效。
- 调整 Photon 下的光束、辉光和皮肤着色器，改善转向时的显示和墙体遮挡。
- 黯水晶「解放」在资源重载阶段预先解析四套特效、角色和动作，减少首次施放时的加载工作。

## 安装与升级

退出游戏或关闭服务端，备份配置。移出旧版 SSJJRPG JAR 和旧版独立 SSJJRPG 枪包，保留 TaCZ 和其他枪包。将 SSJJRPG-1.1.56.jar 放入实例的 mods 目录。资源已内置，联机双方使用同一版本。

## 验证范围

本次重新构建的 JAR 与原交付文件的 SHA-256 一致。该文件的历史隔离客户端测试覆盖 Forge 47.4.28 的常规模组组合和 Photon 模式，以及 Forge 47.4.16 的兼容模式，检查了光束转向、第三人称显示和解放技能加载。此次发布未重新运行客户端或独立服务端。

## 源码和授权

[模组源码与制作链](mods/README.md) · [TaCZ 数据和脚本](tacz/README.md) · [配置模板](config/ssjjrpg.toml) · [来源与校验](source-manifest.json)

仓库保留 Java 增量源码、构建工具及对应运行类的校验信息。完整构建还依赖历史二进制基线、外部映射和资源。原创代码与配置的授权见 [LICENSE](LICENSE)，第三方代码与美术资源的授权边界见 [第三方许可](THIRD_PARTY_LICENSES.md)。
