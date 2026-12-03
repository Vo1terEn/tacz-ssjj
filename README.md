# [SSJJRPG] 生死狙击冒险枪包 1.1.53

Minecraft 1.20.1。沿用 Forge 47.4.28 / TaCZ 1.2.0 的项目基线，可选 Cloth Config 11 和 Yes Steve Model 2.6.5。

## 1.1.53 兼容修复

新安装请用兼容修复配对包。已安装 1.1.53 枪包的玩家可以直接替换主模组。[兼容修复安装包](https://github.com/Vo1terEn/tacz-ssjj/releases/download/v1.1.53/SSJJRPG-1.1.53-compat-MC1.20.1.zip) · [主模组 JAR](https://github.com/Vo1terEn/tacz-ssjj/releases/download/v1.1.53/SSJJRPG-1.1.53-compat.jar) · [SHA-256](https://github.com/Vo1terEn/tacz-ssjj/releases/download/v1.1.53/SHA256SUMS-compat.txt)

- 延后屏障血量初始化，临时生物预览可以与 Apothic Attributes 共存。
- 保留 TaCZ 的原生弹丸回调与命中前事件，修复 TaCZ Tweaks 爆炸伤害注入冲突，并维持 Arcana 的事件重定向兼容。
- `/kill` 在原版命令入口为已选目标开启临时豁免，保留 RevelationFix 使用的原版调用。高抗性和阿瑞斯满减伤玩家可以正常死亡、重生。

Apothic Attributes 1.3.7、TaCZ 1.2.0-hotfix 和 TaCZ Tweaks 3.0.0-alpha.12 同时加载的隔离回归通过。RevelationFix 4.9 的整合包副本通过创建世界界面测试。另在隔离 Forge 世界验证授权自杀、控制台点名、高抗性、阿瑞斯满减伤与重生。Arcana 的原生命中前事件注入点通过 TaCZ 字节码和模拟重定向复核，Arcana 1.4.2 的完整整合包仍待实测。

## 安装

退出游戏并备份旧版文件和自定义配置。解压 `SSJJRPG-1.1.53-compat-MC1.20.1.zip`，将 `mods/SSJJRPG-1.1.53-compat.jar` 与 `tacz/SSJJRPG-1.1.53-gunpack.zip` 成对放入实例对应目录，移走本项目旧版文件。枪包保持 ZIP 格式。已有实例可继续使用自己的配置，首次安装可使用随包模板。联机双方使用同版配对文件。

## 本版变化

- 减少实体生命值读取中的重复能量判定。原版生命值和受上限约束的返回值一致时直接返回。
- 普通非玩家实体的能量属性使用原版缓存，减少临时属性实例和修饰器复制。玩家手持装备切换和残留修饰器继续走实时校正。
- 纳入阿瑞斯死亡与能量抗性修复，避免减伤保住生命值后仍提前进入玩家死亡流程。保留正常死亡、重生与有权限玩家的自杀命令。
- 延续已有的 TACZExpands 命中事件兼容修复，本次重新验证事件注入与普通子弹、创造强化石结算。

## 验证与来源

本轮重新编译两个性能修改类，并把两个目标方法移植到已构建的本地死亡修复增量。离线回归执行生产方法体，实体与世界访问使用适配夹具，属性公式使用真实 Minecraft 属性实现。JDK 17 和 21 检查通过。两个运行类的 144 个方法引用和 45 个字段引用通过 Forge 47.4.28 / TaCZ 1.2.0 链接检查。

10,000 次未变化的生命值读取中，能量判定调用从 10,000 次降为 0。20,000 次普通实体属性查询的线程分配量在离线夹具中从约 4 MB 降为 0。该结果只覆盖查询路径，完整整合包的 MSPT、GC 与帧率收益需同场景复测。

TaCZ 1.2.0、1.1.8-hotfix2、1.1.5 的实际字节码通过核心脚本和模拟 Mixin 重定向检查，真实 Forge 事件总线通过普通命中与创造强化石结算回归。用户日志中的 Arcana 1.4.2 / TaCZ 1.2.0-hotfix 完整组合尚待实测。本轮验证范围为离线回归与打包检查。

发布副本由本地 `1.1.52-spark1` 更新包内版本元数据并重新打包，包含此前 `1.1.52-ares-death1` 增量。可浏览源码和历史制作链见 [mods/README.md](mods/README.md)，运行包来源见 [runtime-manifest.json](runtime-manifest.json)。

下载与 SHA-256 见 [GitHub Release](https://github.com/Vo1terEn/tacz-ssjj/releases/tag/v1.1.53)。原创代码和素材授权见 [LICENSE](LICENSE) 与 [第三方许可](THIRD_PARTY_LICENSES.md)。
