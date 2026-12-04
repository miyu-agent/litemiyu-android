# Linux 环境（PRoot 加发行版的根文件系统）

> 2026-12-04 帮手五十八。这份文档记录「Linux 环境」验证下来的做法和结论；界面（首次引导里的选项、设置里的入口）另做。
> 实测的输出和脚本在帮手的目录 `~/.cache/litemiyu-android/h58/`（不进仓库）。

## 一、项目主人定的

- 「Linux 环境」是可选的：首次引导里问「是否安装 Linux 环境」，设置里也能装。Android 10 以下不管。
- 安装包里只带 PRoot（和它的 loader）；根文件系统在用户选了以后当场下载。
- 发行版是一张表、可以选、可以装不止一个，有一个「正在用的」（AI 的命令进哪一个）。默认、推荐 Ubuntu。

## 二、为什么这样能跑

Android 10 起应用不能 `execve` 自己数据目录里的文件（W^X），只能执行安装时解到 `nativeLibraryDir` 的文件。所以 PRoot 编成
`libproot.so`、它的 loader 编成 `libproot-loader.so`，和核心一样放进 `jniLibs`。PRoot 让根文件系统里的程序都先执行 loader，loader 再把
程序和它的动态链接器 `mmap` 进来（数据目录里的文件可以带执行权限地映射，只是不能直接 `execve`）。

实测（targetSdk 37，应用进程 `untrusted_app` 域，debug 包的 `DebugShellActivity` 里跑）：

| 系统 | 直接执行根文件系统里的 busybox | 经 PRoot |
|---|---|---|
| Android 17（API 37，模拟器 x86_64） | Permission denied | 通：sh、apk、python3、git |
| Android 13（API 33，模拟器 x86_64） | Permission denied | 通 |
| Android 10（API 29，模拟器 x86_64） | Permission denied | 通 |

`adb shell run-as` 跑的命令在 `runas_app` 域里，能执行数据目录里的文件，不能拿来验证。

## 三、PRoot 怎么编、怎么带

- 源码：termux/proot，提交和 talloc 的版本、校验值在 `tools/proot/pin`；`tools/build-proot.sh fetch|build`，`tools/fetch-proot.sh` 拷进 `jniLibs`
  和 `res/raw`（许可证原文）。
- 不嵌 loader（`PROOT_UNBUNDLE_LOADER`），运行时 `PROOT_LOADER` 指到 `nativeLibraryDir/libproot-loader.so`；`PROOT_TMP_DIR` 指到应用的缓存目录。
- 安装包多出来的（release，同一份代码带和不带 PRoot 各编一次）：arm64-v8a 141,037 字节，x86_64 147,519 字节；armeabi-v7a 没量，未压缩的两个文件
  是 286,292 + 17,796 字节（arm64 是 322,880 + 17,728）。

## 四、PRoot 的参数

`--kill-on-exit --link2symlink --sysvipc -L -0 -r <根> -w <工作目录> -b /dev -b /proc -b /sys -b /storage -b <应用 files> -b <应用缓存>
-b <根>/tmp:/dev/shm`，进去以后用 `/usr/bin/env -i` 只给 `PATH`、`HOME=/root`、`LANG=C.UTF-8`、`TMPDIR=/tmp`、`TERM`。拼法在
`linux/ProotCommand.kt`。各项的来由（实测）：

- `--link2symlink`：应用进程里 `link()` 一律被拒，dpkg、git、pip 建硬链接时由 PRoot 换成符号链接。
- `--sysvipc`：不加时 `shmget` 是 ENOSYS。`/dev/shm` 不绑时 Python 的 `multiprocessing.Pool` 报错。
- `-0`：假装 root，包管理器才肯装。
- `nativeLibraryDir` 的路径里有「=」（`/data/app/~~xxx==/…`）：不要写在 `env A=B …` 的后面，会被当成赋值。
- 没做的：`/proc/stat`、`/proc/loadavg`、`/proc/uptime`、`/proc/version` 应用读不了，`top`、`ps` 一类会坏；Termux 的 proot-distro 绑假的文件，
  下一趟照做。

## 五、装一个发行版（`linux/` 包，不依赖界面）

下载（断了能续、核对大小和 SHA-256）→ 解进 `<编号>.staging`（自己写的 tar 读取器；硬链接建不了就建指向第一份的相对符号链接；去掉 setuid、
setgid；目录补上自己的写权限，不然 Fedora 这类目录 555 的包装不了东西、也删不掉）→ 写 `/etc/resolv.conf`（系统用的 DNS）、`/etc/hosts`、
表里的文件 → 改名成 `<编号>` → 写装好的标记。表在 `assets/linux/distros.json`。

应用的安装代码在模拟器（API 37）上实测：装 Ubuntu 用 6 秒（下 35 MB 加解包），硬链接换成的符号链接（uutils 的 coreutils）能跑；
`apt-get update` 6.1 秒，装 python3、python3-venv、git 25.8 秒，共占 373 MB。每条命令经 PRoot 多约 9 ms（`/bin/true` 十次 0.14 秒，
系统的 `true` 十次 0.05 秒）。删掉以后不留东西；下载到一半应用被强行停掉，再装从断的地方接着下。

## 六、在后台

应用退到后台、又没有前台服务时，系统约 1 秒后把整个应用（连 PRoot 和它下面的程序）冻住（logcat 的 `freezing <pid>`），装到一半的
`apt-get` 停住不动，回到前台后接着跑完；冻住的 6 分钟里没有被杀。所以装环境、跑命令都要在前台服务里（核心跑一轮时已经有前台服务）。

## 七、发行版的对比（x86_64 模拟器上实测，2026-12-04）

| | Alpine 3.25 | Ubuntu 26.04.1 | Debian 13.8 slim | Arch 2026.12.01 | Fedora 45 |
|---|---|---|---|---|---|
| 下载 / 解开 | 3.7 MB / 11 MB | 35 MB / 126 MB | 30 MB / 96 MB | 128 MB / 746 MB | 73 MB / 251 MB |
| 头一次更新索引 | 1.5 秒、3 MB | 41 秒、30 MB | 2.0 秒、10 MB | 6 秒、9 MB | 7.8 秒、45 MB |
| 装好 python3、pip、git 共占 | 94 MB | 451 MB | 294 MB | 1044 MB | 464 MB |
| pip 装八个常用包 | 都是现成的轮子 | 同 | 同 | 同 | 同 |
| node、npm | 能用 | npm 9.2 要 `foreground-scripts` | 同 Ubuntu | 能用 | 能用 |
| 官方的 rg、gh、deno | deno 跑不了（glibc） | 都能跑 | 都能跑 | 都能跑 | 都能跑 |

压缩格式：Alpine、Ubuntu 是 tar.gz；Debian 的官方 Docker 根文件系统是 tar.gz；Arch 是 tar.zst、Fedora 是 OCI 的 tar.xz：应用现在只解 tar.gz，
这两家要另写解压或者先不放。Arch 在 arm64 上没有官方的小包（Arch Linux ARM 最小 829 MB、只有 md5），建议这一版不放。
