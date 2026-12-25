# 大雄 Daxiong

**大雄 · 液态玻璃代理客户端**，Android 平台，代理核心为 [mihomo](https://github.com/MetaCubeX/mihomo)（MetaCubeX）。

液态玻璃界面 + 自定义壁纸/主题 + 大圆形电源键 + 熊爪快捷磁贴。
设计原则：**不臃肿、不复杂、不费电**——抄各家的好，丢各家的坏。

- 作者 TG：[@D6X88](https://t.me/D6X88)
- 官方频道：[t.me/xijinping5864](https://t.me/xijinping5864)
- 社区：本项目在 [LINUX DO](https://linux.do) 社区分享，感谢社区佬友们的反馈与支持。

## 下载

到本仓库的 [Releases](../../releases) 下载最新 APK（arm64，Android 8.0+）。
APK 为自签包，安装时需允许「未知来源/未知应用」，系统若提示风险选「仍要安装」。

## 怎么用（三步）

1. 打开 App →「配置」页 → 粘贴订阅链接导入（或剪贴板/文件/深链导入）
2. 「代理」页选一个节点（可全部测速、按延迟排序）
3. 回「仪表盘」点大电源键，允许 VPN 权限，即连接

## 四档结构

| 档 | 内容 |
|---|---|
| 仪表盘 | 电源键、状态/时长、上下行速度、模式（规则/全局/直连）、当前节点、内网/出口 IP、订阅用量、一览（节点数/策略组/规则数/核心版本/内存） |
| 代理 | 策略组视图、节点列表（国旗、延迟药丸、搜索、全部/单个测速、自动排序） |
| 配置 | 多订阅管理、导入（URL/剪贴板/文件/深链/节点链接）、更新订阅、点按改名、订阅流量与到期、配置查看/编辑、备份与恢复（含 WebDAV） |
| 工具 | 壁纸与主题、名称与 Logo、在线面板、连接/请求记录、自定义规则、链式代理、覆写、分应用代理、日志、快捷磁贴、桌面快捷方式、电池优化、免责声明、关于 |

## 功能

- **真实核心**：mihomo v1.19.36，经 [oviron/libmihomo-android](https://github.com/oviron/libmihomo-android) v0.3.23 接入；TUN 全局代理（gvisor/system/mixed 可选），IPv4+IPv6 双栈，DNS 全劫持 + fake-ip，GEO 数据库预置（启动不联网下载）
- **模式真正分流**：规则按订阅分流（国内直连组保持默认）、全局全走节点、直连全直连，切换立即生效
- **订阅**：多配置切换、自动更新（关闭/6/12/24 小时）、流量/到期显示、改名不被更新覆盖；自动识别 Clash YAML、base64 订阅、ss/vmess/vless/trojan/hysteria2/tuic/socks/http 节点链接
- **在线面板**：实时速度、60 秒流量曲线、订阅用量、连接数、规则命中与出口链路统计
- **连接/请求记录**：目标、国旗、命中规则、完整链路、流量，可断开全部
- **自定义规则 / 链式代理 / 覆写**：规则优先于订阅、dialer-proxy 链式、局域网/DNS/嗅探/日志级别覆写，均热重载
- **分应用代理**：全部/仅选中/选中绕过，应用列表带真实图标+名称+包名、搜索、已选置顶、系统应用开关
- **液态玻璃 + 自定义**：壁纸（相册/预设、缩放位置、模糊/压暗/玻璃强度）、主题（深色/浅色/跟随系统、8 种主题色）、名称与 Logo 可改
- **熊爪磁贴 + 通知**：下拉快捷设置一键启停；通知标题实时显示 ↓↑ 速度、模式、节点、出口 IP
- **不费电**：刷新只在前台跑、无 WakeLock、单条通知、订阅自动更新低频可关
- **包体约 20MB**：核心 .so 压缩存放、GEO 数据库 xz 预压缩

## 更新（v0.01，versionCode 11）

- 出口 IP 多接口轮换查询（ipify / Cloudflare trace / ip.sb / ipinfo 等），
  失败自动换下一个、两轮重试；连接时查节点出口、未连接查本机公网，
  卡片标注清楚，仪表盘与在线面板共用结果，状态变化/切节点自动刷新，
  查不到显示可点的「点击重试」。

## 借鉴来源

功能与体验层面借鉴了以下成熟客户端，代码为大雄自己实现，未复制其 UI 代码：

| 功能 | 借鉴来源 |
|---|---|
| 四档结构（仪表盘/代理/配置/工具）、策略组、配置编辑、备份恢复、快捷方式、磁贴 | FlClash |
| 多订阅、定时更新、在线面板、连接/规则命中、自定义规则、链式代理、保活引导 | Clash Mi |
| 核心启动/TUN 交接流程 | ClashMetaForAndroid |
| 连接列表、日志页、规则集思路 | sing-box / Karing |
| 剪贴板/深链导入、分应用代理、路由预设 | v2rayNG / NekoBox |
| 一键首页、订阅流量/到期展示 | Hiddify / Happ |
| 节点卡片、国旗、延迟药丸、配置导出 | Stash / Shadowrocket |

## 构建

纯 Java（无 AndroidX/Flutter），手动构建链：`aapt2 → javac → d8 → arm64 .so → zipalign → apksigner`。

前置（不随仓库分发，自行准备）：

- JDK 21 + Android SDK（platform-35、build-tools 35.0.0），放到 `.toolchain/jdk` 与 `.toolchain/android-sdk`
- `libs/libmihomo-android-v0.3.23.aar`：从 [oviron/libmihomo-android](https://github.com/oviron/libmihomo-android) Releases 下载（校验值见 `libs/libmihomo-android-v0.3.23.aar.sha256`）
- `libs/kotlin-stdlib-2.0.21.jar`、`libs/xz-1.10.jar`：Maven Central 下载
- `geo/country.mmdb`、`geo/geosite.dat`：[MetaCubeX/meta-rules-dat](https://github.com/MetaCubeX/meta-rules-dat)
- 图标 mipmap PNG：自备（自适应图标 XML 已在 `res/mipmap-anydpi-v26/`）

```bash
export KEYSTORE_PASS='你的签名密码'
./build.sh   # 产物 dist/Daxiong-v0.01-arm64.apk
```

签名 keystore 不随仓库分发，首次构建时脚本会在本地生成 `daxiong-release.keystore`。

## 许可证

代理核心来自 [oviron/libmihomo-android](https://github.com/oviron/libmihomo-android) v0.3.23，
内嵌上游 [MetaCubeX/mihomo](https://github.com/MetaCubeX/mihomo) v1.19.36，
本项目按 **GNU GPL-3.0** 许可证开源，详见 [LICENSE](LICENSE)。

## 免责声明

大雄是开源的代理客户端工具，仅供学习交流与合法合规使用。使用者应遵守所在国家和地区的法律法规，
自行承担使用本软件产生的一切后果。本软件不提供任何节点、订阅或代理服务，不收集用户数据。
作者不对因使用本软件造成的任何损失承担责任。

## 作者

- TG 主页：[@D6X88](https://t.me/D6X88)
- TG 频道：[https://t.me/xijinping5864](https://t.me/xijinping5864)
