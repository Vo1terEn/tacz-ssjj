# [SSJJRPG] 生死狙击冒险枪包 1.1.58

[下载 v1.1.58 正式版](https://github.com/Vo1terEn/tacz-ssjj/releases/tag/v1.1.58) · [SHA-256](SHA256SUMS) · [运行包清单](runtime-manifest.json)

适用于 Minecraft 1.20.1 Forge，需要安装 TaCZ。

## 本版修复

修复 [#11](https://github.com/Vo1terEn/tacz-ssjj/issues/11) 报告的启动崩溃。与 TaCZ Dual Wield 同时安装时，双持模组现在能正常加载第三人称渲染逻辑。枪包的自定义模型和特效继续使用原生渲染。

## 安装与升级

退出游戏或关闭服务端，备份存档和配置。移出旧版 SSJJRPG JAR 和旧版独立 SSJJRPG 枪包，保留 TaCZ 与其他枪包。将 SSJJRPG-1.1.58.jar 放入实例的 `mods/` 目录。资源已内置，联机双方使用同一版本。

## 验证范围

在 Forge 47.4.10、TaCZ 1.2.0-hotfix、Dual Wield preview59、TaCZ Tweaks 2.15.0 和 Pufferfish’s Skills 0.19.2 的组合下验证了启动、进入世界与第一、第三人称渲染。另通过 Arcana 与 Tweaks、TaCZ:Accel 与 GunsmithLib、常规模组、Photon 光影和旧版 TaCZ 的隔离客户端测试。未测试完整 DeceasedCraft 整合包或独立服务器。

## 源码和授权

[模组源码与制作链](mods/README.md) · [TaCZ 数据和脚本](tacz/README.md) · [配置模板](config/ssjjrpg.toml) · [来源与校验](source-manifest.json)

仓库保留 Java 增量源码、构建工具及对应运行类的校验信息。完整构建还依赖历史二进制基线、外部映射和资源。原创代码与配置的授权见 [LICENSE](LICENSE)，第三方代码与美术资源的授权边界见 [第三方许可](THIRD_PARTY_LICENSES.md)。
