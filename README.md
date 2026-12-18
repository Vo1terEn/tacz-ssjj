# [SSJJRPG] 生死狙击冒险枪包 1.1.57

[下载 v1.1.57 正式版](https://github.com/Vo1terEn/tacz-ssjj/releases/tag/v1.1.57) · [SHA-256](SHA256SUMS) · [运行包清单](runtime-manifest.json)

适用于 Minecraft 1.20.1 Forge，需要 TaCZ。

## 本版变化

修复 [#10](https://github.com/Vo1terEn/tacz-ssjj/issues/10) 中的客户端崩溃。安装 TaCZ:Accel 时，GunsmithLib 测距可能触发 TaCZ 实体碰撞类加载失败。现在保留原有的 `AABB.clip` 调用，允许 TaCZ:Accel 正常注入。能量防卫者仍能命中与枪口重叠的目标。

## 安装与升级

退出游戏或关闭服务端，备份配置。移出旧版 SSJJRPG JAR 和旧版独立 SSJJRPG 枪包，保留 TaCZ 和其他枪包。将 SSJJRPG-1.1.57.jar 放入实例的 mods 目录。资源已内置，联机双方使用同一版本。

## 验证范围

在 TaCZ 1.2.0-hotfix2、TaCZ:Accel 1.3.6、Quantified API 2.2.4 和 GunsmithLib 7.0.1 的组合下，1.1.56 复现了相同的注入失败。1.1.57 通过了普通弹道命中、未命中、盾枪起点重叠和零长度射线测试。同一组兼容性测试也在 TaCZ 1.2.0 上通过。另通过 Forge 47.4.28 常规模组、Photon 光影及 Forge 47.4.16 搭配 TaCZ 1.1.8-hotfix 的隔离客户端测试。未测试完整报错整合包或独立服务端。

## 源码和授权

[模组源码与制作链](mods/README.md) · [TaCZ 数据和脚本](tacz/README.md) · [配置模板](config/ssjjrpg.toml) · [来源与校验](source-manifest.json)

仓库保留 Java 增量源码、构建工具及对应运行类的校验信息。完整构建还依赖历史二进制基线、外部映射和资源。原创代码与配置的授权见 [LICENSE](LICENSE)，第三方代码与美术资源的授权边界见 [第三方许可](THIRD_PARTY_LICENSES.md)。
