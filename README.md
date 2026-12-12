# Cage

<!-- readmeter:views -->
![README](https://github.com/LIghtJUNction/gh-readmeter/releases/download/portfolio-readmeters/repo-1494212935.gif)![README views (estimated)](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fapi.github.com%2Frepos%2FLIghtJUNction%2Fgh-readmeter%2Freleases%2Fassets%2F872163395&query=%24.download_count&label=README%20%E6%9F%A5%E7%9C%8B%E6%AC%A1%E6%95%B0%EF%BC%88%E4%BC%B0%E7%AE%97%EF%BC%89&style=flat-square&labelColor=24292f&color=087f70)
<!-- /readmeter:views -->

Cage 在 Android 工作资料里安装同一个应用。系统为它分配独立的用户身份和数据目录。个人空间里的应用继续使用原来的文件、权限和登录状态。两个空间共用系统、硬件和应用程序版本。

Cage 由工作资料管理器、Root 防火墙、目录挂载组件和 LSPosed 模块组成。应用没有申请联网权限，不创建 VPN。整个安装流程在本机完成。

> **预览版**　适合在测试设备上验证首次启动、断网行为和文件访问。工作资料隔离本地数据，不会改变硬件身份、网络指纹、账号历史或系统完整性结果。Cage 不隐藏已有 VPN。请勿依赖此版本提供开机全程断网。

## 开始使用

1. 在主用户中安装 Cage，点击「创建工作资料」，完成 Android 的设置向导。若已有其他管理员创建的工作资料，请保留原资料，换一台可用设备测试。
2. 点击「打开工作版 Cage」，或从工作标签打开带公文包标记的 Cage。网络和应用管理需要在**工作资料中**授权 Root。只给个人空间授权可能无效。
3. 首次打开工作版时，Cage 先尝试阻断出站流量。确认显示「已断网」后，点「添加应用」，搜索包名并确认。Cage 调用系统安装已有程序，不读取或搬运个人应用目录。工作资料内已存在的包会从候选列表中排除。
4. 如需联网，点「网络接口」→「选择唯一放行的接口」。例如，选择 `wlan0` 后，其他接口继续受阻。系统必须已有经所选接口可用的路由。规则按接口名生效，不绑定特定 Wi-Fi 热点。
5. 如需独立剪贴板，在 LSPosed 中启用 Cage，仅勾选工作资料内需要隔离的普通应用，再重启目标应用。Cage 只保留每个进程内第一项纯文本，进程退出后消失。

主界面的上方连线表示网络放行，下方连线表示文件选择器中可用的文档目录。未通过核验时，工作版 Cage 不提供添加或启动应用的操作。系统桌面上的现有应用入口仍可使用。

## 两种挂载

两种模式都只使用**当前工作资料**中的目录，默认只读。开启读写前，请确认目标应用可以修改源文件。

| 操作 | 目标应用看到的位置 | 有效期和限制 |
| --- | --- | --- |
| 挂载到系统文件选择器 | 系统选择器中的 `Cage · 目录名` | 保留授权直到卸载或系统撤销。需要应用支持 Android 文档选择器。读写模式支持创建、修改，不代理删除和重命名。 |
| 挂载到应用路径 | 目标应用外部 `files/Cage/挂载名` | 仅当前主进程的挂载命名空间。进程全部退出后，需要重新挂载。读写模式可以修改或删除源文件。 |

**文档目录**　打开「目录挂载」→「挂载到系统文件选择器」，选择本机存储下的目录。目标应用再通过系统文件选择器打开授权的目录或文件。Cage 拒绝云端提供方、重叠目录和递归挂载。应用单独取得的其他文件权限仍然有效。

**应用路径**　先启动已添加的普通应用，确保其外部 `files` 目录已存在。返回 Cage，点「挂载到应用路径」，选择应用。源路径填写工作资料 `Download` 下的子目录，例如 `相机/旅行`。挂载名可填 `Photos`。在「核验或卸载应用路径」中选择记录，核验当前进程的挂载编号和读写模式。

原生挂载需要独立 UID、默认主进程名、独立挂载命名空间，以及内核的 `open_tree`、`mount_setattr` 和 `move_mount` 支持。Android FUSE、SELinux 和厂商内核仍会限制文件访问。共享挂载点、非空目标、符号链接和不受支持的环境会被拒绝。卸载目录不会删除源文件，已打开的文件描述符可能继续有效。

## 网络边界

防火墙按工作资料的 UID 区间匹配 IPv4、IPv6 的 OUTPUT 流量，对整个资料生效。每次切换先设置临时阻断，再验证两套规则。允许的流量返回 Android 原有防火墙继续检查。Cage 不代替系统选择路由，也不运行流量转发服务。

- 适用范围为该资料 UID 持有的 IP 套接字。系统代办的 DNS、其他 UID 的代理服务、蓝牙、Binder、共享硬件和同设备侧信道不属于这套规则。
- 工作资料刚创建、设备刚开机、Root 被拒绝、系统重置防火墙时，可能存在未受保护的时段。开机及升级后，Cage 通过系统任务尝试恢复规则。打开工作版会重新核验，原接口缺失或规则不符时尝试改回断网。请以当前核验结果为准。
- LSPosed 仅处理公开的 ClipboardManager 路径。自定义输入法、独立进程和直接 Binder 调用可能有不同表现。工作资料对其他访问方式的限制仍由 Android 执行。

停用前先卸载目录，再选「网络接口」→「停用并清理规则」。该操作会恢复系统网络，停止开机恢复。**从系统设置删除工作资料会删除其中所有应用和数据**，请按需处理。Cage 不会自动删除资料。

## 构建与验证

环境为 JDK 17 或 21、Android SDK 35、Build Tools 35.0.0、NDK 30.0.16248370。设置 `ANDROID_HOME`，使用 Linux 或 macOS 的文本启动脚本获取校验过的 Gradle 8.10.2。Windows 可直接用相同版本 Gradle。支持 Android 11 及以上，APK 包含 arm64-v8a 和 x86_64 原生组件。

```sh
./gradlew assemblePreview testDebugUnitTest lintDebug
```

产物位于 `app/build/outputs/apk/preview/app-preview.apk`。预览构建关闭调试，签名使用本地 Android 开发证书。自行分发时，使用自己的正式签名并妥善保管。开发证书不同的安装包不能直接覆盖安装。

以下两项集成测试只在独立 Linux 命名空间中运行，无需主机 Root。需要支持非特权用户命名空间、已配置的 subordinate UID、util-linux、iproute2、iptables、JDK、GCC 与 Python 3。测试遇到环境不支持时会退出。

```sh
tests/netns.sh
tests/mountns.sh
```

| 验证环境 | 已验证的行为 |
| --- | --- |
| Android 13 x86_64 模拟器，无 Root | 系统向导创建工作资料、跨资料限制、打开工作版、拒绝误报断网、系统文件选择器列出只读目录及测试文件、覆盖安装后保留授权、卸载后源文件仍可读取 |
| Linux 双栈网络命名空间 | 两个虚拟接口的 UDP 发包，依次验证默认阻断、单接口放行、另一接口保持阻断和规则清理 |
| Linux 独立挂载命名空间 | 替换测试存储根路径后运行原生组件，验证进程外不可见、只读拒写、读写同步和卸载 |
| 仍需 Android Root 设备验证 | 安装已有应用、LSPosed 注入、厂商防火墙和开机时序、应用实际访问原生挂载路径 |

参考 [Android 工作资料](https://source.android.com/docs/devices/admin/managed-profiles)、[资料管理 API](https://developer.android.com/reference/android/app/admin/DevicePolicyManager) 与 [文档提供方](https://developer.android.com/guide/topics/providers/create-document-provider)。

[MIT License](LICENSE)
